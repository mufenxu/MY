package cn.pxyb.mycontrol.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TimeZone

/**
 * 课表 ICS 导入导出。
 *
 * 导出把当前学期课表按周次展开为独立的 VEVENT（UTC 时间，兼容系统日历与其他日历应用）；
 * 导入把 .ics 中的 VEVENT 写入系统日历的独立“课表导入”日历，不触碰智控中心自动同步日历。
 */
internal object TimetableIcs {
    const val MAX_CHARS = 4 * 1024 * 1024
    private const val PRODID = "-//MY Control//Timetable//CN"
    private const val UID_DOMAIN = "mycontrol.pxyb.cn"
    private const val IMPORT_ACCOUNT_NAME = "cn.pxyb.mycontrol.timetable-import"
    private const val IMPORT_CALENDAR_NAME = "课表导入"
    private val timePattern = Regex("(\\d{1,2}):(\\d{2}).*?(\\d{1,2}):(\\d{2})")
    private val utcFormat = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val utcParse = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val localParse = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val dateParse = DateTimeFormatter.ofPattern("yyyyMMdd")

    internal data class IcsEvent(
        val uid: String,
        val summary: String,
        val location: String,
        val description: String,
        val startAtMillis: Long,
        val endAtMillis: Long,
    )

    fun export(
        timetable: CampusTimetable,
        now: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val anchor = resolveAcademicCalendarAnchor(timetable, now)
        val lines = ArrayList<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:$PRODID"
        lines += "CALSCALE:GREGORIAN"
        lines += "METHOD:PUBLISH"
        lines += "X-WR-CALNAME:${escape(timetable.termText.ifBlank { "课程表" })}"
        if (anchor != null) {
            val stamp = utcFormat.format(Instant.now())
            timetable.courses.forEachIndexed { index, course ->
                if (course.day !in 1..7) return@forEachIndexed
                val times = parseTimeRange(course.timeRange) ?: return@forEachIndexed
                val weeks = course.weeks.ifEmpty { listOf(anchor.currentWeek) }.distinct().sorted()
                weeks.forEach { week ->
                    val date = anchor.termStart
                        .plusWeeks((week - 1).toLong())
                        .plusDays((course.day - 1).toLong())
                    val start = date.atTime(times.first).atZone(zone).toInstant()
                    val endDate = if (times.second > times.first) date else date.plusDays(1)
                    val end = endDate.atTime(times.second).atZone(zone).toInstant()
                    lines += "BEGIN:VEVENT"
                    lines += "UID:${stableCourseId(course, index)}-w$week@$UID_DOMAIN"
                    lines += "DTSTAMP:$stamp"
                    lines += "DTSTART:${utcFormat.format(start)}"
                    lines += "DTEND:${utcFormat.format(end)}"
                    lines += "SUMMARY:${escape(course.courseName)}"
                    if (course.location.isNotBlank()) lines += "LOCATION:${escape(course.location)}"
                    val description = listOf(course.teacher, course.weekText, course.sectionText)
                        .filter(String::isNotBlank)
                        .joinToString(" · ")
                    if (description.isNotBlank()) lines += "DESCRIPTION:${escape(description)}"
                    lines += "END:VEVENT"
                }
            }
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n", postfix = "\r\n")
    }

    fun parse(raw: String): List<IcsEvent> {
        require(raw.length <= MAX_CHARS) { "课表文件过大，无法导入。" }
        val unfolded = ArrayList<String>()
        raw.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfolded.isNotEmpty()) {
                unfolded[unfolded.lastIndex] = unfolded.last() + line.substring(1)
            } else if (line.isNotEmpty()) {
                unfolded += line
            }
        }
        val events = ArrayList<IcsEvent>()
        var fields: MutableMap<String, String>? = null
        var inEvent = false
        for (line in unfolded) {
            if (line.equals("BEGIN:VEVENT", ignoreCase = true)) {
                inEvent = true
                fields = LinkedHashMap()
                continue
            }
            if (line.equals("END:VEVENT", ignoreCase = true)) {
                if (inEvent) fields?.let { parseEvent(it) }?.let(events::add)
                inEvent = false
                fields = null
                continue
            }
            if (!inEvent || fields == null) continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).substringBefore(';').uppercase()
            fields.putIfAbsent(key, unescape(line.substring(colon + 1)))
        }
        return events
    }

    fun importToSystemCalendar(context: Context, raw: String): Int {
        val events = parse(raw)
        if (events.isEmpty()) return 0
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            throw IllegalStateException("没有日历写入权限，请先在系统设置中允许日历权限。")
        }
        val calendarId = findOrCreateImportCalendar(context)
            ?: throw IllegalStateException("无法创建“$IMPORT_CALENDAR_NAME”日历。")
        val resolver = context.contentResolver
        var imported = 0
        events.forEach { event ->
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, event.summary)
                put(CalendarContract.Events.DESCRIPTION, event.description)
                put(CalendarContract.Events.EVENT_LOCATION, event.location)
                put(CalendarContract.Events.DTSTART, event.startAtMillis)
                put(CalendarContract.Events.DTEND, event.endAtMillis)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 0)
            }
            if (resolver.insert(CalendarContract.Events.CONTENT_URI, values) != null) imported += 1
        }
        return imported
    }

    private fun parseEvent(fields: Map<String, String>): IcsEvent? {
        val summary = fields["SUMMARY"]?.trim().orEmpty()
        if (summary.isBlank()) return null
        val zone = ZoneId.systemDefault()
        val rawStart = fields["DTSTART"]?.trim().orEmpty()
        if (rawStart.isBlank()) return null
        val allDay = rawStart.length == 8 && rawStart.all(Char::isDigit)
        val start = parseIcsTime(rawStart, zone) ?: return null
        val rawEnd = fields["DTEND"]?.trim().orEmpty()
        val end = parseIcsTime(rawEnd, zone)?.takeIf { it > start }
            ?: if (allDay) {
                LocalDate.parse(rawStart, dateParse).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            } else {
                start + 60 * 60_000L
            }
        return IcsEvent(
            uid = fields["UID"]?.trim().orEmpty(),
            summary = summary,
            location = fields["LOCATION"]?.trim().orEmpty(),
            description = fields["DESCRIPTION"]?.trim().orEmpty(),
            startAtMillis = start,
            endAtMillis = end,
        )
    }

    private fun parseIcsTime(raw: String, zone: ZoneId): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return runCatching {
            when {
                value.endsWith("Z", ignoreCase = true) ->
                    Instant.from(utcParse.parse(value.uppercase())).toEpochMilli()
                value.length == 8 && value.all(Char::isDigit) ->
                    LocalDate.parse(value, dateParse).atStartOfDay(zone).toInstant().toEpochMilli()
                else -> LocalDateTime.parse(value, localParse).atZone(zone).toInstant().toEpochMilli()
            }
        }.getOrNull()
    }

    private fun findOrCreateImportCalendar(context: Context): Long? {
        val resolver = context.contentResolver
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
            arrayOf(IMPORT_ACCOUNT_NAME, CalendarContract.ACCOUNT_TYPE_LOCAL),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, IMPORT_ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, IMPORT_CALENDAR_NAME)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, IMPORT_CALENDAR_NAME)
            put(CalendarContract.Calendars.CALENDAR_COLOR, Color.rgb(37, 99, 235))
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, IMPORT_ACCOUNT_NAME)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }
        val syncAdapterUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, IMPORT_ACCOUNT_NAME)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        return resolver.insert(syncAdapterUri, values)?.let { ContentUris.parseId(it) }
    }

    private fun parseTimeRange(value: String): Pair<LocalTime, LocalTime>? {
        val match = timePattern.find(value) ?: return null
        val start = runCatching {
            LocalTime.of(match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }.getOrNull() ?: return null
        val end = runCatching {
            LocalTime.of(match.groupValues[3].toInt(), match.groupValues[4].toInt())
        }.getOrNull() ?: return null
        return start to end
    }

    private fun stableCourseId(course: CampusCourse, index: Int): String {
        val seed = course.id.ifBlank {
            course.courseCode.ifBlank { "${course.courseName}-${course.day}-${course.startSection}-$index" }
        }
        return "course-${Integer.toHexString(seed.hashCode())}"
    }

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r", "")
        .replace("\n", "\\n")

    private fun unescape(value: String): String = value
        .replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
}
