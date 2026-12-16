package cn.pxyb.mycontrol.ui

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.DEFAULT_HIDDEN_HOME_QUICK_ACTIONS
import cn.pxyb.mycontrol.data.HomeQuickAction
import cn.pxyb.mycontrol.data.PlatformUser
import cn.pxyb.mycontrol.data.QrLoginTarget
import cn.pxyb.mycontrol.data.QuickScenePreference
import cn.pxyb.mycontrol.data.SecurityData
import cn.pxyb.mycontrol.data.TotpEnrollment
import cn.pxyb.mycontrol.data.WebLoginLink
import cn.pxyb.mycontrol.ui.feature.profile.CacheStorageInfo
import cn.pxyb.mycontrol.ui.feature.profile.NetworkHealth
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.state.ActionUiState
import cn.pxyb.mycontrol.update.AppUpdateUiState

enum class DataSection { Overview, ExternalApplications, Incidents, Tasks, Backup, Iot, IotInsights, Ct8, Security, Todos, Campus, CampusGpa, CampusLife, CampusEnergy, CampusFreeClassrooms, FreeClassrooms, Resources, Notifications, DailyNews }

@Immutable
data class SectionLoadState(
    val refreshing: Boolean = false,
    val error: String? = null,
    val updatedAtMillis: Long? = null,
    val fromCache: Boolean = false,
    val cachedAtMillis: Long? = null,
    // 只有请求结束后仍依赖缓存才提示；启动预览不属于缓存回退。
    val cacheFallback: Boolean = false,
)

/**
 * 跨界面共享的会话与导航状态。
 *
 * `@Immutable` 是对 Compose 的承诺：集合字段必须整体替换（走 `copy(...)`），
 * 不允许对已发布实例里的 List/Map/Set 做原地 add/remove —— 那样重组会被跳过，
 * 且编译期与运行期都不会报错。领域数据请优先放进 `ui/feature/<域>/` 的 StateHolder。
 */
@Immutable
data class AppUiState(
    val booting: Boolean = true,
    val locked: Boolean = false,
    val appLockEnabled: Boolean = false,
    val user: PlatformUser? = null,
    val selectedTab: MainTab = MainTab.Overview,
    val pendingTabNavigation: MainTab? = null,
    val loginBusy: Boolean = false,
    val secondFactorRequired: Boolean = false,
    val recoveryCodeAllowed: Boolean = false,
    val loginEnrollment: TotpEnrollment? = null,
    val loginRecoveryCodes: List<String> = emptyList(),
    val botChallengeRequired: Boolean = false,
    val botChallengeReady: Boolean = false,
    val androidPasskeySupported: Boolean = false,
    val loginCapabilitiesLoading: Boolean = false,
    val loginCapabilitiesError: String? = null,
    val suggestedUsername: String = "",
    val deviceLoginBusy: Boolean = false,
    val deviceLoginQrDataUrl: String? = null,
    val deviceLoginError: String? = null,
    val refreshing: Boolean = false,
    val busyAction: String? = null,
    val actions: ActionUiState = ActionUiState(),
    val appUpdate: AppUpdateUiState = AppUpdateUiState(),
    val security: SecurityData? = null,
    val qrLoginOpen: Boolean = false,
    val qrLoginBusy: Boolean = false,
    val qrLoginTarget: QrLoginTarget? = null,
    val qrLoginError: String? = null,
    val pendingAuthenticatorUri: String? = null,
    val accountManagementOpen: Boolean = false,
    val googleAccountDeskOpen: Boolean = false,
    val githubProjectsOpen: Boolean = false,
    val globalSearchOpen: Boolean = false,
    val assistantOpen: Boolean = false,
    val assistantButtonVisible: Boolean = true,
    val workspaceDestination: WorkspaceDestination? = null,
    val pendingLibrarySeatMyReservations: Boolean = false,
    val pendingChaoxingOpen: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val networkOnline: Boolean = true,
    val offlineMode: Boolean = false,
    val cachedAtMillis: Long? = null,
    val sectionLoadStates: Map<DataSection, SectionLoadState> = emptyMap(),
    val homeQuickActionOrder: List<HomeQuickAction> = HomeQuickAction.entries,
    val hiddenHomeQuickActions: Set<HomeQuickAction> = DEFAULT_HIDDEN_HOME_QUICK_ACTIONS,
    val networkHealth: NetworkHealth = NetworkHealth(),
    val cacheStorageInfo: CacheStorageInfo = CacheStorageInfo(),
    val webLoginLink: WebLoginLink? = null,
    val pendingSceneId: String? = null,
    val quickScene: QuickScenePreference? = null,
)

/**
 * 写入单个分区的加载状态，并同步由分区状态派生的全局字段。
 *
 * [AppUiState.offlineMode] 与 [AppUiState.cachedAtMillis] 不是独立维护的：它们始终由
 * 「当前还有哪些分区依赖缓存」推出。因此任何改动分区状态的路径都必须走这里，
 * 否则界面会出现「数据已经刷新、离线横幅还挂着」「场景页控件一直禁用」这类错位。
 */
internal fun AppUiState.withSectionLoadState(
    section: DataSection,
    transform: (SectionLoadState) -> SectionLoadState,
): AppUiState {
    val sections = sectionLoadStates + (section to transform(sectionLoadStates[section] ?: SectionLoadState()))
    val fallbackSections = sections.values.filter { it.cacheFallback }
    return copy(
        sectionLoadStates = sections,
        offlineMode = fallbackSections.isNotEmpty(),
        cachedAtMillis = fallbackSections.mapNotNull { it.cachedAtMillis }.minOrNull(),
    )
}

internal fun AppUiState.isRefreshing(vararg sections: DataSection): Boolean =
    sections.any { sectionLoadStates[it]?.refreshing == true }

internal fun AppUiState.sectionError(vararg sections: DataSection): String? = sections
    .mapNotNull { sectionLoadStates[it]?.error }
    .firstOrNull()
