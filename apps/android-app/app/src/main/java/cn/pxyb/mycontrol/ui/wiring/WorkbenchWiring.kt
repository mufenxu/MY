package cn.pxyb.mycontrol.ui.wiring

import cn.pxyb.mycontrol.data.GoogleAccountStore
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.canRunRequest
import cn.pxyb.mycontrol.ui.feature.google.GoogleAccountsStateHolder
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataStateHolder
import cn.pxyb.mycontrol.ui.feature.overview.WorkspaceDataStateHolder
import cn.pxyb.mycontrol.ui.feature.projects.GitHubProjectsStateHolder
import cn.pxyb.mycontrol.ui.feature.registry.RegistryImagesStateHolder
import cn.pxyb.mycontrol.ui.feature.releases.AndroidReleaseStateHolder
import cn.pxyb.mycontrol.ui.feature.scenes.ScenesController
import cn.pxyb.mycontrol.ui.feature.tools.HeatPumpStateHolder
import cn.pxyb.mycontrol.ui.feature.tools.IotDataStateHolder
import cn.pxyb.mycontrol.ui.feature.tools.RelayFeedbackStateHolder
import cn.pxyb.mycontrol.ui.feature.unicom.UnicomStateHolder
import cn.pxyb.mycontrol.ui.feature.updates.AppUpdateStateHolder
import cn.pxyb.mycontrol.ui.state.ActionStateHolder
import cn.pxyb.mycontrol.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * 工作台与外部数据域的 StateHolder 组装（2026-12-31 从 AppViewModel 主体拆出）：
 * 运维数据、IoT 设备与场景、外部应用/每日新闻、GitHub 仓库、镜像仓库图片、
 * 应用更新与发布中心、Google 账号台账、联通查询、热泵与继电器反馈。
 *
 * 只做依赖装配，不含业务逻辑；刷新联动（refreshIot）与桌面小组件发布
 * （onPublishWidget）仍由 AppViewModel 经构造参数传入。
 */
internal class WorkbenchWiring(
    private val scope: CoroutineScope,
    private val api: PlatformApi,
    appUpdateManager: AppUpdateManager,
    googleAccountStore: GoogleAccountStore,
    sessionStore: SessionStore,
    private val mutableState: MutableStateFlow<AppUiState>,
    private val actions: ActionStateHolder,
    forceReauthentication: (String) -> Unit,
    refreshIot: () -> Unit,
    onPublishWidget: suspend () -> Unit,
) {
    val appUpdates = AppUpdateStateHolder(scope, appUpdateManager) { message ->
        mutableState.update { it.copy(message = message, error = null) }
    }
    val androidReleases = AndroidReleaseStateHolder(scope, api, appUpdateManager, appUpdates, forceReauthentication)
    val androidReleaseState = androidReleases.state
    val registryImages = RegistryImagesStateHolder(scope, api, forceReauthentication)
    val registryImagesState = registryImages.state
    val githubProjects = GitHubProjectsStateHolder(
        scope,
        api,
        canRequest = { mutableState.value.canRunRequest() },
        onError = { message -> mutableState.update { it.copy(error = message) } },
        onMessage = { message -> mutableState.update { it.copy(message = message) } },
        confirmationMutex = actions.confirmationMutex,
        onSessionExpired = forceReauthentication,
    )
    val githubProjectsState = githubProjects.state
    internal val heatPump = HeatPumpStateHolder(
        scope, api.heatPump, { mutableState.value.canRunRequest() },
        onMessage = { message -> mutableState.update { it.copy(message = message) } },
        onError = { message -> mutableState.update { it.copy(error = message) } },
        onSessionExpired = forceReauthentication,
    )
    val operationsData = OperationsDataStateHolder(scope, api.operations, forceReauthentication)
    val workspaceData = WorkspaceDataStateHolder(scope, api.workspace, forceReauthentication)
    val iotData = IotDataStateHolder(scope, api.iot, forceReauthentication)
    val relayFeedback = RelayFeedbackStateHolder(scope, forceReauthentication)
    val unicom = UnicomStateHolder(
        scope, api.unicom,
        canRun = { mutableState.value.canRunRequest() },
        onSessionExpired = forceReauthentication,
    )
    val googleAccounts = GoogleAccountsStateHolder(
        scope,
        api,
        googleAccountStore,
        sessionStore,
        appState = { mutableState.value },
        actions = actions,
        onError = { message -> mutableState.update { it.copy(error = message) } },
        onMessage = { message -> mutableState.update { it.copy(message = message) } },
        onSessionExpired = forceReauthentication,
    )
    val scenes = ScenesController(iotData, api.iot, actions, mutableState, refreshIot, onPublishWidget)
}
