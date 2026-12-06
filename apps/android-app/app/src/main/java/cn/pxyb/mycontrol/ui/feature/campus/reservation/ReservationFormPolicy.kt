package cn.pxyb.mycontrol.ui.feature.campus.reservation

import cn.pxyb.mycontrol.data.CampusAutoReservationTask
import cn.pxyb.mycontrol.data.CampusReservationTimeWindow
import cn.pxyb.mycontrol.util.DateTimeUtils.parseTimeMinutes
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun weekdayName(date: LocalDate): String {
    return date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.SIMPLIFIED_CHINESE)
}

internal const val CAMPUS_LIBROOM_AUTO_ADVANCE_DAYS = 2L
internal val campusLibroomAutoOpenTime: LocalTime = LocalTime.of(7, 0)
internal val campusLibroomAutoCloseTime: LocalTime = LocalTime.of(23, 0)

internal fun defaultAutoReservationExecuteDate(reservationDate: String, today: LocalDate): String {
    val target = runCatching {
        LocalDate.parse(reservationDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
    }.getOrNull() ?: today
    // 学校的三天预约窗口包含运行当天，例如周日可预约周二。
    val earliest = target.minusDays(CAMPUS_LIBROOM_AUTO_ADVANCE_DAYS)
    return (if (earliest.isAfter(today)) earliest else today).format(DateTimeFormatter.ISO_LOCAL_DATE)
}

internal fun CampusAutoReservationTask.copyForNextRun(today: LocalDate): CampusAutoReservationTask {
    val nextTarget = runCatching {
        LocalDate.parse(reservationDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE).plusDays(7)
    }.getOrNull() ?: today.plusDays(7)
    val nextTargetText = nextTarget.format(DateTimeFormatter.ISO_LOCAL_DATE)
    return copy(
        id = "",
        enabled = true,
        status = "waiting",
        statusText = "等待运行",
        nextRunAt = null,
        reservationDate = nextTargetText,
        executeDate = defaultAutoReservationExecuteDate(nextTargetText, today),
        lastStatus = null,
        lastMessage = null,
        lastCandidateIndex = null,
        lastRunAt = null,
        lastAttempts = emptyList(),
        lastReservation = null,
        lastFirstRequestAt = null,
        lastFirstRequestDelayMs = null,
    )
}

internal fun reservationWindowText(windows: List<CampusReservationTimeWindow>?): String {
    return windows.orEmpty()
        .joinToString("、") { "${it.start} - ${it.end}" }
        .ifBlank { "暂无可预约空闲时段" }
}

internal const val CAMPUS_LIBROOM_MIN_START_TIME = "08:00"

internal const val CAMPUS_LIBROOM_MAX_START_TIME = "20:45"

internal const val CAMPUS_LIBROOM_MIN_END_TIME = "08:15"

internal const val CAMPUS_LIBROOM_MAX_END_TIME = "21:45"

internal const val CAMPUS_LIBROOM_TIME_STEP_MINUTES = 15

internal fun isReservationDurationValid(startTime: String, endTime: String, minMinutes: Int = 60, maxMinutes: Int = 240): Boolean {
    val start = parseTimeMinutes(startTime, allowEndOfDay = true) ?: return false
    val end = parseTimeMinutes(endTime, allowEndOfDay = true) ?: return false
    return start in 480..1305 && end in 480..1305 && (end - start in minMinutes..maxMinutes)
}
