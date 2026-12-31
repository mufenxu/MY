package cn.pxyb.mycontrol.ui.wiring

import android.app.Application
import cn.pxyb.mycontrol.AlertNotifier
import cn.pxyb.mycontrol.AppContainer
import cn.pxyb.mycontrol.data.AssistantHistoryStore
import cn.pxyb.mycontrol.data.AssistantPreferences
import cn.pxyb.mycontrol.data.PersonalWorkspaceStore
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.TodoRepository
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.canRunRequest
import cn.pxyb.mycontrol.ui.feature.assistant.AssistantChatController
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseLedgerStateHolder
import cn.pxyb.mycontrol.ui.feature.notifications.NotificationController
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.ui.feature.overview.WorkspaceDataUiState
import cn.pxyb.mycontrol.ui.feature.todos.ScreenshotStateHolder
import cn.pxyb.mycontrol.ui.feature.todos.TodoController
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 个人工作台域的 StateHolder 组装（2026-12-31 从 AppViewModel 主体拆出）：
 * 待办、通知、提醒、助手会话、待办截屏识别与记账台账。
 *
 * 助手会话按账号生命周期使用 [assistantScope]（AppViewModel 的账号请求作用域），
 * 其跨域快照读取（校园/运维/外部应用）以惰性取值函数传入，避免装配期触达
 * 尚未构造完成的其它域。通知控制器的懒加载依赖 alertNotifier 提供者与
 * AppViewModel 的远程通知同步入口，同样经构造参数交接。
 */
internal class PersonalWiring(
    parentScope: CoroutineScope,
    assistantScope: CoroutineScope,
    application: Application,
    api: PlatformApi,
    sessionStore: SessionStore,
    personalStore: PersonalWorkspaceStore,
    container: AppContainer,
    private val mutableState: MutableStateFlow<AppUiState>,
    assistantHistoryStore: AssistantHistoryStore,
    assistantPreferences: AssistantPreferences,
    forceReauthentication: (String) -> Unit,
    alertNotifier: () -> AlertNotifier,
    syncNotifications: () -> Unit,
    campusState: () -> CampusDataUiState,
    operationsState: () -> OperationsDataUiState,
    workspaceState: () -> WorkspaceDataUiState,
) {
    val personal = PersonalWorkspaceStateHolder(parentScope, forceReauthentication)
    val todoRepository = TodoRepository(application, api, sessionStore)
    val todos = TodoController(parentScope, todoRepository, mutableState, personal, forceReauthentication)
    val screenshot = ScreenshotStateHolder(parentScope, application, { mutableState.value.user?.username }, forceReauthentication)

    val notifications: NotificationController by lazy {
        NotificationController(
            application, parentScope, api, sessionStore, personalStore, alertNotifier(), mutableState, personal, forceReauthentication,
        ) { syncNotifications() }
    }

    val assistantChat = AssistantChatController(
        scope = assistantScope,
        api = api,
        history = assistantHistoryStore,
        preferences = assistantPreferences,
        currentAppState = { mutableState.value },
        currentCampusState = campusState,
        currentOperationsState = operationsState,
        currentPersonalState = { personal.state.value },
        currentWorkspaceState = workspaceState,
        todos = todos,
        notifications = { notifications },
        forceReauthentication = forceReauthentication,
    )

    val expenseLedger = ExpenseLedgerStateHolder(
        parentScope,
        container.expenseLedgerStore,
        container.expenseLedgerRepository,
        account = { accountStorageScope(mutableState.value.takeIf { it.canRunRequest() }?.user?.username) },
        onSessionExpired = forceReauthentication,
    )
}
