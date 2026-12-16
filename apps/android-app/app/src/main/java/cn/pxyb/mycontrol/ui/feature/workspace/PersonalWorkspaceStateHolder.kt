package cn.pxyb.mycontrol.ui.feature.workspace

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.assistant.PersonalAssistantSnapshot
import cn.pxyb.mycontrol.data.AlertPreferences
import cn.pxyb.mycontrol.data.AppAlertRecord
import cn.pxyb.mycontrol.data.TodoSnapshot
import cn.pxyb.mycontrol.data.mergeHydratedAlerts
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

@Immutable
internal data class PersonalWorkspaceUiState(
    val todoSnapshot: TodoSnapshot = TodoSnapshot(),
    val pendingTodoMutations: Int = 0,
    val alerts: List<AppAlertRecord> = emptyList(),
    val alertPreferences: AlertPreferences = AlertPreferences(),
    val assistantSnapshot: PersonalAssistantSnapshot? = null,
)

internal class PersonalWorkspaceStateHolder(
    parentScope: CoroutineScope,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<PersonalWorkspaceUiState>(parentScope, PersonalWorkspaceUiState(), onSessionExpired) {
    override fun clearPendingState(current: PersonalWorkspaceUiState) = current

    fun updateTodos(snapshot: TodoSnapshot, pendingCount: Int) {
        mutableState.update { it.copy(todoSnapshot = snapshot, pendingTodoMutations = pendingCount) }
    }

    fun updateAlerts(transform: (List<AppAlertRecord>) -> List<AppAlertRecord>) {
        mutableState.update { it.copy(alerts = transform(it.alerts)) }
    }

    fun updatePreferences(preferences: AlertPreferences) {
        mutableState.update { it.copy(alertPreferences = preferences) }
    }

    fun mergeStored(
        alerts: List<AppAlertRecord>,
        preferences: AlertPreferences? = null,
        snapshot: PersonalAssistantSnapshot? = null,
    ) {
        mutableState.update {
            it.copy(
                alerts = mergeHydratedAlerts(alerts, it.alerts),
                alertPreferences = preferences ?: it.alertPreferences,
                assistantSnapshot = snapshot ?: it.assistantSnapshot,
            )
        }
    }
}
