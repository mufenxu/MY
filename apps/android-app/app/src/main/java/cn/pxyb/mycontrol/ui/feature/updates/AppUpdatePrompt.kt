package cn.pxyb.mycontrol.ui.feature.updates

import cn.pxyb.mycontrol.update.AppUpdateInfo
import cn.pxyb.mycontrol.update.AppUpdatePhase
import cn.pxyb.mycontrol.update.DismissedUpdatePrompt

internal const val AUTO_UPDATE_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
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

    val hasRecentSuccess = lastSuccessAtMs > 0L &&
        nowMs >= lastSuccessAtMs &&
        (nowMs - lastSuccessAtMs) < AUTO_UPDATE_CHECK_INTERVAL_MS
    if (hasRecentSuccess) return false

    if (forceOnNetworkRecovery) {
        return lastSuccessAtMs <= 0L ||
            lastFailureAtMs > lastSuccessAtMs ||
            nowMs < lastSuccessAtMs ||
            (nowMs - lastSuccessAtMs) >= AUTO_UPDATE_CHECK_INTERVAL_MS
    }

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
