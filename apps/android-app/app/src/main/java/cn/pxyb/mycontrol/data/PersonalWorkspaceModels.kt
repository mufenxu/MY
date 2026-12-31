package cn.pxyb.mycontrol.data

import androidx.compose.runtime.Immutable

import android.content.Context
import cn.pxyb.mycontrol.assistant.AssistantAction
import cn.pxyb.mycontrol.core.security.EncryptedPreferenceCodec
import cn.pxyb.mycontrol.assistant.AssistantDestination
import cn.pxyb.mycontrol.assistant.AssistantPriority
import cn.pxyb.mycontrol.assistant.PersonalAssistantSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

@Immutable
data class TodoCourseRef(
    val id: String,
    val name: String,
)

@Immutable
data class TodoTask(
    val id: String,
    val title: String,
    val completed: Boolean = false,
    val dueAt: Long? = null,
    val priority: String = "normal",
    val recurrence: String = "none",
    val courseRef: TodoCourseRef? = null,
    val reminderAt: Long? = null,
    val reminderStatus: String = "pending",
    val remindedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Immutable
data class TodoSnapshot(
    val tasks: List<TodoTask> = emptyList(),
    val revision: Int = 0,
)

@Immutable
data class TodoMutation(
    val type: String,
    val task: TodoTask? = null,
    val id: String? = null,
)

@Immutable
data class CampusCourse(
    val id: String,
    val courseCode: String,
    val courseName: String,
    val teacher: String,
    val weekText: String,
    val weeks: List<Int>,
    val day: Int,
    val dayName: String,
    val sectionText: String,
    val startSection: Int,
    val endSection: Int,
    val timeRange: String,
    val location: String,
    val sectionNo: String = "",
)

@Immutable
data class CampusCalendarEvent(
    val startDate: String,
    val endDate: String,
    val label: String,
)

@Immutable
data class CampusAcademicCalendar(
    val academicYear: String = "",
    val season: String = "",
    val termLabel: String = "",
    val termStartDate: String = "",
    val termEndDate: String = "",
    val teachingWeeks: Int? = null,
    val weekFirst: Int = 1,
    val currentWeek: Int? = null,
    val isHoliday: Boolean = false,
    val statusText: String = "",
    val events: List<CampusCalendarEvent> = emptyList(),
)

@Immutable
data class CampusTimetable(
    val currentCalendarText: String = "",
    val termText: String = "",
    val schoolCalendar: CampusAcademicCalendar? = null,
    val generatedAt: String? = null,
    val live: Boolean = false,
    val staleReason: String? = null,
    val courses: List<CampusCourse> = emptyList(),
)

@Immutable
data class DailyNews(
    val news: List<String> = emptyList(),
    val tip: String = "",
    val date: String = "",
    val isMaintenance: Boolean = false,
)

@Immutable
data class CampusGpa(
    val overall: String? = null,
    val core: String? = null,
    val required: String? = null,
    val degree: String? = null,
)

@Immutable
data class CampusSectionTime(
    val section: Int,
    val start: String,
    val end: String,
)

@Immutable
data class CampusFreeClassroomOption(
    val value: String,
    val name: String,
)

@Immutable
data class CampusFreeClassroomRoom(
    val room: String,
    val floor: String? = null,
    val seats: Int? = null,
)

@Immutable
data class CampusFreeClassroomBuilding(
    val number: String,
    val name: String,
    val roomCount: Int,
    val seats: Int,
    val rooms: List<CampusFreeClassroomRoom>,
)

@Immutable
data class CampusFreeClassrooms(
    val rooms: Int? = null,
    val seats: Int? = null,
    val dayLabel: String? = null,
    val date: String? = null,
    val weekday: String? = null,
    val sections: List<Int> = emptyList(),
    val sectionTimes: List<CampusSectionTime> = emptyList(),
    val building: CampusFreeClassroomOption? = null,
    val buildingOptions: List<CampusFreeClassroomOption> = emptyList(),
    val buildings: List<CampusFreeClassroomBuilding> = emptyList(),
    val buildingCount: Int? = null,
)

@Immutable
data class CampusOverview(
    val gpa: CampusGpa? = null,
    val freeClassrooms: CampusFreeClassrooms? = null,
    val cardBalance: String? = null,
    val waterCode: String? = null,
    val dormitory: String? = null,
    val energyBalance: String? = null,
    val energyRoom: String? = null,
)

@Immutable
data class CampusWaterValveDevice(
    val bound: Boolean = false,
    val seqNo: String? = null,
    val deviceName: String? = null,
    val running: Boolean = false,
    val defaultValue: String? = null,
    val balance: String? = null,
    val updatedAt: String? = null,
    val error: String? = null,
)

@Immutable
data class CampusWaterValve(
    val bound: Boolean = false,
    val seqNo: String? = null,
    val deviceName: String? = null,
    val running: Boolean = false,
    val defaultValue: String? = null,
    val balance: String? = null,
    val updatedAt: String? = null,
    val error: String? = null,
    val devices: List<CampusWaterValveDevice> = emptyList(),
)

@Immutable
data class CampusWaterBillRecord(
    val title: String,
    val amount: String,
    val time: String,
    val detail: String,
)

@Immutable
data class CampusWaterBill(
    val month: String,
    val totalAmount: String,
    val records: List<CampusWaterBillRecord> = emptyList(),
    val error: String? = null,
)

@Immutable
data class CampusDashboard(
    val timetable: CampusTimetable,
    val overview: CampusOverview,
)

@Immutable
data class CampusIdentityCode(
    val qrImage: String,
    val expiresAt: String,
)

@Immutable
data class CampusReservationTimeWindow(
    val start: String = "08:00",
    val end: String = "21:45",
)

@Immutable
data class CampusReservationBookingPolicy(
    val minPeople: Int = 1,
    val maxPeople: Int = 1,
    val minMinutes: Int = 60,
    val maxMinutes: Int = 240,
    val advanceDays: Int = 3,
    val requiresOfficial: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("minPeople", minPeople)
        .put("maxPeople", maxPeople)
        .put("minMinutes", minMinutes)
        .put("maxMinutes", maxMinutes)
        .put("advanceDays", advanceDays)
        .put("requiresOfficial", requiresOfficial)
}

@Immutable
data class CampusReservationSpace(
    val id: Int,
    val name: String,
    val bookingPolicy: CampusReservationBookingPolicy? = null,
)

@Immutable
data class CampusReservationDirectory(
    val spaces: List<CampusReservationSpace>,
    val savedAtMillis: Long,
)

@Immutable
data class CampusReservationAvailability(
    val freeWindows: List<CampusReservationTimeWindow> = emptyList(),
    val busyWindows: List<CampusReservationTimeWindow> = emptyList(),
    val detail: String = "",
)

@Immutable
data class CampusReservationRequest(
    val areaId: Int,
    val date: String,
    val startTime: String,
    val endTime: String,
    val title: String,
    val content: String,
    val mobile: String,
    val open: Boolean = false,
    val participants: String = "",
)

@Immutable
data class LibrarySeatFloor(
    val id: String,
    val name: String,
)

@Immutable
data class LibrarySeatVenue(
    val id: String,
    val name: String,
    val floors: List<LibrarySeatFloor> = emptyList(),
)

@Immutable
data class LibrarySeatOverview(
    val venues: List<LibrarySeatVenue> = emptyList(),
    val dates: List<String> = emptyList(),
)

@Immutable
data class LibrarySeatArea(
    val id: String,
    val venueId: String = "",
    val floorId: String = "",
    val name: String,
    val nameE: String = "",
    val buildingName: String = "",
    val floorName: String = "",
    val seatTotal: Int = 0,
    val seatFree: Int = 0,
    val seatLock: Int = 0,
    val seatScene: Int = 0,
    val maxMinute: Int = 0,
    val type: String = "",
    val markMode: Int = 0,
)

@Immutable
data class LibrarySeatStatus(
    val id: String,
    val label: String = "",
    val name: String = "",
    val status: String = "",
    val statusText: String = "未知",
    val isFree: Boolean = false,
)

@Immutable
data class LibrarySeatFloorSeat(
    val areaId: String,
    val areaName: String,
    val seat: LibrarySeatStatus,
)

@Immutable
data class LibrarySeatTimelineSlice(
    val left: Float,
    val width: Float,
)

@Immutable
data class LibrarySeatTimelineMark(
    val left: Float,
    val label: String = "",
)

@Immutable
data class LibrarySeatTimeline(
    val free: List<LibrarySeatTimelineSlice> = emptyList(),
    val marks: List<LibrarySeatTimelineMark> = emptyList(),
) {
    val isEmpty: Boolean get() = free.isEmpty() && marks.isEmpty()
}

@Immutable
data class LibrarySeatReservationRequest(
    val seatId: String,
    val date: String,
    val startMinute: Int,
    val endMinute: Int,
    val capToken: String = "",
)

@Immutable
data class LibrarySeatWaitlistRequest(
    val venueId: String,
    val floorId: String,
    val venueName: String,
    val floorName: String,
    val date: String,
    val startMinute: Int,
    val endMinute: Int,
    val minLabel: Int,
    val maxLabel: Int,
    val seatLabels: List<Int> = emptyList(),
)

@Immutable
data class LibrarySeatWaitlistTask(
    val id: String = "",
    val enabled: Boolean = false,
    val venueId: String = "",
    val venueName: String = "",
    val floorId: String = "",
    val floorName: String = "",
    val date: String = "",
    val startMinute: Int = 0,
    val endMinute: Int = 0,
    val minLabel: Int = 1,
    val maxLabel: Int = 45,
    val seatLabels: List<Int> = emptyList(),
    val status: String = "listening",
    val statusText: String = "监听中",
    val lastMessage: String = "",
    val lastAreaName: String = "",
    val lastSeatLabel: String = "",
    val lastSeatId: String = "",
    val consecutiveFailures: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val lastRunAt: String = "",
)

@Immutable
data class LibrarySeatReservationRecord(
    val id: String = "",
    val seatId: String = "",
    val seatLabel: String = "",
    val receipt: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val actualTime: String = "",
    val location: String = "",
    val buildName: String = "",
    val floorName: String = "",
    val roomName: String = "",
    val status: String = "",
    val statusText: String = "未知",
    val message: String = "",
    val awayRange: String = "",
)

@Immutable
data class LibrarySeatReservationHistory(
    val total: Int = 0,
    val records: List<LibrarySeatReservationRecord> = emptyList(),
)

@Immutable
data class LibrarySeatBreachRecord(
    val id: String = "",
    val status: String = "",
    val statusText: String = "未知",
    val seatLabel: String = "",
    val location: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val actualTime: String = "",
    val awayRange: String = "",
)

@Immutable
data class LibrarySeatBreachPage(
    val total: Int = 0,
    val records: List<LibrarySeatBreachRecord> = emptyList(),
)

@Immutable
data class LibrarySeatDoorLog(
    val id: String = "",
    val doorName: String = "",
    val dateTime: String = "",
    val direction: Int = 0,
    val directionText: String = "未知",
)

@Immutable
data class LibrarySeatMakeLife(
    val stageName: String = "",
    val createdDate: String = "",
    val sourceName: String = "",
)

@Immutable
data class LibrarySeatCancelResult(
    val remainingCancelCount: Int = 0,
)

@Immutable
data class CampusMyReservation(
    val id: String = "",
    val spaceId: Int = 0,
    val spaceName: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val title: String = "",
    val statusText: String = "预约成功",
    val statusCode: String = "",
    val canCancel: Boolean = true,
    val canEndUse: Boolean = false,
    val canReschedule: Boolean = false,
    val createdAt: String = "",
)

@Immutable
data class CampusAutoReservationCandidate(
    val areaId: Int,
    val startTime: String = "09:00",
    val endTime: String = "11:00",
    val participants: String = "",
)

@Immutable
data class CampusAutoReservationAttempt(
    val candidateIndex: Int,
    val status: String,
    val conflict: Boolean = false,
    val transient: Boolean = false,
    val attempt: Int = 1,
    val message: String? = null,
    val code: String? = null,
    val errorStatus: Int? = null,
    val uncertain: Boolean = false,
    val startedAt: String? = null,
    val requestedAt: String? = null,
    val requestDurationMs: Long? = null,
    val retryDelayMs: Long? = null,
)

@Immutable
data class CampusAutoReservationRecord(
    val id: String = "",
    val date: String = "",
    val startTime: String = "",
    val endTime: String = "",
)

@Immutable
data class CampusAutoReservationTask(
    val id: String = "",
    val name: String = "",
    val enabled: Boolean = true,
    val status: String = "disabled",
    val statusText: String = "已停用",
    val nextRunAt: String? = null,
    val reservationDate: String = "",
    val executeDate: String = "",
    val executeTime: String = "08:30",
    val candidates: List<CampusAutoReservationCandidate> = emptyList(),
    val title: String = "",
    val content: String = "",
    val mobile: String = "",
    val open: Boolean = false,
    val lastStatus: String? = null,
    val lastMessage: String? = null,
    val lastCandidateIndex: Int? = null,
    val lastRunAt: String? = null,
    val lastAttempts: List<CampusAutoReservationAttempt> = emptyList(),
    val lastReservation: CampusAutoReservationRecord? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val isLocalDraft: Boolean = false,
    val lastFirstRequestAt: String? = null,
    val lastFirstRequestDelayMs: Long? = null,
)

@Immutable
data class ResourceExpiry(
    val id: String,
    val type: String,
    val name: String,
    val expiresAt: String,
    val advanceNoticeDays: Int,
)

@Immutable
data class AppAlertRecord(
    val id: String,
    val type: String,
    val sourceId: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val read: Boolean = false,
    val snoozedUntil: Long? = null,
    val origin: String = "local",
    val priority: String = "normal",
    val contentKind: String = "text",
    val contentBlocks: List<AppNotificationBlock> = emptyList(),
    val actions: List<AppNotificationAction> = emptyList(),
)

/** 与 campus-service 课程提醒接受的取值一致：服务端提醒和本机提醒共用同一个提前量。 */
internal val COURSE_REMINDER_LEAD_OPTIONS = listOf(5, 10, 15, 30, 60)
internal const val COURSE_REMINDER_DEFAULT_MINUTES = 15

internal fun normalizeCourseReminderMinutes(value: Int): Int =
    value.takeIf { it in COURSE_REMINDER_LEAD_OPTIONS } ?: COURSE_REMINDER_DEFAULT_MINUTES

@Immutable
data class AlertPreferences(
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val dailyBriefEnabled: Boolean = true,
    val morningBriefHour: Int = 7,
    val eveningBriefHour: Int = 21,
    val classFocusEnabled: Boolean = false,
    val severityFilter: String = "all",
    val incidentAlerts: Boolean = true,
    val iotAlerts: Boolean = true,
    val campusAlerts: Boolean = true,
    val backupAlerts: Boolean = true,
    val courseReminderMinutes: Int = COURSE_REMINDER_DEFAULT_MINUTES,
    val remoteEnabled: Boolean = true,
)

@Immutable
data class QuickScenePreference(
    val sceneId: String,
    val sceneName: String,
)
