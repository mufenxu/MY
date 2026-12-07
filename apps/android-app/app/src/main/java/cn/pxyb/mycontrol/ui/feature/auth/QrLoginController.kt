package cn.pxyb.mycontrol.ui.feature.auth

import android.net.Uri
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.QrScanDestination
import cn.pxyb.mycontrol.ui.state.handleFeatureRequestFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 扫码分流与网页二维码登录审批控制器，从 AppViewModel 剥离以独立管理扫码请求状态。
 */
internal class QrLoginController(
    private val scope: CoroutineScope,
    private val api: PlatformApi,
    private val appState: MutableStateFlow<AppUiState>,
    private val onBindWaterValve: (String) -> Unit,
    private val forceReauthentication: (String) -> Unit,
) {
    private var pendingQrLogin: Pair<String, String>? = null
    private var qrLoginJob: Job? = null

    fun handleQrLoginUrl(rawUrl: String?) {
        if (rawUrl.isNullOrBlank()) return
        val parsed = parseQrLoginUrl(rawUrl)
        if (parsed == null) {
            appState.update {
                it.copy(qrLoginOpen = true, qrLoginTarget = null, qrLoginError = "二维码不是有效的 MY Platform 登录请求。")
            }
            return
        }
        pendingQrLogin = parsed
        if (appState.value.user != null && !appState.value.locked) {
            scanPendingQrLogin()
        }
    }

    fun scanQrCode(rawValue: String): QrScanDestination {
        if (appState.value.qrLoginBusy || appState.value.qrLoginTarget != null) {
            return QrScanDestination.Login
        }
        if (parseQrLoginUrl(rawValue) != null) {
            handleQrLoginUrl(rawValue)
            return QrScanDestination.Login
        }
        if (rawValue.trim().startsWith("otpauth://", ignoreCase = true)) {
            appState.update {
                it.copy(
                    qrLoginOpen = false,
                    pendingAuthenticatorUri = rawValue,
                    qrLoginBusy = false,
                    qrLoginTarget = null,
                    qrLoginError = null,
                )
            }
            return QrScanDestination.Authenticator
        }
        if (parseWaterValveSeqNo(rawValue) != null) {
            appState.update {
                it.copy(
                    qrLoginOpen = false,
                    qrLoginBusy = false,
                    qrLoginTarget = null,
                    qrLoginError = null,
                )
            }
            onBindWaterValve(rawValue)
            return QrScanDestination.WaterValve
        }
        appState.update {
            it.copy(qrLoginOpen = true, qrLoginTarget = null, qrLoginError = "未识别的二维码，请扫描网页登录、验证器或饮水机二维码。")
        }
        return QrScanDestination.Unsupported
    }

    fun resetQrScanner() {
        qrLoginJob?.cancel()
        qrLoginJob = null
        pendingQrLogin = null
        appState.update {
            it.copy(qrLoginOpen = true, qrLoginBusy = false, qrLoginTarget = null, qrLoginError = null)
        }
    }

    fun closeQrLogin() {
        qrLoginJob?.cancel()
        qrLoginJob = null
        pendingQrLogin = null
        appState.update {
            it.copy(qrLoginOpen = false, qrLoginBusy = false, qrLoginTarget = null, qrLoginError = null)
        }
    }

    fun rejectQrLogin() {
        val target = appState.value.qrLoginTarget ?: return closeQrLogin()
        if (appState.value.let { it.qrLoginBusy || it.user == null || it.locked || it.busyAction == "logout" }) return
        qrLoginJob = scope.launch {
            appState.update { it.copy(qrLoginBusy = true, qrLoginError = null) }
            try {
                api.withRequestMetadata(allowCache = false) { api.auth.rejectQrLogin(target.requestId) }
                appState.update {
                    it.copy(qrLoginOpen = false, qrLoginTarget = null, message = "已拒绝本次网页登录。")
                }
            } catch (error: Throwable) {
                handleFeatureRequestFailure(error, forceReauthentication)
                appState.update { it.copy(qrLoginError = qrErrorMessage(error)) }
            } finally {
                if (isActive) appState.update { it.copy(qrLoginBusy = false) }
            }
        }
    }

    fun approveQrLogin(requestCredential: suspend (String) -> String) {
        val target = appState.value.qrLoginTarget ?: return
        if (appState.value.let { it.qrLoginBusy || it.user == null || it.locked || it.busyAction == "logout" } || target.status == "approved") return
        if (target.confirmationMethod != "passkey" || !appState.value.androidPasskeySupported) {
            appState.update { it.copy(qrLoginError = "服务器尚未关联当前 Android App 的签名证书。") }
            return
        }
        qrLoginJob = scope.launch {
            appState.update { it.copy(qrLoginBusy = true, qrLoginError = null) }
            try {
                val approved = api.withRequestMetadata(allowCache = false) {
                    val challenge = api.auth.beginQrPasskey(target.requestId)
                    api.auth.approveQrWithPasskey(
                        target.requestId,
                        challenge,
                        requestCredential(challenge.optionsJson),
                    )
                }.value
                appState.update {
                    it.copy(qrLoginTarget = approved, message = "网页登录已安全批准。")
                }
            } catch (error: Throwable) {
                handleFeatureRequestFailure(error, forceReauthentication)
                appState.update { it.copy(qrLoginError = qrErrorMessage(error)) }
            } finally {
                if (isActive) appState.update { it.copy(qrLoginBusy = false) }
            }
        }
    }

    fun scanPendingQrLogin() {
        val pending = pendingQrLogin ?: return
        if (appState.value.let { it.user == null || it.locked || it.qrLoginBusy || it.busyAction == "logout" }) return
        qrLoginJob = scope.launch {
            appState.update {
                it.copy(qrLoginOpen = true, qrLoginBusy = true, qrLoginTarget = null, qrLoginError = null)
            }
            try {
                val target = api.withRequestMetadata(allowCache = false) { api.auth.scanQrLogin(pending.first, pending.second) }.value
                pendingQrLogin = null
                appState.update { it.copy(qrLoginTarget = target) }
            } catch (error: Throwable) {
                handleFeatureRequestFailure(error, forceReauthentication)
                pendingQrLogin = null
                appState.update { it.copy(qrLoginError = qrErrorMessage(error)) }
            } finally {
                if (isActive) appState.update { it.copy(qrLoginBusy = false) }
            }
        }
    }

    fun clearPendingTarget() {
        pendingQrLogin = null
    }

    fun clearPendingJob() {
        qrLoginJob = null
    }
}

internal fun parseQrLoginUrl(rawUrl: String): Pair<String, String>? {
    return runCatching {
        val uri = Uri.parse(rawUrl)
        val expectedHost = Uri.parse(BuildConfig.PLATFORM_BASE_URL).host
        if (uri.scheme != "https" || uri.host != expectedHost || uri.path != "/app/qr-login") return null
        val requestId = uri.getQueryParameter("requestId").orEmpty()
        val fragment = Uri.parse("https://local.invalid/?${uri.fragment.orEmpty()}")
        val scanToken = fragment.getQueryParameter("scanToken").orEmpty()
        if (!requestId.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")) || scanToken.length !in 32..128) return null
        requestId to scanToken
    }.getOrNull()
}

internal fun parseWaterValveSeqNo(rawCode: String): String? {
    val value = rawCode.trim()
    if (value.isEmpty()) return null
    if (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) {
        return runCatching {
            val uri = Uri.parse(value)
            val hashQuery = uri.fragment.orEmpty().substringAfter('?', "")
            val fragmentUri = Uri.parse("https://local.invalid/?$hashQuery")
            uri.getQueryParameter("sn") ?: fragmentUri.getQueryParameter("sn")
        }.getOrNull()?.takeIf { it.length == 12 }
    }
    if (value.matches(Regex("^[A-Za-z0-9]{12}$"))) return value
    val parts = value.split("_")
    return parts.getOrNull(2)?.takeIf { it.length == 12 }
}

internal fun qrErrorMessage(error: Throwable): String {
    val apiError = error as? ApiException
    return when (apiError?.code) {
        "QR_LOGIN_UNAVAILABLE", "QR_LOGIN_EXPIRED" -> "二维码已过期或已被使用，请在网页刷新后重试。"
        "QR_PASSKEY_REQUIRED" -> "超级管理员需先在账号安全设置中绑定 Passkey。"
        "QR_ANDROID_PASSKEY_UNAVAILABLE" -> "服务器尚未关联当前 Android App 的签名证书。"
        "QR_PASSKEY_INVALID" -> "Passkey 验证失败，未批准网页登录。"
        else -> error.message ?: "扫码登录操作失败，请稍后重试。"
    }
}
