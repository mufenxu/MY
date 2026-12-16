package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.IotData
import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.PlatformUser
import cn.pxyb.mycontrol.data.activeUnreadCount
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.ui.isRefreshing
import cn.pxyb.mycontrol.ui.sectionError
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import cn.pxyb.mycontrol.ui.state.actionResources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

enum class RelayFeedback { Waiting, Unconfirmed }

internal class RelayFeedbackStateHolder(scope: CoroutineScope, onSessionExpired: (String) -> Unit) :
    FeatureStateHolder<Map<String, RelayFeedback>>(scope, emptyMap(), onSessionExpired) {
    override fun clearPendingState(current: Map<String, RelayFeedback>) = emptyMap<String, RelayFeedback>()

    fun set(action: String, feedback: RelayFeedback?) {
        mutableState.update { if (feedback == null) it - action else it + (action to feedback) }
    }
}

@Immutable
data class ToolsUiState(
    val refreshing: Boolean,
    val sectionError: String?,
    val busyActions: Set<String> = emptySet(),
    val user: PlatformUser?,
    val overview: OverviewData?,
    val iot: IotData?,
    val unreadAlerts: Int,
    val cachedAtMillis: Long? = null,
    val relayFeedback: Map<String, RelayFeedback> = emptyMap(),
)

internal fun AppUiState.toToolsUiState(
    relayFeedback: Map<String, RelayFeedback>,
    operations: OperationsDataUiState,
    iot: IotData?,
    personal: PersonalWorkspaceUiState,
) = ToolsUiState(
    refreshing = isRefreshing(DataSection.Iot),
    sectionError = sectionError(DataSection.Iot),
    busyActions = actions.running.filter { "iot" in actionResources(it) }.toSet(),
    user = user,
    overview = operations.overview,
    iot = iot,
    relayFeedback = relayFeedback,
    unreadAlerts = personal.alerts.activeUnreadCount(),
    cachedAtMillis = sectionLoadStates[DataSection.Iot]?.takeIf { it.fromCache }?.cachedAtMillis,
)
