package cn.pxyb.mycontrol.ui.feature.agenda

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.CampusRepository
import cn.pxyb.mycontrol.data.CampusMyReservation
import cn.pxyb.mycontrol.data.LibrarySeatReservationRecord
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AgendaSource { Rooms, Seats }

@Immutable
data class AgendaUiState(
    val loading: Boolean = false,
    val rooms: List<CampusMyReservation> = emptyList(),
    val seats: List<LibrarySeatReservationRecord> = emptyList(),
    val loaded: Boolean = false,
    val sourceErrors: Map<AgendaSource, String> = emptyMap(),
)

class AgendaStateHolder(parentScope: CoroutineScope, private val campus: CampusRepository, onExpired: (String) -> Unit,
    onSchoolAccountRequired: () -> Unit = {}) :
    FeatureStateHolder<AgendaUiState>(parentScope, AgendaUiState(), onExpired, onSchoolAccountRequired) {
    fun refresh(source: AgendaSource? = null) {
        if (mutableState.value.loading) return
        scope.launch {
            mutableState.update { it.copy(loading = true) }
            val errors = mutableState.value.sourceErrors.toMutableMap()
            var rooms = mutableState.value.rooms
            var seats = mutableState.value.seats
            if (source == null || source == AgendaSource.Rooms) {
                try {
                    errors.remove(AgendaSource.Rooms)
                    rooms = campus.campusMyReservations()
                } catch (error: Throwable) {
                    handleRequestFailure(error)
                    errors[AgendaSource.Rooms] = "研讨间记录未更新：${error.message ?: "请稍后重试"}"
                }
            }
            if (source == null || source == AgendaSource.Seats) {
                try {
                    errors.remove(AgendaSource.Seats)
                    seats = campus.librarySeatReservations()
                } catch (error: Throwable) {
                    handleRequestFailure(error)
                    errors[AgendaSource.Seats] = "座位记录未更新：${error.message ?: "请稍后重试"}"
                }
            }
            mutableState.update { it.copy(loading = false, rooms = rooms, seats = seats, loaded = true, sourceErrors = errors) }
        }
    }
    override fun clearPendingState(current: AgendaUiState) = current.copy(loading = false)
}
