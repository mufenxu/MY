package cn.pxyb.mycontrol.ui.feature.todos

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.util.readBoundedBytes
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import cn.pxyb.mycontrol.core.security.EncryptedPreferenceCodec
import cn.pxyb.mycontrol.data.*
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.time.LocalDate
import java.time.LocalTime

@Immutable
data class ScreenshotSuggestion(val title: String, val date: String = "", val time: String = "", val location: String = "")
fun screenshotSuggestion(text: String, today: LocalDate = LocalDate.now()): ScreenshotSuggestion {
    val dateMatch = Regex("(?:(20\\d{2})[年/.-])?(\\d{1,2})[月/.-](\\d{1,2})日?").find(text)
    val date = dateMatch?.let { match -> runCatching {
        LocalDate.of(match.groupValues[1].toIntOrNull() ?: today.year, match.groupValues[2].toInt(), match.groupValues[3].toInt()).toString()
    }.getOrNull() }.orEmpty()
    val timeMatch = Regex("([01]?\\d|2[0-3])[:：]([0-5]\\d)").find(text)
    val time = timeMatch?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()).toString() }.orEmpty()
    val location = Regex("(?:地点|地址)[:：]\\s*([^\\n]+)").find(text)?.groupValues?.get(1).orEmpty().take(200)
    return ScreenshotSuggestion(text.lineSequence().firstOrNull(String::isNotBlank).orEmpty().take(200), date, time, location)
}

/**
 * 待办截图来源存储：将最大 5 MB 的截图密文以原子文件写入应用私有目录，
 * 彻底避免将大体积 Base64 图片塞入 SharedPreferences XML 导致内存膨胀和清理失效。
 * 读取时兼容并自动迁移历史上保存在 SharedPreferences 中的数据。
 */
class TodoSourceStore(context: Context, private val username: String) {
    private val appContext = context.applicationContext
    private val scope = requireNotNull(accountStorageScope(username))
    private val codec = EncryptedPreferenceCodec(
        appContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE),
        KEY_ALIAS,
    )

    private fun idHash(id: String): String = MessageDigest.getInstance("SHA-256")
        .digest(id.toByteArray(Charsets.UTF_8))
        .take(16)
        .joinToString("") { "%02x".format(it) }

    private fun scopeDir(): File = File(appContext.filesDir, "$ROOT_DIR/$scope")

    private fun sourceFile(id: String): File = File(scopeDir(), "${idHash(id)}.enc")

    private fun legacyPrefName(id: String): String = "todo_source_${scope}_${idHash(id)}"

    fun save(id: String, bytes: ByteArray, text: String, location: String) = synchronized(fileLock) {
        val payload = JSONObject()
            .put("id", id)
            .put("image", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("text", text)
            .put("location", location)
            .toString()
            .toByteArray(Charsets.UTF_8)
        writeEncryptedFile(sourceFile(id), codec.encryptBytes(payload))
        pruneOverflowFiles()
    }

    fun read(id: String): JSONObject? = synchronized(fileLock) {
        val file = sourceFile(id)
        if (file.isFile) {
            val decrypted = runCatching { codec.decryptBytes(file.readBytes()) }.getOrNull()
            val parsed = decrypted?.let { runCatching { JSONObject(String(it, Charsets.UTF_8)) }.getOrNull() }
                ?.takeIf { it.optString("id") == id }
            if (parsed != null) return@synchronized parsed
            file.delete()
        }
        // 兼容历史 SharedPreferences 数据，读出后迁移到加密文件并彻底删除旧 XML。
        val legacyName = legacyPrefName(id)
        val legacyPrefs = appContext.getSharedPreferences(legacyName, Context.MODE_PRIVATE)
        val legacyJson = EncryptedPreferenceCodec(legacyPrefs, KEY_ALIAS)
            .read("source")
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.takeIf { it.optString("id") == id }
            ?: return@synchronized null
        runCatching {
            writeEncryptedFile(file, codec.encryptBytes(legacyJson.toString().toByteArray(Charsets.UTF_8)))
            appContext.deleteSharedPreferences(legacyName)
            pruneOverflowFiles()
        }
        legacyJson
    }

    fun remove(id: String) = synchronized(fileLock) {
        sourceFile(id).delete()
        appContext.deleteSharedPreferences(legacyPrefName(id))
    }

    private fun writeEncryptedFile(target: File, encrypted: ByteArray) {
        val parent = target.parentFile ?: return
        if (!parent.exists()) parent.mkdirs()
        val temp = File(parent, "${target.name}.tmp")
        temp.writeBytes(encrypted)
        if (!temp.renameTo(target)) {
            target.writeBytes(encrypted)
            temp.delete()
        }
    }

    private fun pruneOverflowFiles() {
        val files = scopeDir().listFiles { file -> file.isFile && file.name.endsWith(".enc") } ?: return
        if (files.size <= MAX_SOURCE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_SOURCE_FILES)
            .forEach { it.delete() }
    }

    private companion object {
        const val ROOT_DIR = "todo_sources"
        const val META_PREFS_NAME = "todo_sources_meta"
        const val KEY_ALIAS = "my_control_todo_sources"
        const val MAX_SOURCE_FILES = 60
        val fileLock = Any()
    }
}

@Immutable
data class ScreenshotUiState(
    val loading: Boolean = false,
    val bytes: ByteArray? = null,
    val text: String = "",
    val suggestion: ScreenshotSuggestion = ScreenshotSuggestion(""),
    val error: String? = null,
    val savedTaskId: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenshotUiState) return false
        return loading == other.loading &&
            bytes.contentEquals(other.bytes) &&
            text == other.text &&
            suggestion == other.suggestion &&
            error == other.error &&
            savedTaskId == other.savedTaskId
    }

    override fun hashCode(): Int {
        var result = loading.hashCode()
        result = 31 * result + (bytes?.contentHashCode() ?: 0)
        result = 31 * result + text.hashCode()
        result = 31 * result + suggestion.hashCode()
        result = 31 * result + (error?.hashCode() ?: 0)
        result = 31 * result + (savedTaskId?.hashCode() ?: 0)
        return result
    }
}
class ScreenshotStateHolder(parent: CoroutineScope, private val context: Context, private val account: () -> String?, onExpired: (String) -> Unit) :
    FeatureStateHolder<ScreenshotUiState>(parent, ScreenshotUiState(), onExpired) {
    fun recognize(uri: Uri) = launchAction({ loading }, { ScreenshotUiState(loading = true) }, {
        withContext(Dispatchers.IO) {
            require(uri.scheme == "content") { "请选择或分享系统相册中的图片。" }
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBoundedBytes(5_000_000) } ?: error("图片无法读取，请重新选择。")
            require(bytes.size <= 5_000_000) { "图片超过 5 MB，请裁剪后再识别。" }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "这不是可读取的图片。" }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2560) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("图片解码失败。")
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val result = try {
                suspendCancellableCoroutine<String> { continuation ->
                    recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                        bitmap.recycle()
                        recognizer.close()
                        if (continuation.isActive) {
                            if (task.isSuccessful) continuation.resume(task.result.text.take(20_000))
                            else continuation.resumeWithException(IllegalStateException("图片识别失败，请换一张清晰截图。"))
                        }
                    }
                }
            } catch (error: Throwable) { throw error }
            require(result.isNotBlank()) { "未识别到文字，请选择包含文字的清晰截图。" }
            ScreenshotUiState(bytes = bytes, text = result, suggestion = screenshotSuggestion(result))
        }
    }, { it }, { copy(loading = false, error = it.message ?: "截图识别失败。") })
    fun saveSource(task: TodoTask, location: String, saveTodo: (TodoTask, () -> Unit) -> Unit) = launchAction({ loading || bytes == null }, { copy(loading = true, error = null) }, {
        val current = mutableState.value
        val username = checkNotNull(account()) { "请先登录。" }
        withContext(Dispatchers.IO) { TodoSourceStore(context, username).save(task.id, checkNotNull(current.bytes), current.text, location) }
        task
    }, { copy(loading = false) }, { copy(loading = false, error = it.message ?: "原图保存失败，请重试。") }, afterSuccess = {
        saveTodo(task) { mutableState.value = ScreenshotUiState(savedTaskId = task.id) }
    })
    override fun clearPendingState(current: ScreenshotUiState) = current.copy(loading = false)
}
