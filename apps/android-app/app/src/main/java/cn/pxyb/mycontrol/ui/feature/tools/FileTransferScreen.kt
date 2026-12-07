package cn.pxyb.mycontrol.ui.feature.tools

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import java.io.ByteArrayInputStream
import okhttp3.WebSocket
import okhttp3.WebSocketListener

private const val TRANSFER_PAGE = "/console/file-transfer"
private val transferAssets = setOf("style.css", "page.mjs", "endpoint.mjs", "channel.mjs")
    .mapTo(mutableSetOf()) { "$TRANSFER_PAGE/$it" }

@Composable
internal fun FileTransferScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    openSocket: suspend (WebSocketListener) -> WebSocket,
) {
    var failed by remember { mutableStateOf(false) }
    AppSubPage(title = "文件快传", onBack = onBack, contentPadding = contentPadding, body = { topPadding ->
        Box(Modifier.fillMaxSize().padding(top = topPadding)) {
            if (failed) {
                AppFeedbackBanner(
                    "文件快传页面加载失败，请重试。",
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = AppPageHorizontalPadding),
                    error = true,
                    onRetry = { failed = false },
                )
            } else {
                FileTransferWebView(openSocket = openSocket, onError = { failed = true })
            }
        }
    })
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun FileTransferWebView(openSocket: suspend (WebSocketListener) -> WebSocket, onError: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = isAppInDarkTheme()
    val origin = remember { Uri.parse(BuildConfig.PLATFORM_BASE_URL.trimEnd('/')) }
    val page = remember {
        origin.buildUpon().path(TRANSFER_PAGE)
            .appendQueryParameter("client", "android")
            .appendQueryParameter("theme", if (dark) "dark" else "light")
            .build()
    }
    val bridge = remember { FileTransferBridge(context.contentResolver, scope, openSocket) }
    val destinationPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*"), bridge::destinationSelected)
    var selectedFile by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = selectedFile.also { selectedFile = null }
        callback?.onReceiveValue(uri?.takeIf { it.scheme == "content" }?.let { arrayOf(it) })
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            WebView(viewContext).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        !request.isForMainFrame || request.url != page

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val url = request.url
                        val allowed = if (request.isForMainFrame) url == page
                            else url.scheme == origin.scheme && url.authority == origin.authority && url.path in transferAssets
                        return if (allowed) null else WebResourceResponse(
                            "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)),
                        )
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (url == page.toString()) bridge.bind(view, origin) { destinationPicker.launch(it) }
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame || request.url.path in transferAssets) onError()
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                        if (request.isForMainFrame || request.url.path in transferAssets) onError()
                    }

                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                        onError()
                        return true
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean {
                        if (webView?.url != page.toString() || filePathCallback == null || selectedFile != null) return false
                        selectedFile = filePathCallback
                        return try {
                            sourcePicker.launch(arrayOf("*/*"))
                            true
                        } catch (_: Exception) {
                            selectedFile = null
                            false
                        }
                    }
                }
                loadUrl(page.toString())
            }
        },
        onReset = null,
        onRelease = { view ->
            selectedFile?.onReceiveValue(null)
            bridge.close()
            view.destroy()
        },
    )
}
