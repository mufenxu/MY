package cn.pxyb.mycontrol.ui.feature.profile

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.AlertPreferences
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.data.PlatformUser
import cn.pxyb.mycontrol.data.SecurityData
import cn.pxyb.mycontrol.data.WebLoginLink
import cn.pxyb.mycontrol.data.activeUnreadCount
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.SectionLoadState
import cn.pxyb.mycontrol.ui.formatBytes
import cn.pxyb.mycontrol.ui.isRefreshing
import cn.pxyb.mycontrol.ui.sectionError
import cn.pxyb.mycontrol.ui.state.actionResources
import cn.pxyb.mycontrol.update.AppUpdateUiState

@Immutable
data class NetworkHealth(
    val latencyMs: Long? = null,
    val status: String = "unknown",
    val gatewayUrl: String = "",
    val checkedAtMillis: Long? = null,
    val dnsOk: Boolean = true,
    val apiOk: Boolean = true,
    val message: String? = null,
    val certificateDaysRemaining: Long? = null,
    val checks: List<NetworkCheckResult> = emptyList(),
)

@Immutable
data class NetworkCheckResult(
    val label: String,
    val ok: Boolean,
    val detail: String,
)

@Immutable
data class CacheStorageInfo(
    val snapshotSizeBytes: Long = 0L,
    val cacheDirSizeBytes: Long = 0L,
    val measured: Boolean = false,
    val lastCleanedAtMillis: Long? = null,
)

@Immutable
data class ProfileUiState(
    val refreshing: Boolean,
    val sectionError: String?,
    val busyAction: String?,
    val clearingCache: Boolean,
    val user: PlatformUser?,
    val security: SecurityData?,
    val alertPreferences: AlertPreferences = AlertPreferences(),
    val appUpdate: AppUpdateUiState = AppUpdateUiState(),
    val webLoginLink: WebLoginLink? = null,
    val cacheStorageInfo: CacheStorageInfo = CacheStorageInfo(),
    val unreadAlerts: Int = 0,
    val assistantButtonVisible: Boolean = true,
    val offlineMode: Boolean = false,
    val pendingTodoMutations: Int = 0,
    val sectionLoadStates: Map<DataSection, SectionLoadState> = emptyMap(),
) {
    val cacheLabel: String
        get() = when {
            clearingCache -> "清理中"
            !cacheStorageInfo.measured -> "统计中"
            else -> formatBytes(cacheStorageInfo.snapshotSizeBytes + cacheStorageInfo.cacheDirSizeBytes)
        }

    val syncingCount = sectionLoadStates.values.count { it.refreshing }
    val failedCount = sectionLoadStates.values.count { !it.error.isNullOrBlank() }
    val latestSync = sectionLoadStates.values.asSequence()
        .filterNot { it.fromCache }
        .mapNotNull { it.updatedAtMillis }
        .maxOrNull()
    val syncLabel: String
        get() = when {
            syncingCount > 0 -> "$syncingCount 个模块同步中"
            failedCount > 0 -> "$failedCount 个模块同步失败"
            offlineMode -> "正在使用离线数据"
            pendingTodoMutations > 0 -> "$pendingTodoMutations 项待办等待上传"
            latestSync == null -> "等待首次同步"
            else -> "同步正常"
        }
}

internal val AppThemePreference.displayName: String
    get() = when (this) {
        AppThemePreference.System -> "跟随系统"
        AppThemePreference.Light -> "浅色"
        AppThemePreference.Dark -> "深色"
        AppThemePreference.Dynamic -> "动态取色"
    }

internal fun AppUiState.toProfileUiState(personal: PersonalWorkspaceUiState) = ProfileUiState(
    refreshing = isRefreshing(DataSection.Security),
    sectionError = sectionError(DataSection.Security),
    busyAction = busyAction ?: actions.running.firstOrNull { "security" in actionResources(it) },
    clearingCache = "clear-cache" in actions.running,
    user = user,
    security = security,
    alertPreferences = personal.alertPreferences,
    appUpdate = appUpdate,
    webLoginLink = webLoginLink,
    cacheStorageInfo = cacheStorageInfo,
    unreadAlerts = personal.alerts.activeUnreadCount(),
    assistantButtonVisible = assistantButtonVisible,
    offlineMode = offlineMode,
    pendingTodoMutations = personal.pendingTodoMutations,
    sectionLoadStates = sectionLoadStates,
)
