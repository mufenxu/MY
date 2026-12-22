package cn.pxyb.mycontrol.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import cn.pxyb.mycontrol.AlertNotifier
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.DailyBriefScheduler
import cn.pxyb.mycontrol.DeepLinks
import cn.pxyb.mycontrol.DeviceControlTileService
import cn.pxyb.mycontrol.assistant.buildGuardianAlerts
import cn.pxyb.mycontrol.assistant.buildPersonalAssistantSnapshot
import cn.pxyb.mycontrol.assistant.sharedTodoTitle
import cn.pxyb.mycontrol.data.AlertPreferences
import cn.pxyb.mycontrol.data.AndroidCalendarSync
import cn.pxyb.mycontrol.data.AndroidReleaseRecord
import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.AppAlertRecord
import cn.pxyb.mycontrol.data.AppNotificationAction
import cn.pxyb.mycontrol.data.AssistantPreferences
import cn.pxyb.mycontrol.data.AutomationCondition
import cn.pxyb.mycontrol.data.BackupQuality
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.data.ExternalApplicationLaunch
import cn.pxyb.mycontrol.data.GoogleAccountStore
import cn.pxyb.mycontrol.data.HomePreferences
import cn.pxyb.mycontrol.data.HomeQuickAction
import cn.pxyb.mycontrol.data.IncidentInfo
import cn.pxyb.mycontrol.data.IotSceneAction
import cn.pxyb.mycontrol.data.MediaDownloadPreferences
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.PlatformWebSession
import cn.pxyb.mycontrol.data.QuickScenePreference
import cn.pxyb.mycontrol.data.ResourceExpiry
import cn.pxyb.mycontrol.data.ResponseSnapshotStore
import cn.pxyb.mycontrol.data.SecurityData
import cn.pxyb.mycontrol.data.SessionStore
import cn.pxyb.mycontrol.data.TodoRepository
import cn.pxyb.mycontrol.data.TodoSnapshot
import cn.pxyb.mycontrol.data.accountStorageScope
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.data.activeUnreadCount
import cn.pxyb.mycontrol.data.isSnoozedAt
import cn.pxyb.mycontrol.ui.feature.account.AccountSecurityStateHolder
import cn.pxyb.mycontrol.ui.feature.account.toAccountManagementUiState
import cn.pxyb.mycontrol.ui.feature.assistant.AssistantChatController
import cn.pxyb.mycontrol.ui.feature.assistant.AssistantChatUiState
import cn.pxyb.mycontrol.ui.feature.auth.QrLoginController
import cn.pxyb.mycontrol.ui.feature.auth.toEntryUiState
import cn.pxyb.mycontrol.ui.feature.auth.toQrLoginUiState
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.campus.account.SchoolAccountStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.chaoxing.ChaoxingStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.library.LibrarySeatStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.reservation.ReservationStateHolder
import cn.pxyb.mycontrol.ui.feature.campus.reservation.campusReservationRedirect
import cn.pxyb.mycontrol.ui.feature.campus.toFreeClassroomUiState
import cn.pxyb.mycontrol.ui.feature.campus.water.WaterValveStateHolder
import cn.pxyb.mycontrol.ui.feature.expenses.ExpenseLedgerStateHolder
import cn.pxyb.mycontrol.ui.feature.google.GoogleAccountsStateHolder
import cn.pxyb.mycontrol.ui.feature.google.toGoogleAccountDeskUiState
import cn.pxyb.mycontrol.ui.feature.media.MediaDownloadStateHolder
import cn.pxyb.mycontrol.ui.feature.news.toDailyNewsUiState
import cn.pxyb.mycontrol.ui.feature.notifications.NotificationController
import cn.pxyb.mycontrol.ui.feature.notifications.toNotificationCenterUiState
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataStateHolder
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.ui.feature.operations.toOperationsUiState
import cn.pxyb.mycontrol.ui.feature.overview.WorkspaceDataStateHolder
import cn.pxyb.mycontrol.ui.feature.overview.toOverviewUiState
import cn.pxyb.mycontrol.ui.feature.overview.overviewContentSections
import cn.pxyb.mycontrol.ui.feature.projects.GitHubProjectsStateHolder
import cn.pxyb.mycontrol.ui.feature.profile.CacheStorageInfo
import cn.pxyb.mycontrol.ui.feature.profile.NetworkDiagnostics
import cn.pxyb.mycontrol.ui.feature.profile.toProfileUiState
import cn.pxyb.mycontrol.ui.feature.projects.toProjectsUiState
import cn.pxyb.mycontrol.ui.feature.registry.RegistryImagesStateHolder
import cn.pxyb.mycontrol.ui.feature.releases.AndroidReleaseStateHolder
import cn.pxyb.mycontrol.ui.feature.scenes.ScenesController
import cn.pxyb.mycontrol.ui.feature.scenes.toScenesUiState
import cn.pxyb.mycontrol.ui.feature.tools.IotDataStateHolder
import cn.pxyb.mycontrol.ui.feature.tools.HeatPumpStateHolder
import cn.pxyb.mycontrol.ui.feature.search.GlobalSearchItem
import cn.pxyb.mycontrol.ui.feature.search.SearchDestination
import cn.pxyb.mycontrol.ui.feature.search.toGlobalSearchUiState
import cn.pxyb.mycontrol.ui.feature.todos.TodoController
import cn.pxyb.mycontrol.ui.feature.tools.RelayFeedback
import cn.pxyb.mycontrol.ui.feature.tools.RelayFeedbackStateHolder
import cn.pxyb.mycontrol.ui.feature.tools.toToolsUiState
import cn.pxyb.mycontrol.ui.feature.updates.AppUpdateStateHolder
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceStateHolder
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.feature.workspace.toTodayUiState
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.navigation.SAVED_SELECTED_TAB
import cn.pxyb.mycontrol.ui.navigation.SAVED_WORKSPACE_DESTINATION
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.navigation.restoredMainTab
import cn.pxyb.mycontrol.ui.navigation.restoredWorkspaceDestination
import cn.pxyb.mycontrol.ui.state.SectionRefreshController
import cn.pxyb.mycontrol.ui.state.ActionStateHolder
import cn.pxyb.mycontrol.ui.state.handleFeatureRequestFailure
import cn.pxyb.mycontrol.update.AppUpdateManager
import cn.pxyb.mycontrol.widget.CourseWidgetProvider
import cn.pxyb.mycontrol.widget.MyControlWidgetProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull


internal fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes.toDouble() / 1024.0)
    else -> String.format(java.util.Locale.US, "%.2f MB", bytes.toDouble() / (1024.0 * 1024.0))
}

internal fun directorySize(directory: File?): Long = runCatching {
    directory?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
}.getOrDefault(0L)

internal data class AssistantInputs(
    val username: String?,
    val locked: Boolean,
    val timetable: CampusTimetable?,
    val todos: TodoSnapshot,
    val incidents: List<IncidentInfo>,
    val alerts: List<AppAlertRecord>,
    val resources: List<ResourceExpiry>,
    val backup: BackupQuality?,
    val security: SecurityData?,
    val preferences: AlertPreferences,
)

internal fun operationalAlertsReady(incidentsLoaded: Boolean, tasksLoaded: Boolean): Boolean =
    incidentsLoaded && tasksLoaded

/** 会话可用且未处于退出流程时，才允许发起需要登录态的请求。 */
internal fun AppUiState.canRunRequest(): Boolean = user != null && !locked && busyAction != "logout"
