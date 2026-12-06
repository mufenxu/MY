package cn.pxyb.mycontrol.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppErrorState
import cn.pxyb.mycontrol.ui.feature.pickup.PickupIdentityCodeScreen
import cn.pxyb.mycontrol.ui.feature.pickup.PickupIdentityProvider
import cn.pxyb.mycontrol.ui.theme.MYControlTheme
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.util.authenticateDevice
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator

private val webIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LoginBotChallengeDialog(onDismiss: () -> Unit, onVerified: (String) -> Unit) {
    val origin = remember { Uri.parse(BuildConfig.PLATFORM_BASE_URL) }
    var revision by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val verifiedCallback by rememberUpdatedState(onVerified)
    AppDialog(
        title = "人机验证",
        subtitle = "完成验证后将返回登录页面。",
        onDismissRequest = onDismiss,
        footer = { AppDialogSecondaryButton(text = "返回登录", onClick = onDismiss, modifier = Modifier.fillMaxWidth()) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            error?.let { message -> AppFeedbackBanner(message, error = true, onRetry = { error = null; revision++ }) }
        }
    }
}

class PlatformWebActivity : ComponentActivity() {

    private val showingPickupCodes by lazy { intent.getBooleanExtra(EXTRA_PICKUP_CODES, false) }
    private var webViewInstance: WebView? = null
    private val sessionStore by lazy { SessionStore(this) }
    private var webOwner: String? = null
    private var webPrepared by mutableStateOf(false)
    private var webUnlocked by mutableStateOf(false)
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
        webOwner = sessionStore.readActiveUsername()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        webDownloadSupport = PlatformWebDownloadSupport(this) { webViewInstance }

        val initialUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val initialTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "管理后台" }
        val trustedDownloadUrl = intent.getStringExtra(EXTRA_TRUSTED_DOWNLOAD_URL)
        val autoLogin = intent.getStringExtra(EXTRA_AUTO_LOGIN_LOGIN_URL)?.takeIf { it.isNotBlank() }?.let { loginUrl ->
            ExternalApplicationAutoLogin(
                loginUrl = loginUrl,
                username = intent.getStringExtra(EXTRA_AUTO_LOGIN_USERNAME).orEmpty(),
                password = intent.getStringExtra(EXTRA_AUTO_LOGIN_PASSWORD).orEmpty(),
                homeUrl = intent.getStringExtra(EXTRA_AUTO_LOGIN_HOME_URL)?.takeIf { it.isNotBlank() },
                allowInsecure = intent.getBooleanExtra(EXTRA_AUTO_LOGIN_ALLOW_INSECURE, false),
            )
        }
        if (autoLogin != null && !isAutoLoginOrigin(initialUrl, autoLogin.loginUrl, autoLogin.allowInsecure)) {
            Toast.makeText(this, "自动登录地址未通过安全验证：启动地址需与登录页同一站点，或为该站点配置 HTTPS。", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val initialCookies = intent.getStringArrayListExtra(EXTRA_INITIAL_COOKIE_URLS).orEmpty()
            .zip(intent.getStringArrayListExtra(EXTRA_INITIAL_COOKIE_VALUES).orEmpty())
            .mapNotNull { (url, value) ->
                if (url.startsWith("https://") && "=" in value) PlatformWebCookie(url, value) else null
            }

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
                        val webContent: @Composable (PickupIdentityProvider?) -> Unit = { provider ->
                            key(provider) {
                                PlatformWebScreen(
                                    initialUrl = provider?.entryUrl ?: initialUrl,
                                    initialTitle = initialTitle,
                                    trustedDownloadUrl = trustedDownloadUrl,
                                    initialCookies = initialCookies,
                                    autoLogin = autoLogin,
                                    webDownloadSupport = webDownloadSupport,
                                    pickupProvider = provider,
                                    onFinish = ::finish,
                                    onWebViewCreated = {
                                        webViewInstance = it
                                        it.visibility = if (webUnlocked) View.VISIBLE else View.INVISIBLE
                                    },
                                    onPickupWebViewReleased = ::releaseWebView,
                                    onShowFileChooser = ::showFileChooser,
                                    onConfirmLogin = if (
                                        intent.getBooleanExtra(EXTRA_CHAOXING_LOGIN, false) && initialUrl == "https://i.chaoxing.com"
                                    ) ::completeChaoxingLogin else null,
                                )
                            }
                        }
                        if (showingPickupCodes) {
                            PickupIdentityCodeScreen(
                                onBack = ::goBackOrFinish,
                                onRefresh = { webViewInstance?.loadUrl(it.entryUrl) },
                                onOpenPinduoduo = ::openPinduoduoIdentityCode,
                                webContent = webContent,
                            )
                        } else {
                            webContent(null)
                        }
                    }
                    if (!webUnlocked) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column(
                                Modifier.padding(32.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("验证身份后继续访问网页", style = MaterialTheme.typography.titleMedium)
                                AppButton("解锁网页", onClick = ::resumeProtectedPage, loading = unlocking)
                                AppSecondaryButton("返回应用", onClick = ::returnToApp)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun completeChaoxingLogin() {
        if (!webUnlocked || !sessionStore.hasSession() || sessionStore.isLocked() || sessionStore.readActiveUsername() != webOwner) return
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
                    webUnlocked = false
                    webViewInstance?.visibility = View.INVISIBLE
                    if (!authenticateDevice("解锁 MY Control", "验证身份后继续访问网页")) return@launch
                    val unlocked = withContext(Dispatchers.IO) { runCatching { sessionStore.unlock() }.getOrDefault(false) }
                    if (!unlocked) return@launch
                }
                WebSessionStore.awaitCleared()
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                if (!sessionStore.hasSession() || sessionStore.isLocked() || sessionStore.readActiveUsername() != webOwner) return@launch
                webPrepared = true
                webUnlocked = true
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
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (sessionStore.isLockEnabled()) {
            webUnlocked = false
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
        if (!showingPickupCodes) webViewInstance?.let(::releaseWebView)
        val uploadsDirectory = uploadCacheDirectory
        val pendingWork = lifecycleScope.coroutineContext[Job]
        webIoScope.launch {
            // 活动销毁会取消这些任务；等待复制任务退出后再清理文件。
            pendingWork?.join()
            uploadsDirectory.deleteRecursively()
        }
        if (isFinishing) {
            listOf(EXTRA_AUTO_LOGIN_USERNAME, EXTRA_AUTO_LOGIN_PASSWORD, EXTRA_INITIAL_COOKIE_URLS, EXTRA_INITIAL_COOKIE_VALUES)
                .forEach(intent::removeExtra)
        }
        super.onDestroy()
    }

    private fun releaseWebView(view: WebView) {
        if (webViewInstance === view) webViewInstance = null
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.clearHistory()
        view.destroy()
    }

    private fun goBackOrFinish() {
        val view = webViewInstance
        if (view?.canGoBack() == true) view.goBack() else finish()
    }

    private fun openPinduoduoIdentityCode() {
        val link = Uri.parse("pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE")
        val intent = Intent(Intent.ACTION_VIEW, link).setPackage("com.xunmeng.pinduoduo")
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "请安装或更新拼多多 App 后再打开身份码。", Toast.LENGTH_SHORT).show()
        }
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.flags and (android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED or android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) return true
        return super.dispatchTouchEvent(event)
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val RESULT_CHAOXING_SESSION = "chaoxing_login_session"
        private const val EXTRA_CHAOXING_LOGIN = "chaoxing_login"
        private const val EXTRA_PICKUP_CODES = "extra_pickup_codes"
        private const val EXTRA_TRUSTED_DOWNLOAD_URL = "extra_trusted_download_url"
        private const val EXTRA_INITIAL_COOKIE_URLS = "extra_initial_cookie_urls"
        private const val EXTRA_INITIAL_COOKIE_VALUES = "extra_initial_cookie_values"
        private const val EXTRA_AUTO_LOGIN_LOGIN_URL = "extra_auto_login_login_url"
        private const val EXTRA_AUTO_LOGIN_USERNAME = "extra_auto_login_username"
        private const val EXTRA_AUTO_LOGIN_PASSWORD = "extra_auto_login_password"
        private const val EXTRA_AUTO_LOGIN_HOME_URL = "extra_auto_login_home_url"
        private const val EXTRA_AUTO_LOGIN_ALLOW_INSECURE = "extra_auto_login_allow_insecure"
        private const val WEBVIEW_UPLOAD_CACHE_DIR = "webview-uploads"

        fun createChaoxingLoginIntent(context: Context): Intent =
            createIntent(context, "https://i.chaoxing.com", "连接学习通").putExtra(EXTRA_CHAOXING_LOGIN, true)

        internal fun createPickupCodeIntent(context: Context): Intent =
            Intent(context, PlatformWebActivity::class.java).putExtra(EXTRA_PICKUP_CODES, true)

        fun createIntent(
            context: Context,
            url: String,
            title: String? = null,
            trustedDownloadUrl: String? = null,
            initialCookies: List<PlatformWebCookie> = emptyList(),
            autoLogin: ExternalApplicationAutoLogin? = null,
        ): Intent {
            return Intent(context, PlatformWebActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                trustedDownloadUrl?.let { putExtra(EXTRA_TRUSTED_DOWNLOAD_URL, it) }
                autoLogin?.let {
                    putExtra(EXTRA_AUTO_LOGIN_LOGIN_URL, it.loginUrl)
                    putExtra(EXTRA_AUTO_LOGIN_USERNAME, it.username)
                    putExtra(EXTRA_AUTO_LOGIN_PASSWORD, it.password)
                    putExtra(EXTRA_AUTO_LOGIN_ALLOW_INSECURE, it.allowInsecure)
                    it.homeUrl?.let { homeUrl -> putExtra(EXTRA_AUTO_LOGIN_HOME_URL, homeUrl) }
                }
                if (initialCookies.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_INITIAL_COOKIE_URLS, ArrayList(initialCookies.map { it.url }))
                    putStringArrayListExtra(EXTRA_INITIAL_COOKIE_VALUES, ArrayList(initialCookies.map { it.value }))
                }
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
    pickupProvider: PickupIdentityProvider?,
    onFinish: () -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onPickupWebViewReleased: (WebView) -> Unit,
    onShowFileChooser: (
        ValueCallback<Array<Uri>>?,
        WebChromeClient.FileChooserParams,
    ) -> Boolean,
    onConfirmLogin: (() -> Unit)? = null,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var restoredInitialHash by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var retryUrl by remember { mutableStateOf<String?>(null) }
    val dark = isAppInDarkTheme()
    val webBackground = MaterialTheme.colorScheme.background.toArgb()
    val webTextZoom = (LocalDensity.current.fontScale * 100).roundToInt()
    val density = LocalDensity.current
    val pageScope = rememberCoroutineScope()
    var loginFooterHeight by remember { mutableStateOf(0.dp) }

    BackHandler(enabled = pickupProvider == null) {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            onFinish()
        }
    }

    val webInsets = if (pickupProvider == null) {
        // 动画期间保持网页视口高度，结束后更新，避免后台逐帧重排。
        Modifier.statusBarsPadding()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.imeAnimationSource)
    } else {
        Modifier
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier.fillMaxSize().then(webInsets),
        ) {
            // 1. 原生全屏沉浸 WebView 容器
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(bottom = if (onConfirmLogin != null) loginFooterHeight else 0.dp),
                onRelease = { if (pickupProvider != null) onPickupWebViewReleased(it) },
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

                        if (pickupProvider == null) webDownloadSupport.attachTo(this, trustedDownloadUrl)

                        webViewClient = object : WebViewClient() {
                            private var sawPinduoduoLogin = false
                            private var restoredPinduoduoEntry = false

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (pickupProvider == null) webDownloadSupport.closeMessagePort()
                                super.onPageStarted(view, url, favicon)
                                if (pickupProvider != null) {
                                    val page = url?.let(Uri::parse)
                                    if (page == null || !pickupProvider.allowsNavigation(page)) {
                                        view?.stopLoading()
                                        pageLoading = false
                                        pageError = "取件网页跳转到了未受支持的地址。"
                                        retryUrl = initialUrl
                                        return
                                    }
                                    if (pickupProvider == PickupIdentityProvider.Pinduoduo &&
                                        page.host == "m.pinduoduo.net" && page.path == "/login.html"
                                    ) {
                                        sawPinduoduoLogin = true
                                    }
                                }
                                pageLoading = true
                                loadProgress = 0f
                                pageError = null
                                retryUrl = null
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (pageError != null) {
                                    pageLoading = false
                                    return
                                }
                                if (pickupProvider == PickupIdentityProvider.Pinduoduo &&
                                    sawPinduoduoLogin && !restoredPinduoduoEntry &&
                                    view != null && url != null && view.url == url
                                ) {
                                    val page = Uri.parse(url)
                                    if (page.host == "m.pinduoduo.net" && page.path == "/index.html") {
                                        // 官方验证有时返回首页。只补一次跳转，避免与登录页反复互跳。
                                        restoredPinduoduoEntry = true
                                        view.loadUrl(initialUrl)
                                        return
                                    }
                                }
                                if (pickupProvider == null) view?.let(webDownloadSupport::connectImageDownloadPort)
                                if (shouldRestoreInitialHash(initialUrl, url, restoredInitialHash)) {
                                    restoredInitialHash = true
                                    view?.loadUrl(initialUrl)
                                    return
                                }
                                if (pickupProvider == null && autoLogin != null && isAutoLoginPage(url, autoLogin.loginUrl, autoLogin.allowInsecure)) {
                                    view?.evaluateJavascript(
                                        buildAutoLoginScript(autoLogin),
                                        null,
                                    )
                                }
                                pageLoading = false
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase() ?: return false
                                if (pickupProvider != null) {
                                    return scheme != "https" ||
                                        (request.isForMainFrame && !pickupProvider.allowsNavigation(uri))
                                }
                                if (scheme == "http" || scheme == "https") {
                                    return false // 在当前 WebView 内部直接加载
                                }
                                return runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    true
                                }.getOrDefault(false)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: android.webkit.WebResourceError) {
                                if (!request.isForMainFrame) return
                                pageLoading = false
                                retryUrl = request.url.toString().takeIf { request.method.equals("GET", ignoreCase = true) }
                                pageError = if (retryUrl == null) "网页操作未完成，请返回应用确认结果，避免重复提交。"
                                    else "网页暂时无法打开，请检查网络后重新加载。"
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
                                if (pickupProvider != null) return false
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

            // 2. 极简悬浮微加载条（仅在页面加载时显示，0 高度占用）
            pageError?.let { message ->
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AppErrorState(
                            title = "网页加载失败", message = message,
                            retryText = if (retryUrl != null) "重新加载" else "返回应用",
                            onRetry = {
                                val target = retryUrl
                                if (target == null) onFinish() else webView?.loadUrl(target)
                            },
                        )
                        if (retryUrl != null) AppSecondaryButton("返回应用", onClick = onFinish)
                    }
                }
            }
            AnimatedVisibility(
                visible = pageError == null && pageLoading,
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
