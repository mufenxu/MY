package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.BackupQuality
import cn.pxyb.mycontrol.data.Ct8Data
import cn.pxyb.mycontrol.data.DiagnosticData
import cn.pxyb.mycontrol.data.IncidentInfo
import cn.pxyb.mycontrol.data.OperationsRepository
import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.PlatformTask
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update

@Immutable
internal data class OperationsDataUiState(
    val overview: OverviewData? = null,
    val incidents: List<IncidentInfo> = emptyList(),
    val tasks: List<PlatformTask> = emptyList(),
    val backup: BackupQuality? = null,
    val diagnostics: DiagnosticData? = null,
    val ct8: Ct8Data? = null,
) {
    val activeIncidents get() = incidents.filter { it.status != "resolved" }
}

// 分区请求由 SectionRefreshController 调度，缓存预读和网络刷新共用同一写入路径。
internal class OperationsDataStateHolder(
    parentScope: CoroutineScope,
    private val repository: OperationsRepository,
    onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<OperationsDataUiState>(parentScope, OperationsDataUiState(), onSessionExpired) {
    override fun clearPendingState(current: OperationsDataUiState) = current

    suspend fun reloadOverview(force: Boolean = false) {
        val overview = repository.overview(force)
        mutableState.update { it.copy(overview = overview) }
    }

    suspend fun reloadIncidents() {
        val incidents = repository.incidents()
        mutableState.update { it.copy(incidents = incidents) }
    }

    suspend fun reloadTasks() {
        val tasks = repository.tasks().tasks
        mutableState.update { it.copy(tasks = tasks) }
    }

    suspend fun reloadBackup() {
        val backup = repository.backupQuality()
        mutableState.update { it.copy(backup = backup) }
    }

    suspend fun reloadCt8() {
        val ct8 = repository.ct8()
        mutableState.update { it.copy(ct8 = ct8) }
    }

    suspend fun runDiagnostics() {
        val diagnostics = repository.runDiagnostics()
        mutableState.update { it.copy(diagnostics = diagnostics) }
    }
}
