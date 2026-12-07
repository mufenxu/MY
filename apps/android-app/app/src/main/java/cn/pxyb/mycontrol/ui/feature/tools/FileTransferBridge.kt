package cn.pxyb.mycontrol.ui.feature.tools

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.Base64
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import cn.pxyb.mycontrol.data.ApiException
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

internal class FileTransferBridge(
    private val resolver: ContentResolver,
    private val scope: CoroutineScope,
    private val openSocket: suspend (WebSocketListener) -> WebSocket,
) {
    private data class SaveRequest(val id: String, val requestId: Int, val size: Long)
    private data class OpenFile(val request: SaveRequest, val uri: Uri, val stream: OutputStream, var written: Long = 0)

    private val main = Handler(Looper.getMainLooper())
    private val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val storageLock = Mutex()
    private var file: OpenFile? = null
    private var port: WebMessagePort? = null
    private var pickerRequest: SaveRequest? = null
    private var connecting: Job? = null
    private var socket: WebSocket? = null
    private var connectionId = 0
    @Volatile private var closed = false

    fun bind(view: WebView, origin: Uri, pickDestination: (String) -> Unit) {
        if (closed || port != null) return
        val ports = view.createWebMessageChannel()
        port = ports[0]
        ports[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                if (closed) return
                val raw = message.data?.takeIf { it.length <= 90_000 } ?: return
                val data = runCatching { JSONObject(raw) }.getOrNull() ?: return
                when (val type = data.optString("type")) {
                    "connect" -> connect()
                    "disconnect" -> disconnect()
                    "signal" -> {
                        val signal = data.optJSONObject("data")?.toString() ?: return
                        if (signal.length <= 32_768 && socket?.send(signal) != true) {
                            disconnect()
                            post(JSONObject().put("type", "disconnected").put("reason", "network"))
                        }
                    }
                    "open" -> requestDestination(data, pickDestination)
                    "write", "finish", "abort" -> save(type, data)
                }
            }
        }, main)
        view.postWebMessage(WebMessage("my-file-transfer-android", arrayOf(ports[1])), origin)
    }

    private fun post(message: JSONObject) {
        if (!closed) port?.postMessage(WebMessage(message.toString()))
    }

    private fun connect() {
        if (socket != null || connecting?.isActive == true) return
        val attempt = ++connectionId
        connecting = scope.launch {
            try {
                socket = openSocket(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        deliver(attempt) {
                            post(JSONObject().put("type", "connected").put("name", Build.MODEL))
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val signal = runCatching { JSONObject(text) }.getOrNull() ?: return
                        deliver(attempt) { post(JSONObject().put("type", "signal").put("data", signal)) }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        deliver(attempt) { disconnected(code == 4001) }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        deliver(attempt) { disconnected(response?.code in listOf(401, 403)) }
                    }
                })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                disconnected((error as? ApiException)?.status in listOf(401, 403))
            }
        }
    }

    private fun deliver(attempt: Int, block: () -> Unit) {
        main.post { if (!closed && attempt == connectionId) block() }
    }

    private fun disconnected(sessionExpired: Boolean) {
        socket = null
        post(JSONObject().put("type", "disconnected").put("reason", if (sessionExpired) "session" else "network"))
    }

    private fun disconnect() {
        connectionId += 1
        connecting?.cancel()
        socket?.cancel()
        socket = null
    }

    private fun requestDestination(data: JSONObject, pickDestination: (String) -> Unit) {
        val requestId = data.optInt("requestId")
        val id = data.optString("id")
        val name = data.optString("name")
        val size = data.optLong("size", -1L)
        if (pickerRequest != null || id.length != 36 || name.isBlank() || name.length > 180 || size < 0L) {
            respond(requestId, "无法选择保存位置")
            return
        }
        pickerRequest = SaveRequest(id, requestId, size)
        try {
            pickDestination(name)
        } catch (_: Exception) {
            pickerRequest = null
            respond(requestId, "无法打开系统文件选择器")
        }
    }

    fun destinationSelected(uri: Uri?) {
        val request = pickerRequest.also { pickerRequest = null } ?: return
        if (uri == null) {
            respond(request.requestId, "canceled")
            return
        }
        storageScope.launch {
            storageLock.withLock {
                if (closed || file != null) {
                    delete(uri)
                    respond(request.requestId, "保存位置已失效")
                    return@withLock
                }
                try {
                    val stream = requireNotNull(resolver.openOutputStream(uri, "w"))
                    file = OpenFile(request, uri, stream)
                    respond(request.requestId)
                } catch (_: Exception) {
                    delete(uri)
                    respond(request.requestId, "无法写入所选位置")
                }
            }
        }
    }

    private fun save(type: String, data: JSONObject) {
        val id = data.optString("id")
        val requestId = data.optInt("requestId")
        storageScope.launch {
            storageLock.withLock {
                if (closed) return@withLock
                val current = file?.takeIf { it.request.id == id }
                if (current == null) {
                    respond(requestId, if (type == "abort") null else "保存位置已关闭")
                    return@withLock
                }
                try {
                    when (type) {
                        "write" -> {
                            val chunk = Base64.decode(data.getString("data"), Base64.NO_WRAP)
                            require(chunk.size in 1..65_536 && chunk.size <= current.request.size - current.written)
                            current.stream.write(chunk)
                            current.written += chunk.size
                        }
                        "finish" -> {
                            require(current.written == current.request.size)
                            current.stream.close()
                            file = null
                        }
                        "abort" -> discard()
                    }
                    respond(requestId)
                } catch (_: Exception) {
                    discard()
                    respond(requestId, "文件写入失败")
                }
            }
        }
    }

    private fun respond(requestId: Int, error: String? = null) {
        main.post {
            val response = JSONObject().put("type", "storageResult").put("requestId", requestId)
            post(response.putOpt("error", error))
        }
    }

    private fun delete(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }

    private fun discard() {
        file?.let {
            file = null
            runCatching { it.stream.close() }
            delete(it.uri)
        }
    }

    fun close() {
        if (closed) return
        closed = true
        disconnect()
        port?.close()
        port = null
        storageScope.launch {
            storageLock.withLock { discard() }
            storageScope.cancel()
        }
    }
}
