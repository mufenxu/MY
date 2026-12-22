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
