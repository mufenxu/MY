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

/**
 * 计算「本会话已向用户展示过的版本号」。
 *
 * 手动检查（或「关于」弹窗可见）时结果会由该弹窗直接呈现，因此即使不是自动启动提示弹出的，
 * 也要记为已展示；否则关闭「关于」弹窗后根级启动提示还会把同一个版本再弹一次。
 */
internal fun nextPromptedVersionCode(
    current: Int,
    info: AppUpdateInfo?,
    installedVersionCode: Int,
    presentedToUser: Boolean,
): Int = when {
    info == null || !info.isNewerThan(installedVersionCode) -> 0
    presentedToUser -> info.versionCode
    current == info.versionCode -> current
    else -> 0
}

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
