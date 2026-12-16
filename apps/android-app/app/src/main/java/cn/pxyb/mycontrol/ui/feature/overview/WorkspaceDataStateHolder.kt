package cn.pxyb.mycontrol.ui.feature.overview

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.DailyNews
import cn.pxyb.mycontrol.data.ExternalApplication
import cn.pxyb.mycontrol.data.WorkspaceRepository
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

@Immutable
internal data class WorkspaceDataUiState(
    val externalApplications: List<ExternalApplication> = emptyList(),
    val dailyNews: DailyNews? = null,
)

internal class WorkspaceDataStateHolder(
    parentScope: CoroutineScope,
    private val repository: WorkspaceRepository,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<WorkspaceDataUiState>(parentScope, WorkspaceDataUiState(), onSessionExpired) {
    override fun clearPendingState(current: WorkspaceDataUiState) = current

    suspend fun reloadApplications() {
        val applications = repository.externalApplications()
        mutableState.update { it.copy(externalApplications = applications) }
    }

    suspend fun reloadDailyNews() {
        val news = repository.dailyNews()
        mutableState.update { it.copy(dailyNews = news) }
    }
}
