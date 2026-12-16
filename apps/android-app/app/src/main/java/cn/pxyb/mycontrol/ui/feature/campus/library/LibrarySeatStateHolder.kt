package cn.pxyb.mycontrol.ui.feature.campus.library

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.isSchoolAccountRequired
import cn.pxyb.mycontrol.data.CampusRepository
import cn.pxyb.mycontrol.data.LibrarySeatFloorSeat
import cn.pxyb.mycontrol.data.LibrarySeatReservationRequest
import cn.pxyb.mycontrol.data.LibrarySeatTimeline
import cn.pxyb.mycontrol.data.LibrarySeatWaitlistRequest
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun Throwable.seatMessage(fallback: String): String =
    if (this is ApiException && isSchoolAccountRequired(status, code)) {
        "请重新登录学校账号后再试。"
    } else {
        message?.takeIf(String::isNotBlank) ?: fallback
    }

class LibrarySeatStateHolder(
    parentScope: CoroutineScope,
    private val campus: CampusRepository,
    onSessionExpired: (String) -> Unit,
    onSchoolAccountRequired: () -> Unit = {},
) : FeatureStateHolder<LibrarySeatUiState>(parentScope, LibrarySeatUiState(), onSessionExpired, onSchoolAccountRequired) {
    private var queryJob: Job? = null
    private var makeLifeJob: Job? = null
    private var timelineJob: Job? = null

    override fun clearPendingState(current: LibrarySeatUiState) = current.copy(
        overviewLoading = false,
        areasLoading = false,
        seatsLoading = false,
        floorSeatsLoading = false,
        submitLoading = false,
        reservationsLoading = false,
        historyReservationsLoading = false,
        currentUseLoading = false,
        breachesLoading = false,
        doorLogsLoading = false,
        makeLifeLoading = false,
        makeLifeReservationId = "",
        usageAction = null,
        timeline = LibrarySeatTimeline(),
        timelineLoading = false,
        timelineError = null,
        timelineSeatId = "",
        timelineDate = "",
        waitlistsLoading = false,
        waitlistSaving = false,
        waitlistDeletingId = null,
    )

    fun showError(message: String) {
        mutableState.update { it.copy(error = message) }
    }

    fun clearLibrarySeatQuery() {
        queryJob?.cancel()
        queryJob = null
        mutableState.update {
            it.copy(
                query = null,
                areasError = null,
                seatsError = null,
                floorSeatsError = null,
                areas = emptyList(),
                seats = emptyList(),
                floorSeats = emptyList(),
                areasLoading = false,
                seatsLoading = false,
                floorSeatsLoading = false,
                selectedAreaId = null,
                selectedSeatId = null,
            )
        }
    }

    fun refreshLibrarySeat() {
        loadLibrarySeatOverview(force = true)
        loadLibrarySeatReservations(force = true)
        loadLibrarySeatCurrentUse(force = true)
        loadLibrarySeatWaitlists(force = true)
    }

    fun loadLibrarySeatOverview(force: Boolean = false) {
        if (mutableState.value.overviewLoading && !force) return
        scope.launch {
            mutableState.update { it.copy(overviewLoading = true, overviewError = null) }
            try {
                val overview = campus.librarySeatOverview()
                mutableState.update { current ->
                    val venueId = current.selectedVenueId.takeIf { selected ->
                        overview.venues.any { it.id == selected }
                    } ?: overview.venues.firstOrNull()?.id
                    val date = current.selectedDate.takeIf { selected ->
                        overview.dates.contains(selected)
                    } ?: overview.dates.firstOrNull()
                    current.copy(
                        overview = overview,
                        overviewLoading = false,
                        selectedVenueId = venueId,
                        selectedDate = date,
                    )
                }
            } catch (error: Throwable) {
                handleRequestFailure(error)
                mutableState.update {
                    it.copy(
                        overviewLoading = false,
                        overviewError = error.seatMessage("座位场馆加载失败，请重试。"),
                    )
                }
            }
        }
    }

    fun queryLibrarySeatAreas(
        venueId: String,
        date: String,
        startMinute: Int,
        endMinute: Int,
        floorId: String? = null,
        pageSize: Int = 50,
        currentPage: Int = 1,
        power: Boolean = false,
        window: Boolean = false,
    ) {
        if (
            venueId.isBlank() ||
            date.isBlank() ||
            startMinute < 0 ||
            endMinute <= startMinute
        ) return
        clearLibrarySeatQuery()
        val query = LibrarySeatQuery(venueId, date, startMinute, endMinute, floorId, power, window)
        queryJob = scope.launch {
            mutableState.update {
                it.copy(
                    query = query,
                    areasLoading = true,
                    areas = emptyList(),
                    error = null,
                    message = null,
                    selectedVenueId = venueId,
                    selectedDate = date,
                    selectedFloorId = floorId,
                    selectedAreaId = null,
                    selectedSeatId = null,
                    seats = emptyList(),
                )
            }
            try {
                val areas = campus.librarySeatAreas(
                    venueId = venueId,
                    date = date,
                    startMinute = startMinute,
                    endMinute = endMinute,
                    floorId = floorId,
                    pageSize = pageSize,
                    currentPage = currentPage,
                    power = power,
                    window = window,
                )
                if (!isActive || mutableState.value.query != query) return@launch
                mutableState.update {
                    it.copy(
                        areas = areas,
                        areasLoading = false,
                    )
                }
            } catch (error: Throwable) {
                handleRequestFailure(error)
                mutableState.update {
                    it.copy(
                        areasLoading = false,
                        areasError = error.seatMessage("阅览区查询失败，请重试。"),
                    )
                }
            }
        }
    }

    fun loadLibrarySeatSeats(
        roomId: String,
        date: String,
        startMinute: Int,
        endMinute: Int,
        amPm: Int = 0,
    ) {
        if (roomId.isBlank() || date.isBlank() || endMinute <= startMinute) return
        val query = mutableState.value.query ?: return
        if (query.date != date || query.startMinute != startMinute || query.endMinute != endMinute) {
            showError("查询条件已变更，请重新查询阅览区。")
            return
        }
        queryJob?.cancel()
        queryJob = scope.launch {
            mutableState.update {
                it.copy(
                    seatsLoading = true,
                    seats = emptyList(),
                    seatsError = null,
                    message = null,
                    selectedAreaId = roomId,
                    selectedDate = date,
                    selectedSeatId = null,
                )
            }
            try {
                val seats = campus.librarySeatSeats(roomId, date, startMinute, endMinute, amPm)
                if (!isActive || mutableState.value.query != query) return@launch
                mutableState.update {
                    it.copy(
                        seats = seats,
                        seatsLoading = false,
                    )
                }
            } catch (error: Throwable) {
                handleRequestFailure(error)
                mutableState.update {
                    it.copy(
                        seatsLoading = false,
                        seatsError = error.seatMessage("座位列表加载失败，请重试。"),
                    )
                }
            }
        }
    }

    fun queryLibrarySeatFloorSeats(
        venueId: String,
        floorId: String,
        date: String,
        startMinute: Int,
        endMinute: Int,
        minLabel: Int = 1,
        maxLabel: Int = 45,
    ) {
        if (
            venueId.isBlank() ||
            floorId.isBlank() ||
            date.isBlank() ||
            startMinute < 0 ||
            endMinute <= startMinute
        ) return
        clearLibrarySeatQuery()
        val query = LibrarySeatQuery(venueId, date, startMinute, endMinute, floorId, floorMap = true)
        queryJob = scope.launch {
            mutableState.update {
                it.copy(
                    query = query,
                    floorSeatsLoading = true,
                    floorSeats = emptyList(),
                    selectedVenueId = venueId,
                    selectedFloorId = floorId,
                    selectedDate = date,
                    error = null,
                    message = null,
                )
            }
            try {
                val areas = campus.librarySeatAreas(
                    venueId = venueId,
                    date = date,
                    startMinute = startMinute,
                    endMinute = endMinute,
                    floorId = floorId,
                    pageSize = 50,
                    currentPage = 1,
                    power = false,
                    window = false,
                )
                val floorSeats = coroutineScope {
                    areas.map { area ->
                        async {
                            campus.librarySeatSeats(area.id, date, startMinute, endMinute, 0)
                                .map { seat -> LibrarySeatFloorSeat(area.id, area.name, seat) }
                        }
                    }.flatMap { it.await() }
                }.filter { floorSeat ->
                    (floorSeat.seat.label.toIntOrNull() ?: -1) in minLabel..maxLabel
                }.sortedWith(
                    compareBy<LibrarySeatFloorSeat> { it.seat.label.toIntOrNull() ?: Int.MAX_VALUE }
                        .thenBy { it.seat.label }
                        .thenBy { it.areaName },
                )
                if (!isActive || mutableState.value.query != query) return@launch
                mutableState.update {
                    it.copy(
                        floorSeats = floorSeats,
                        floorSeatsLoading = false,
                    )
                }
            } catch (error: Throwable) {
                handleRequestFailure(error)
                mutableState.update {
                    it.copy(
                        floorSeatsLoading = false,
                        floorSeatsError = error.seatMessage("二层座位查询失败，请重试。"),
                    )
                }
            }
        }
    }

    fun submitLibrarySeatReservation(request: LibrarySeatReservationRequest, onSuccess: () -> Unit = {}) {
        val current = mutableState.value
        val query = current.query
        val seat = current.seats.firstOrNull { it.id == request.seatId }
            ?: current.floorSeats.firstOrNull { it.seat.id == request.seatId }?.seat
        if (query == null || query.date != request.date || query.startMinute != request.startMinute ||
            query.endMinute != request.endMinute || seat?.isFree != true || current.seatsLoading || current.floorSeatsLoading
        ) {
            showError("座位查询结果已失效，请按当前日期与时段重新查询后提交。")
            return
        }
        launchAction(
            isBusy = { submitLoading },
            start = { copy(submitLoading = true, error = null, message = null) },
            action = { campus.submitLibrarySeatReservation(request) },
            success = {
                copy(
                    submitLoading = false,
                    message = "座位预约已提交成功，请以学校预约系统记录为准。",
                )
            },
            failure = { error -> copy(submitLoading = false, error = error.seatMessage("座位预约提交失败，请重试。")) },
            afterSuccess = {
                loadLibrarySeatReservations()
                onSuccess()
            },
        )
    }

    fun loadLibrarySeatReservations(force: Boolean = false) = launchAction(
        isBusy = { reservationsLoading && !force },
        start = { copy(reservationsLoading = true, reservationsError = null) },
        action = { campus.librarySeatReservations() },
        success = { records -> copy(reservations = records, reservationsLoading = false) },
        failure = { error ->
            copy(
                reservationsLoading = false,
                reservationsError = error.seatMessage("座位预约记录加载失败，请重试。"),
            )
        },
    )

    fun loadLibrarySeatReservationHistory(force: Boolean = false, loadMore: Boolean = false) {
        val current = mutableState.value
        if (current.historyReservationsLoading || (loadMore && !current.historyReservationsHasMore)) return
        val nextPage = if (loadMore && !force) current.historyReservationsPage + 1 else 0
        launchAction(
            isBusy = { historyReservationsLoading },
            start = { copy(historyReservationsLoading = true, historyError = null, historyRetryMore = nextPage > 0) },
            action = { campus.librarySeatReservationHistory(page = nextPage, size = 20) },
            success = { history ->
                val records = if (nextPage == 0) history.records else
                    (historyReservations.records + history.records).distinctBy { it.id }
                copy(
                    historyReservations = history.copy(records = records),
                    historyReservationsLoading = false,
                    historyReservationsPage = nextPage,
                    historyReservationsHasMore = history.records.isNotEmpty() && records.size < history.total,
                )
            },
            failure = { error -> copy(historyReservationsLoading = false, historyError = error.seatMessage("历史预约记录加载失败，请重试。")) },
        )
    }

    fun loadLibrarySeatCurrentUse(force: Boolean = false) = launchAction(
        isBusy = { currentUseLoading && !force },
        start = { copy(currentUseLoading = true, currentUseError = null) },
        action = { campus.librarySeatCurrentUse() },
        success = { record -> copy(currentUse = record, currentUseLoading = false) },
        failure = { error ->
            copy(
                currentUseLoading = false,
                currentUseError = error.seatMessage("当前使用中的座位加载失败，请重试。"),
            )
        },
    )

    fun checkInLibrarySeat() = launchUsageAction(
        action = LibrarySeatUsageAction.CheckIn,
        fallbackMessage = "签到失败，请重试。",
        request = { campus.librarySeatCheckIn() },
    )

    fun leaveLibrarySeat() = launchUsageAction(
        action = LibrarySeatUsageAction.Leave,
        fallbackMessage = "暂离失败，请重试。",
        request = { campus.librarySeatLeave() },
    )

    fun stopLibrarySeat() = launchUsageAction(
        action = LibrarySeatUsageAction.Stop,
        fallbackMessage = "结束使用失败，请重试。",
        request = { campus.librarySeatStop() },
    )

    private fun launchUsageAction(
        action: LibrarySeatUsageAction,
        fallbackMessage: String,
        request: suspend () -> String,
    ) = launchAction(
        isBusy = { usageAction != null },
        start = { copy(usageAction = action, error = null, message = null) },
        action = request,
        success = { text -> copy(usageAction = null, message = text.ifBlank { "操作成功。" }) },
        failure = { error -> copy(usageAction = null, error = error.seatMessage(fallbackMessage)) },
        afterSuccess = { refreshLibrarySeatUsage() },
    )

    fun cancelLibrarySeatReservation(reservationId: String) = launchAction(
        isBusy = { reservationId.isBlank() || usageAction != null },
        start = { copy(usageAction = LibrarySeatUsageAction.Cancel, error = null, message = null) },
        action = { campus.cancelLibrarySeatReservation(reservationId) },
        success = { result ->
            copy(
                usageAction = null,
                message = "取消成功，今日还可取消 ${result.remainingCancelCount} 次。",
            )
        },
        failure = { error -> copy(usageAction = null, error = error.seatMessage("取消预约失败，请重试。")) },
        afterSuccess = { refreshLibrarySeatUsage() },
    )

    private fun refreshLibrarySeatUsage() {
        loadLibrarySeatCurrentUse(force = true)
        loadLibrarySeatReservations(force = true)
    }

    fun loadLibrarySeatBreaches(force: Boolean = false, loadMore: Boolean = false) {
        val current = mutableState.value
        if (current.breachesLoading || (loadMore && !current.breachesHasMore)) return
        val nextPage = if (loadMore && !force) current.breachesPage + 1 else 0
        launchAction(
            isBusy = { breachesLoading },
            start = { copy(breachesLoading = true, breachesError = null, breachesRetryMore = nextPage > 0) },
            action = { campus.librarySeatBreaches(page = nextPage, size = 20) },
            success = { page ->
                val records = if (nextPage == 0) page.records else
                    (breaches.records + page.records).distinctBy { it.id.ifBlank { "${it.date}:${it.seatLabel}:${it.startTime}:${it.status}" } }
                copy(
                    breaches = page.copy(records = records), breachesLoading = false, breachesPage = nextPage,
                    breachesHasMore = page.records.isNotEmpty() && records.size < page.total,
                )
            },
            failure = { error -> copy(breachesLoading = false, breachesError = error.seatMessage("违约记录加载失败，请重试。")) },
        )
    }

    fun loadLibrarySeatDoorLogs(date: String = LocalDate.now().toString(), force: Boolean = false) = launchAction(
        isBusy = { doorLogsLoading && !force },
        start = { copy(doorLogsLoading = true, doorLogsError = null) },
        action = { campus.librarySeatDoorLogs(date) },
        success = { logs -> copy(doorLogs = logs, doorLogsLoading = false) },
        failure = { error ->
            copy(
                doorLogsLoading = false,
                doorLogsError = error.seatMessage("门禁记录加载失败，请重试。"),
            )
        },
    )

    fun loadLibrarySeatMakeLife(reservationId: String, force: Boolean = false) {
        if (!force && makeLifeJob?.isActive == true && mutableState.value.makeLifeReservationId == reservationId) return
        makeLifeJob?.cancel()
        mutableState.update {
            it.copy(
                makeLifeLoading = true,
                makeLifeReservationId = reservationId,
                makeLife = if (it.makeLifeReservationId == reservationId) it.makeLife else emptyList(),
                makeLifeError = null,
            )
        }
        makeLifeJob = scope.launch {
            try {
                val rows = campus.librarySeatMakeLife(reservationId)
                if (!isActive || mutableState.value.makeLifeReservationId != reservationId) return@launch
                mutableState.update { it.copy(makeLife = rows, makeLifeLoading = false) }
            } catch (error: Throwable) {
                if (!isActive || mutableState.value.makeLifeReservationId != reservationId) return@launch
                handleRequestFailure(error)
                mutableState.update { it.copy(makeLifeLoading = false, makeLifeError = error.seatMessage("变更记录加载失败，请重试。")) }
            }
        }
    }

    fun loadLibrarySeatTimeline(seatId: String, date: String, force: Boolean = false) {
        val current = mutableState.value
        if (!force && timelineJob?.isActive == true && current.timelineSeatId == seatId && current.timelineDate == date) return
        timelineJob?.cancel()
        mutableState.update {
            it.copy(timelineLoading = true, timelineSeatId = seatId, timelineDate = date, timeline = LibrarySeatTimeline(), timelineError = null)
        }
        timelineJob = scope.launch {
            try {
                val timeline = campus.librarySeatTimeline(seatId, date)
                if (!isActive || mutableState.value.let { it.timelineSeatId != seatId || it.timelineDate != date }) return@launch
                mutableState.update { it.copy(timeline = timeline, timelineLoading = false) }
            } catch (error: Throwable) {
                if (!isActive || mutableState.value.let { it.timelineSeatId != seatId || it.timelineDate != date }) return@launch
                handleRequestFailure(error)
                mutableState.update { it.copy(timelineLoading = false, timelineError = error.seatMessage("座位时段加载失败，请重试。")) }
            }
        }
    }

    fun loadLibrarySeatWaitlists(force: Boolean = false) = launchAction(
        isBusy = { waitlistsLoading && !force },
        start = { copy(waitlistsLoading = true, waitlistsError = null) },
        action = { campus.librarySeatWaitlists() },
        success = { tasks -> copy(waitlists = tasks, waitlistsLoading = false) },
        failure = { error ->
            copy(
                waitlistsLoading = false,
                waitlistsError = error.seatMessage("候补任务加载失败，请重试。"),
            )
        },
    )

    fun createLibrarySeatWaitlist(request: LibrarySeatWaitlistRequest, onSuccess: () -> Unit = {}) = launchAction(
        isBusy = { waitlistSaving },
        start = { copy(waitlistSaving = true, error = null, message = null) },
        action = { campus.createLibrarySeatWaitlist(request) },
        success = {
            copy(
                waitlistSaving = false,
                message = "候补监听已开启，检测到释放座位将自动预约。",
            )
        },
        failure = { error -> copy(waitlistSaving = false, error = error.seatMessage("候补任务创建失败，请重试。")) },
        afterSuccess = {
            loadLibrarySeatWaitlists(force = true)
            onSuccess()
        },
    )

    fun setLibrarySeatWaitlistEnabled(taskId: String, enabled: Boolean, onSuccess: () -> Unit = {}) = launchAction(
        isBusy = { waitlistSaving },
        start = { copy(waitlistSaving = true, error = null, message = null) },
        action = { campus.setLibrarySeatWaitlistEnabled(taskId, enabled) },
        success = {
            copy(
                waitlistSaving = false,
                message = if (enabled) "候补监听已重新开启。" else "已停止候补监听。",
            )
        },
        failure = { error -> copy(waitlistSaving = false, error = error.seatMessage("候补任务状态更新失败，请重试。")) },
        afterSuccess = {
            loadLibrarySeatWaitlists(force = true)
            onSuccess()
        },
    )

    fun deleteLibrarySeatWaitlist(taskId: String, onSuccess: () -> Unit = {}) = launchAction(
        isBusy = { taskId.isBlank() || waitlistSaving },
        start = {
            copy(
                waitlistSaving = true,
                waitlistDeletingId = taskId,
                error = null,
                message = null,
            )
        },
        action = { campus.deleteLibrarySeatWaitlist(taskId) },
        success = {
            copy(
                waitlistSaving = false,
                waitlistDeletingId = null,
                message = "候补任务已删除。",
            )
        },
        failure = { error ->
            copy(
                waitlistSaving = false,
                waitlistDeletingId = null,
                error = error.seatMessage("候补任务删除失败，请重试。"),
            )
        },
        afterSuccess = {
            loadLibrarySeatWaitlists(force = true)
            onSuccess()
        },
    )

    fun clearLibrarySeatFeedback() {
        mutableState.update { it.copy(error = null, message = null) }
    }

}
