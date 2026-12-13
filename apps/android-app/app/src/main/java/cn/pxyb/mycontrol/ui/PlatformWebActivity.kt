package cn.pxyb.mycontrol.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.MainActivity
import cn.pxyb.mycontrol.data.AppPreferences
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.data.ChaoxingRepository
import cn.pxyb.mycontrol.data.ExternalApplicationAutoLogin
import cn.pxyb.mycontrol.data.PlatformWebCookie
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.WebSessionStore
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.AppTypingDots
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.MYControlTheme
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.util.authenticateDevice
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import cn.pxyb.mycontrol.ui.components.dialog.AppWebVerificationDialog

private val webIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal data class WebLaunchSecretPayload(
    val autoLogin: ExternalApplicationAutoLogin? = null,
    val initialCookies: List<PlatformWebCookie> = emptyList(),
)

/**
 * WebView 一次性内存凭据暂存盒：避免将外链自动登录密码和初始 Cookie 明文写入 Intent Bundle，
 * 防止进程快照、系统日志或异常回溯泄露敏感凭据。
 */
internal object WebLaunchSecretStore {
    private const val TTL_MS = 5 * 60_000L
    private const val MAX_ENTRIES = 16

    private data class Entry(
        val payload: WebLaunchSecretPayload,
        val createdAtMs: Long,
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    fun put(
        payload: WebLaunchSecretPayload,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val token = UUID.randomUUID().toString()
        entries[token] = Entry(payload, nowMs)
        prune(nowMs)
        return token
    }

    fun take(
        token: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): WebLaunchSecretPayload? {
        prune(nowMs)
        if (token.isNullOrBlank()) return null
        val entry = entries.remove(token) ?: return null
        if (nowMs - entry.createdAtMs > TTL_MS) return null
        return entry.payload
    }

    fun clear() {
        entries.clear()
    }

    private fun prune(nowMs: Long) {
        entries.entries.removeIf { (_, entry) -> nowMs - entry.createdAtMs > TTL_MS }
        while (entries.size > MAX_ENTRIES) {
            val oldest = entries.entries.minByOrNull { it.value.createdAtMs }?.key ?: break
            entries.remove(oldest)
        }
    }
}

internal fun isBlockedWebViewScheme(scheme: String?): Boolean {
    val normalized = scheme?.lowercase()?.trim().orEmpty()
    return normalized.isEmpty() || normalized in setOf("file", "content", "intent", "javascript", "data", "blob", "about")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LoginBotChallengeDialog(onDismiss: () -> Unit, onVerified: (String) -> Unit) {
    val origin = remember { Uri.parse(BuildConfig.PLATFORM_BASE_URL) }
    var revision by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val verifiedCallback by rememberUpdatedState(onVerified)
    AppWebVerificationDialog(
        title = "人机验证",
        subtitle = "完成验证后将返回登录页面。",
        onDismiss = onDismiss,
        error = error,
        onRetry = { error = null; revision++ },
        dismissLabel = "返回登录",
    ) {
        key(revision) {
            val callbackState = remember { UUID.randomUUID().toString() }
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(360.dp),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (!request.isForMainFrame) return uri.scheme != "https" || uri.host != "challenges.cloudflare.com"
                                if (uri.scheme == "mycontrol-auth" && uri.host == "challenge") {
                                    val source = Uri.parse(view.url.orEmpty())
                                    val values = Uri.Builder().scheme("https").authority("callback").encodedQuery(uri.encodedFragment).build()
                                    val token = values.getQueryParameter("token").orEmpty()
                                    if (source.scheme == origin.scheme && source.authority == origin.authority && source.path == "/console"
                                        && values.getQueryParameter("state") == callbackState && token.length in 1..4096) {
                                        verifiedCallback(token)
                                    }
                                    return true
                                }
                                return uri.scheme != origin.scheme || uri.authority != origin.authority || uri.path != "/console"
                                    || uri.getQueryParameter("nativeChallenge") != callbackState
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) error = "验证页面加载失败，请重试。"
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) error = "验证服务暂不可用，请重试。"
                            }
                        }
                        loadUrl("${BuildConfig.PLATFORM_BASE_URL.trimEnd('/')}/console?nativeChallenge=$callbackState")
                    }
                },
                onReset = null,
                onRelease = { it.stopLoading(); it.destroy() },
            )
        }
    }
}

class PlatformWebActivity : ComponentActivity() {

    private enum class WebAccess { Checking, Locked, Ready }

    private var webViewInstance: WebView? = null
    private val sessionStore by lazy { SessionStore(this) }
    private var lastOverlayHintAtMs = 0L
    private var webOwner: String? = null
    private var webPrepared by mutableStateOf(false)
    private var webAccess by mutableStateOf(WebAccess.Checking)
    private var unlocking by mutableStateOf(false)
    private var unlockJob: Job? = null
    private lateinit var webDownloadSupport: PlatformWebDownloadSupport
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val uploadCacheDirectory by lazy { File(cacheDir, "$WEBVIEW_UPLOAD_CACHE_DIR/${UUID.randomUUID()}") }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val callback = filePathCallback.also { filePathCallback = null } ?: return@registerForActivityResult
        val pickedUris = parsePickedUris(result.resultCode, result.data)
        if (pickedUris.isNullOrEmpty()) {
            callback.onReceiveValue(null)
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val cachedUris = withContext(Dispatchers.IO) { copyPickedUrisToCache(pickedUris) }
            if (isFinishing || isDestroyed) return@launch
            if (cachedUris == null) {
                Toast.makeText(this@PlatformWebActivity, "照片读取失败，请重试或更换图片来源", Toast.LENGTH_SHORT).show()
            }
            callback.onReceiveValue(cachedUris)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { cn.pxyb.mycontrol.data.RuntimeSecurity.requireSafeEnvironment() } catch (error: cn.pxyb.mycontrol.data.ApiException) {
            Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        webOwner = sessionStore.readActiveUsername()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !isInMultiWindowMode) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        webDownloadSupport = PlatformWebDownloadSupport(this) { webViewInstance }

        val initialUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val initialTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "管理后台" }
        val trustedDownloadUrl = intent.getStringExtra(EXTRA_TRUSTED_DOWNLOAD_URL)
        val secretToken = intent.getStringExtra(EXTRA_SECRET_TOKEN)
        val secretPayload = WebLaunchSecretStore.take(secretToken)
        intent.removeExtra(EXTRA_SECRET_TOKEN)
        val autoLogin = secretPayload?.autoLogin
        if (autoLogin != null && !isAutoLoginOrigin(initialUrl, autoLogin.loginUrl, autoLogin.allowInsecure)) {
            Toast.makeText(this, "自动登录地址未通过安全验证：启动地址需与登录页同一站点，或为该站点配置 HTTPS。", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val initialCookies = secretPayload?.initialCookies.orEmpty()
            .filter { it.url.startsWith("https://") && "=" in it.value }

        setContent {
            val preference = remember { AppPreferences(this).themePreference() }
            val dark = when (preference) {
                AppThemePreference.System -> androidx.compose.foundation.isSystemInDarkTheme()
                AppThemePreference.Light -> false
                AppThemePreference.Dark -> true
            }
            MYControlTheme(darkTheme = dark) {
                Box(Modifier.fillMaxSize()) {
                    if (webPrepared) {
                        PlatformWebScreen(
                            initialUrl = initialUrl,
                            initialTitle = initialTitle,
                            trustedDownloadUrl = trustedDownloadUrl,
                            initialCookies = initialCookies,
                            autoLogin = autoLogin,
                            webDownloadSupport = webDownloadSupport,
                            onFinish = { finish() },
                            onWebViewCreated = {
                                webViewInstance = it
                                it.visibility = if (webAccess == WebAccess.Ready) View.VISIBLE else View.INVISIBLE
                            },
                            onShowFileChooser = ::showFileChooser,
                            onConfirmLogin = if (intent.getBooleanExtra(EXTRA_CHAOXING_LOGIN, false) && initialUrl == "https://i.chaoxing.com") ::completeChaoxingLogin else null,
                        )
                    }
                    if (webAccess != WebAccess.Ready) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            if (webAccess == WebAccess.Locked) {
                                WebUnlockPanel(
                                    unlocking = unlocking,
                                    onVerify = ::resumeProtectedPage,
                                    onReturn = ::returnToApp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun completeChaoxingLogin() {
        if (webAccess != WebAccess.Ready || !sessionStore.hasSession() || sessionStore.isLocked() || sessionStore.readActiveUsername() != webOwner) return
        val cookies = JSONArray()
        ChaoxingRepository.cookieOrigins.forEach { origin ->
            CookieManager.getInstance().getCookie(origin)?.takeIf(String::isNotBlank)?.let { value ->
                cookies.put(JSONObject().put("url", origin).put("value", value))
            }
        }
        if (cookies.length() == 0) {
            Toast.makeText(this, "请先在网页中完成学习通登录。", Toast.LENGTH_SHORT).show()
            return
        }
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT_CHAOXING_SESSION, JSONObject().put("owner", webOwner).put("cookies", cookies).toString()))
        finish()
    }

    private fun returnToApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun showDeviceUnlock() {
        webAccess = WebAccess.Locked
        webViewInstance?.visibility = View.INVISIBLE
    }

    private fun resumeProtectedPage() {
        if (unlockJob?.isActive == true) return
        unlockJob = lifecycleScope.launch {
            unlocking = true
            try {
                val valid = withContext(Dispatchers.IO) {
                    sessionStore.hasSession() && webOwner != null && sessionStore.readActiveUsername() == webOwner
                }
                if (!valid) {
                    returnToApp()
                    return@launch
                }
                if (sessionStore.isLocked()) {
                    showDeviceUnlock()
                    if (!authenticateDevice("解锁 MY Control", "验证身份后继续访问网页")) return@launch
                    val unlocked = withContext(Dispatchers.IO) { runCatching { sessionStore.unlock() }.getOrDefault(false) }
                    if (!unlocked) return@launch
                }
                if (webAccess == WebAccess.Locked) webAccess = WebAccess.Checking
                WebSessionStore.awaitCleared()
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                if (!sessionStore.hasSession() || sessionStore.readActiveUsername() != webOwner) {
                    returnToApp()
                    return@launch
                }
                if (sessionStore.isLocked()) {
                    showDeviceUnlock()
                    return@launch
                }
                webPrepared = true
                webAccess = WebAccess.Ready
                webViewInstance?.visibility = View.VISIBLE
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } finally {
                unlocking = false
            }
        }
    }

    private fun showFileChooser(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams,
    ): Boolean {
        if (filePathCallback != null) {
            // 已有文件选择器在等待结果，忽略重复触发，避免取消当前选择
            return true
        }
        filePathCallback = callback

        return runCatching {
            fileChooserLauncher.launch(buildFileChooserIntent(params))
            true
        }.getOrElse {
            filePathCallback = null
            false
        }
    }

    /**
     * MIUI/HyperOS 上 GET_CONTENT 会打开自带照片选择器（com.android.photopicker），
     * 其结果在系统层投递时抛 NPE，网页端收不到所选文件（表现为点“完成”后无图）。
     * 改用标准 DocumentsUI（ACTION_OPEN_DOCUMENT），返回结果稳定可解析；选中的
     * content:// URI 由 copyPickedUrisToCache 复制到缓存后经 FileProvider 交给网页。
     * 注意：Android 11+ 包可见性过滤会拦截对 documentsui 的解析，必须在
     * AndroidManifest.xml 的 <queries> 中声明本 intent，否则 resolveActivity
     * 返回空并回退到 GET_CONTENT。
     */
    private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams): Intent {
        val acceptTypes = params.acceptTypes?.filter { it.isNotBlank() }.orEmpty()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            if (acceptTypes.size == 1) {
                type = acceptTypes.first()
            } else {
                type = "*/*"
                if (acceptTypes.isNotEmpty()) {
                    putExtra(Intent.EXTRA_MIME_TYPES, acceptTypes.toTypedArray())
                }
            }
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        return intent.takeIf { it.resolveActivity(packageManager) != null } ?: params.createIntent()
    }


    /**
     * 部分系统（MIUI/HyperOS）选择器只通过 clipData 返回所选文件，
     * FileChooserParams.parseResult 解析为空，这里同时兼容 data 单文件和
     * clipData 多文件两种返回形式。
     */
    private fun parsePickedUris(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null
        data.data?.let { return arrayOf(it) }
        val clip = data.clipData ?: return null
        val uris = (0 until clip.itemCount)
            .mapNotNull { clip.getItemAt(it).uri }
            .toTypedArray()
        return uris.takeIf { it.isNotEmpty() }
    }

    /**
     * 系统文件选择器（Android 13+ 照片选择器等）返回的 content:// URI 在部分设备/WebView
     * 版本上无法被网页 FileReader 读取，统一复制到应用缓存并用 FileProvider 重新提供，
     * 保证网页端能真正读到所选文件。
     */
    private fun copyPickedUrisToCache(uris: Array<Uri>): Array<Uri>? {
        val uploadsDir = uploadCacheDirectory.apply { mkdirs() }
        val cachedUris = uris.mapIndexedNotNull { index, uri ->
            runCatching {
                val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
                val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
                    ?: mimeType.substringAfter('/', "").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,10}")) }
                    ?: "bin"
                val target = File(uploadsDir, "upload-${System.currentTimeMillis()}-$index.$extension")
                contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: error("无法读取所选文件")
                FileProvider.getUriForFile(this, "${packageName}.fileprovider", target)
            }.getOrNull()
        }
        return cachedUris.takeIf { it.isNotEmpty() }?.toTypedArray()
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        webViewInstance?.onResume()
        resumeProtectedPage()
    }

    override fun onPause() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !isInMultiWindowMode) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (sessionStore.isLockEnabled() && !isInMultiWindowMode) {
            if (webAccess == WebAccess.Ready) webAccess = WebAccess.Checking
            webViewInstance?.visibility = View.INVISIBLE
        }
        webViewInstance?.onPause()
        // 把内存中的 Cookie 同步落盘。WebView 的自动持久化有几十秒延迟，进程在后台被
        // 系统回收时未落盘的会话 Cookie 会直接丢失，表现为“过一段时间网站又要重新登录”。
        if (webViewInstance != null) runCatching { CookieManager.getInstance().flush() }
        super.onPause()
    }

    override fun onDestroy() {
        unlockJob?.cancel()
        if (::webDownloadSupport.isInitialized) webDownloadSupport.close()
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webViewInstance?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.clearHistory()
            wv.destroy()
        }
        webViewInstance = null
        val uploadsDirectory = uploadCacheDirectory
        val pendingWork = lifecycleScope.coroutineContext[Job]
        webIoScope.launch {
            // 活动销毁会取消这些任务；等待复制任务退出后再清理文件。
            pendingWork?.join()
            uploadsDirectory.deleteRecursively()
        }
        if (isFinishing) {
            intent.removeExtra(EXTRA_SECRET_TOKEN)
        }
        super.onDestroy()
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.flags and android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0) {
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastOverlayHintAtMs > 3_000L) {
                    lastOverlayHintAtMs = now
                    Toast.makeText(this, "检测到屏幕遮挡，为保护网页会话已暂停点击，请关闭悬浮窗后重试。", Toast.LENGTH_SHORT).show()
                }
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val RESULT_CHAOXING_SESSION = "chaoxing_login_session"
        private const val EXTRA_CHAOXING_LOGIN = "chaoxing_login"
        private const val EXTRA_TRUSTED_DOWNLOAD_URL = "extra_trusted_download_url"
        private const val EXTRA_SECRET_TOKEN = "extra_secret_token"
        private const val WEBVIEW_UPLOAD_CACHE_DIR = "webview-uploads"

        fun createChaoxingLoginIntent(context: Context): Intent =
            createIntent(context, "https://i.chaoxing.com", "连接学习通").putExtra(EXTRA_CHAOXING_LOGIN, true)

        fun createIntent(
            context: Context,
            url: String,
            title: String? = null,
            trustedDownloadUrl: String? = null,
            initialCookies: List<PlatformWebCookie> = emptyList(),
            autoLogin: ExternalApplicationAutoLogin? = null,
        ): Intent {
            val secretToken = if (autoLogin != null || initialCookies.isNotEmpty()) {
                WebLaunchSecretStore.put(
                    WebLaunchSecretPayload(
                        autoLogin = autoLogin,
                        initialCookies = initialCookies,
                    ),
                )
            } else {
                null
            }
            return Intent(context, PlatformWebActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                trustedDownloadUrl?.let { putExtra(EXTRA_TRUSTED_DOWNLOAD_URL, it) }
                secretToken?.let { putExtra(EXTRA_SECRET_TOKEN, it) }
            }
        }
    }
}

@Composable
private fun WebUnlockPanel(
    unlocking: Boolean,
    onVerify: () -> Unit,
    onReturn: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = colors.surface,
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconTile(Icons.Outlined.Lock, tint = colors.primary, background = colors.primaryContainer)
                    Column {
                        Text("解锁 MY", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "验证设备身份后继续浏览。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                AppButton("验证身份", onClick = onVerify, modifier = Modifier.fillMaxWidth(), loading = unlocking)
                AppSecondaryButton("返回应用", onClick = onReturn)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlatformWebScreen(
    initialUrl: String,
    initialTitle: String,
    trustedDownloadUrl: String?,
    initialCookies: List<PlatformWebCookie>,
    autoLogin: ExternalApplicationAutoLogin?,
    webDownloadSupport: PlatformWebDownloadSupport,
    onFinish: () -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onShowFileChooser: (
        ValueCallback<Array<Uri>>?,
        WebChromeClient.FileChooserParams,
    ) -> Boolean,
    onConfirmLogin: (() -> Unit)? = null,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var pageLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var firstPageReady by remember { mutableStateOf(false) }
    var showNavigationProgress by remember { mutableStateOf(false) }
    var restoredInitialHash by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var retryUrl by remember { mutableStateOf<String?>(null) }
    val dark = isAppInDarkTheme()
    val webBackground = MaterialTheme.colorScheme.background.toArgb()
    val webTextZoom = (LocalDensity.current.fontScale * 100).roundToInt()
    val density = LocalDensity.current
    val pageScope = rememberCoroutineScope()
    var loginFooterHeight by remember { mutableStateOf(0.dp) }
    val waitingForFirstFrame = !firstPageReady && pageError == null
    val openingOffset by animateDpAsState(
        targetValue = if (waitingForFirstFrame) 14.dp else 0.dp,
        animationSpec = MotionTokens.standardTween(),
        label = "web-page-opening-offset",
    )

    // 仅在网页存在可回退历史时拦截返回键，无历史时交还系统以保留 Android 14+ 预测性返回动画。
    BackHandler(enabled = canGoBack) {
        val current = webView
        if (current?.canGoBack() == true) {
            current.goBack()
            canGoBack = current.canGoBack()
        } else {
            canGoBack = false
            onFinish()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                // 动画期间保持网页视口高度，结束后更新，避免后台逐帧重排。
                .windowInsetsPadding(WindowInsets.imeAnimationSource),
        ) {
            // 1. 原生全屏沉浸 WebView 容器
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (onConfirmLogin != null) loginFooterHeight else 0.dp)
                    .clipToBounds()
                    .graphicsLayer { translationY = openingOffset.toPx() },
                update = { view ->
                    if (view.settings.textZoom != webTextZoom) view.settings.textZoom = webTextZoom
                },
                factory = { context ->
                    val webContext = ContextThemeWrapper(
                        context,
                        if (dark) android.R.style.Theme_Material_NoActionBar
                        else android.R.style.Theme_Material_Light_NoActionBar,
                    )
                    WebView(webContext).apply {
                        setBackgroundColor(webBackground)
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isVerticalScrollBarEnabled = true
                        isHorizontalScrollBarEnabled = true

                        // Cookie 管理器配置
                        CookieManager.getInstance().let { cm ->
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, false)
                        }

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            displayZoomControls = false
                            builtInZoomControls = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_DEFAULT
                            defaultTextEncodingName = "UTF-8"
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                isAlgorithmicDarkeningAllowed = dark
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                @Suppress("DEPRECATION")
                                setForceDark(if (dark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF)
                            }
                        }

                        if (BuildConfig.DEBUG) {
                            WebView.setWebContentsDebuggingEnabled(true)
                        }

                        webDownloadSupport.attachTo(this, trustedDownloadUrl)

                        webViewClient = object : WebViewClient() {
                            private var navigationId = 0L
                            private var firstFrameRequestId = -1L

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                webDownloadSupport.closeMessagePort()
                                super.onPageStarted(view, url, favicon)
                                canGoBack = view?.canGoBack() == true
                                navigationId++
                                showNavigationProgress = firstPageReady
                                pageLoading = true
                                loadProgress = 0f
                                pageError = null
                                retryUrl = null
                            }

                            override fun onPageCommitVisible(view: WebView?, url: String?) {
                                super.onPageCommitVisible(view, url)
                                waitForFirstFrame(view, url)
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                canGoBack = view?.canGoBack() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                canGoBack = view?.canGoBack() == true
                                if (pageError != null) {
                                    pageLoading = false
                                    return
                                }
                                view?.let(webDownloadSupport::connectImageDownloadPort)
                                if (shouldRestoreInitialHash(initialUrl, url, restoredInitialHash)) {
                                    restoredInitialHash = true
                                    view?.loadUrl(initialUrl)
                                    return
                                }
                                if (autoLogin != null && isAutoLoginPage(url, autoLogin.loginUrl, autoLogin.allowInsecure)) {
                                    view?.evaluateJavascript(
                                        buildAutoLoginScript(autoLogin),
                                        null,
                                    )
                                }
                                pageLoading = false
                                waitForFirstFrame(view, url)
                            }

                            private fun waitForFirstFrame(view: WebView?, url: String?) {
                                if (view == null || firstPageReady || pageError != null || firstFrameRequestId == navigationId) return
                                // 等待原链接的片段路由恢复，避免在中间页播放首屏动效。
                                if (shouldRestoreInitialHash(initialUrl, url, restoredInitialHash)) return

                                firstFrameRequestId = navigationId
                                view.postVisualStateCallback(navigationId, object : WebView.VisualStateCallback() {
                                    override fun onComplete(requestId: Long) {
                                        if (requestId == navigationId && pageError == null) {
                                            firstPageReady = true
                                        }
                                    }
                                })
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase() ?: return false
                                if (scheme == "http" || scheme == "https") {
                                    return false // 在当前 WebView 内部直接加载
                                }
                                if (isBlockedWebViewScheme(scheme)) {
                                    return true
                                }
                                val externalIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                    addCategory(Intent.CATEGORY_BROWSABLE)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                return runCatching {
                                    if (externalIntent.resolveActivity(context.packageManager) != null) {
                                        context.startActivity(externalIntent)
                                    }
                                    true
                                }.getOrDefault(true)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: android.webkit.WebResourceError) {
                                if (!request.isForMainFrame) return
                                pageLoading = false
                                retryUrl = request.url.toString().takeIf { request.method.equals("GET", ignoreCase = true) }
                                pageError = if (retryUrl == null) "网页操作未完成，请返回应用确认结果，避免重复提交。"
                                    else "请检查网络后重试。"
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                                if (!request.isForMainFrame) return
                                pageLoading = false
                                retryUrl = request.url.toString().takeIf { request.method.equals("GET", ignoreCase = true) }
                                pageError = if (retryUrl == null) "网页操作返回异常，请返回应用确认结果，避免重复提交。"
                                    else "网页服务暂不可用（HTTP ${response.statusCode}），请稍后重试。"
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onShowFileChooser(
                                view: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: WebChromeClient.FileChooserParams?,
                            ): Boolean {
                                val params = fileChooserParams ?: return false
                                return onShowFileChooser(filePathCallback, params)
                            }

                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress / 100f
                                if (newProgress >= 100) {
                                    pageLoading = false
                                }
                            }
                        }

                        webView = this
                        onWebViewCreated(this)
                        if (initialCookies.isEmpty()) {
                            loadUrl(initialUrl)
                        } else {
                            val browser = this
                            pageScope.launch {
                                val cookieManager = CookieManager.getInstance()
                                initialCookies.forEach { cookie ->
                                    suspendCancellableCoroutine<Unit> { continuation ->
                                        cookieManager.setCookie(cookie.url, cookie.value) {
                                            continuation.resume(Unit)
                                        }
                                    }
                                }
                                // Cookie 已写入内存即可访问页面，持久化不阻塞界面。
                                webIoScope.launch { cookieManager.flush() }
                                browser.loadUrl(initialUrl)
                            }
                        }
                    }
                },
            )

            AnimatedVisibility(
                visible = waitingForFirstFrame,
                enter = EnterTransition.None,
                exit = fadeOut(MotionTokens.standardTween()),
            ) {
                var showIndicator by remember { mutableStateOf(false) }
                LaunchedEffect(waitingForFirstFrame, pageLoading) {
                    if (waitingForFirstFrame) {
                        showIndicator = false
                        if (pageLoading) {
                            delay(MotionTokens.DurationMedium.toLong())
                            showIndicator = true
                        }
                    }
                }
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    if (showIndicator) {
                        Column(
                            modifier = Modifier.semantics {
                                contentDescription = "正在打开网页"
                                liveRegion = LiveRegionMode.Polite
                            },
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AppIconTile(
                                icon = Icons.Outlined.Language,
                                tint = MaterialTheme.colorScheme.primary,
                                background = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(52.dp),
                                shape = MaterialTheme.shapes.large,
                            )
                            AppTypingDots(dotSize = 4.dp)
                        }
                    }
                }
            }

            if (onConfirmLogin != null) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .onSizeChanged { loginFooterHeight = with(density) { it.height.toDp() } },
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("请在上方完成学习通登录，然后连接到 MY。", style = MaterialTheme.typography.bodySmall)
                        AppButton("已登录，连接账号", onClick = onConfirmLogin, modifier = Modifier.fillMaxWidth(), enabled = !pageLoading && pageError == null)
                    }
                }
            }

            pageError?.let { message ->
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppPanel(Modifier.widthIn(max = 360.dp)) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppIconTile(
                                        icon = Icons.Outlined.Language,
                                        tint = MaterialTheme.colorScheme.primary,
                                        background = MaterialTheme.colorScheme.primaryContainer,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "网页加载失败",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = message,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (retryUrl != null) {
                                        AppSecondaryButton("返回应用", onClick = onFinish, height = 40.dp)
                                        AppButton(
                                            text = "重新加载",
                                            onClick = { retryUrl?.let { webView?.loadUrl(it) } },
                                            icon = Icons.Outlined.Refresh,
                                            height = 40.dp,
                                        )
                                    } else {
                                        AppButton("返回应用", onClick = onFinish, height = 40.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = showNavigationProgress && pageError == null && pageLoading,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                AppLinearProgressIndicator(
                    progress = { loadProgress },
                    modifier = Modifier.fillMaxWidth(),
                    height = 6.dp,
                )
            }
        }
    }
}

private fun shouldRestoreInitialHash(initialUrl: String, currentUrl: String?, alreadyRestored: Boolean): Boolean {
    if (alreadyRestored || currentUrl.isNullOrBlank()) return false
    val initialHashIndex = initialUrl.indexOf('#')
    if (initialHashIndex <= 0 || '#' in currentUrl) return false
    return currentUrl == initialUrl.substring(0, initialHashIndex)
}

// 登录页只在 HTTPS，或站点已开启明文豁免时允许；其余情况不注入凭据。
private fun allowedAutoLoginTarget(loginUrl: String, allowInsecure: Boolean): java.net.URI? = runCatching {
    val target = java.net.URI(loginUrl)
    val scheme = target.scheme?.lowercase()
    if (scheme == "https" || (allowInsecure && scheme == "http")) target else null
}.getOrNull()

private fun defaultPortOf(uri: java.net.URI): Int = if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80

// 预检只要求启动地址与登录页同站点同协议：站点通常先落到首页再跳登录页。
internal fun isAutoLoginOrigin(currentUrl: String?, loginUrl: String, allowInsecure: Boolean = false): Boolean {
    if (currentUrl.isNullOrBlank()) return false
    val target = allowedAutoLoginTarget(loginUrl, allowInsecure) ?: return false
    return runCatching {
        val current = java.net.URI(currentUrl)
        val defaultPort = defaultPortOf(target)
        current.scheme?.lowercase() == target.scheme?.lowercase() &&
            !current.host.isNullOrBlank() && current.host.equals(target.host, ignoreCase = true) &&
            current.rawUserInfo == null &&
            (current.port.takeIf { it != -1 } ?: defaultPort) == (target.port.takeIf { it != -1 } ?: defaultPort)
    }.getOrDefault(false)
}

// 凭据只注入到登录页本身：主机、端口、协议以及路径都必须完全一致。
internal fun isAutoLoginPage(currentUrl: String?, loginUrl: String, allowInsecure: Boolean = false): Boolean {
    if (!isAutoLoginOrigin(currentUrl, loginUrl, allowInsecure)) return false
    return runCatching {
        val target = java.net.URI(loginUrl)
        target.rawUserInfo == null && java.net.URI(currentUrl).rawPath == target.rawPath
    }.getOrDefault(false)
}

private fun buildAutoLoginScript(autoLogin: ExternalApplicationAutoLogin): String {
    val username = JSONObject.quote(autoLogin.username)
    val password = JSONObject.quote(autoLogin.password)
    val homeUrl = autoLogin.homeUrl?.let(JSONObject::quote)
    return buildString {
        append("(function () {")
        append("if (window.__my_auto_login_done) return;")
        append("window.__my_auto_login_done = true;")
        append("var body = new URLSearchParams();")
        append("body.set('user', $username);")
        append("body.set('pass', $password);")
        append("fetch('/apisub.php?act=login', {")
        append("method: 'POST',")
        append("headers: { 'Content-Type': 'application/x-www-form-urlencoded' },")
        append("body: body.toString(),")
        append("credentials: 'include'")
        append("}).then(function (r) { return r.json(); }).then(function (d) {")
        append("if (d && d.code === 1) {")
        if (homeUrl != null) {
            append("location.href = $homeUrl;")
        } else {
            append("location.reload();")
        }
        append("} else { window.__my_auto_login_done = false; }")
        append("}).catch(function () { window.__my_auto_login_done = false; });")
        append("})();")
    }
}
