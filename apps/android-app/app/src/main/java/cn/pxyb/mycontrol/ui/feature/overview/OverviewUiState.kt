package cn.pxyb.mycontrol.ui.feature.overview

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.assistant.PersonalAssistantSnapshot
import cn.pxyb.mycontrol.data.CampusOverview
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.data.ExternalApplication
import cn.pxyb.mycontrol.data.HomeQuickAction
import cn.pxyb.mycontrol.data.TodoSnapshot
import cn.pxyb.mycontrol.data.activeUnreadCount
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.SectionLoadState
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState

internal val overviewContentSections = setOf(DataSection.Campus, DataSection.Todos, DataSection.ExternalApplications)

@Immutable
data class OverviewUiState(
    val sectionLoadStates: Map<DataSection, SectionLoadState>,
    val externalApplications: List<ExternalApplication>,
    val homeQuickActionOrder: List<HomeQuickAction>,
    val hiddenHomeQuickActions: Set<HomeQuickAction>,
    val todoSnapshot: TodoSnapshot,
    val timetable: CampusTimetable?,
    val campusOverview: CampusOverview?,
    val unreadAlerts: Int,
    val assistantSnapshot: PersonalAssistantSnapshot?,
) {
    val refreshing get() = sectionLoadStates.values.any { it.refreshing }
    val offlineMode get() = sectionLoadStates.values.any { it.cacheFallback }
    val cachedAtMillis get() = sectionLoadStates.values.filter { it.cacheFallback }.mapNotNull { it.cachedAtMillis }.minOrNull()
}

internal fun AppUiState.toOverviewUiState(
    campus: CampusDataUiState,
    workspace: WorkspaceDataUiState,
    personal: PersonalWorkspaceUiState,
) = OverviewUiState(
    sectionLoadStates = sectionLoadStates.filterKeys { it in overviewContentSections },
    externalApplications = workspace.externalApplications,
    homeQuickActionOrder = homeQuickActionOrder,
    hiddenHomeQuickActions = hiddenHomeQuickActions,
    todoSnapshot = personal.todoSnapshot,
    timetable = campus.timetable,
    campusOverview = campus.overview,
    unreadAlerts = personal.alerts.activeUnreadCount(),
    assistantSnapshot = personal.assistantSnapshot,
)
