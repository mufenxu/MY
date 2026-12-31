package cn.pxyb.mycontrol.ui.feature.updates

import cn.pxyb.mycontrol.update.AppUpdateInfo
import cn.pxyb.mycontrol.update.AppUpdatePhase
import cn.pxyb.mycontrol.update.DismissedUpdatePrompt

internal const val FAILED_UPDATE_CHECK_RETRY_MS = 15L * 60L * 1000L
internal const val DISMISSED_UPDATE_PROMPT_COOLDOWN_MS = 24L * 60L * 60L * 1000L

internal fun shouldAutoCheckForUpdate(
    isDebug: Boolean,
    phase: AppUpdatePhase,
    lastSuccessAtMs: Long,
    lastFailureAtMs: Long,
    nowMs: Long,
    forceOnNetworkRecovery: Boolean = false,
): Boolean {
    if (isDebug) return false
    if (phase in setOf(
            AppUpdatePhase.Checking,
            AppUpdatePhase.Downloading,
            AppUpdatePhase.ReadyToInstall,
            AppUpdatePhase.InstallPermissionRequired,
            AppUpdatePhase.Installing,
        )
    ) {
        return false
    }

    // 网络刚恢复时无条件补检，绕过失败退避。
    if (forceOnNetworkRecovery) return true

    // 失败退避：仅在最近一次为失败且仍在 15 分钟退避期内时跳过，避免弱网时反复请求。
    // 成功检查不再设置 12 小时节流，因此每次启动、切回前台都会重新检查。
    val inFailureBackoff = lastFailureAtMs > lastSuccessAtMs &&
        nowMs >= lastFailureAtMs &&
        (nowMs - lastFailureAtMs) < FAILED_UPDATE_CHECK_RETRY_MS
    return !inFailureBackoff
}

internal fun isStartupUpdatePromptCoolingDown(
    versionCode: Int,
    dismissed: DismissedUpdatePrompt?,
    nowMs: Long,
): Boolean = dismissed != null &&
    dismissed.versionCode == versionCode &&
    nowMs >= dismissed.dismissedAtMs &&
    (nowMs - dismissed.dismissedAtMs) < DISMISSED_UPDATE_PROMPT_COOLDOWN_MS

internal fun shouldShowStartupUpdatePrompt(
    phase: AppUpdatePhase,
    destination: String,
    info: AppUpdateInfo?,
    installedVersionCode: Int,
    hasPromptedInSession: Boolean,
    dismissedPrompt: DismissedUpdatePrompt?,
    nowMs: Long,
): Boolean {
    if (phase != AppUpdatePhase.Available || info == null) return false
    if (destination != "app" && destination != "login") return false
    if (info.isRequiredFor(installedVersionCode)) return true
    if (hasPromptedInSession) return false
    return !isStartupUpdatePromptCoolingDown(info.versionCode, dismissedPrompt, nowMs)
}
