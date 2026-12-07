package cn.pxyb.mycontrol.data

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 校园研讨间预约、自动预约任务与图书馆座位响应的 JSON 解析与展示格式化工具。
 */
internal fun parseCampusReservationSpacesPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): List<CampusReservationSpace> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val directList = when (payload) {
        is JSONArray -> payload.platformObjects().filter(JSONObject::isCampusReservationSpaceRow)
        is JSONObject -> payload.optJSONArray("data").platformObjects().filter(JSONObject::isCampusReservationSpaceRow)
        else -> emptyList()
    }
    val targetList = directList.takeIf { it.isNotEmpty() } ?: findNestedCampusReservationSpaceRows(payload)
    return targetList.mapNotNull(JSONObject::toCampusReservationSpace)
}

internal fun parseLibrarySeatOverviewPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): LibrarySeatOverview {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val root = when (payload) {
        is JSONObject -> payload
        is JSONArray -> JSONObject().put("buildings", payload)
        else -> JSONObject()
    }
    val venuesSource = root.optJSONArray("buildings")
        ?: root.optJSONArray("venues")
        ?: root.optJSONArray("list")
        ?: root.optJSONArray("data")
        ?: JSONArray()
    val venues = venuesSource.platformObjects().mapNotNull { row ->
        val id = row.seatString("id", "buildingId", "value")
        val name = row.seatString("name", "buildingName", "label").ifBlank { if (id.isNotBlank()) "场馆 $id" else "" }
        if (id.isBlank() || name.isBlank()) return@mapNotNull null
        val floorsSource = row.optJSONArray("floors")
            ?: row.optJSONArray("floorList")
            ?: row.optJSONArray("children")
            ?: JSONArray()
        LibrarySeatVenue(
            id = id,
            name = name,
            floors = floorsSource.platformObjects().mapNotNull { floor ->
                val floorId = floor.seatString("id", "floorId", "value")
                val floorName = floor.seatString("name", "floorName", "label").ifBlank { if (floorId.isNotBlank()) "楼层 $floorId" else "" }
                if (floorId.isBlank() || floorName.isBlank()) null else LibrarySeatFloor(floorId, floorName)
            },
        )
    }
    val dates = (root.optJSONArray("dates")
        ?: root.optJSONObject("data")?.optJSONArray("dates")
        ?: json.optJSONArray("dates")
        ?: jsonArray).toStringList()
    return LibrarySeatOverview(venues = venues, dates = dates)
}

internal fun parseLibrarySeatAreasPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): List<LibrarySeatArea> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("areas")?.platformObjects()
            ?: payload.optJSONArray("pageList")?.platformObjects()
            ?: payload.optJSONArray("list")?.platformObjects()
            ?: payload.optJSONArray("rows")?.platformObjects()
            ?: payload.optJSONArray("records")?.platformObjects()
            ?: payload.optJSONObject("data")?.optJSONArray("pageList")?.platformObjects()
            ?: payload.optJSONObject("data")?.optJSONArray("list")?.platformObjects()
            ?: payload.optJSONObject("data")?.optJSONArray("rows")?.platformObjects()
            ?: payload.optJSONObject("data")?.optJSONArray("records")?.platformObjects()
            ?: emptyList()
        else -> emptyList()
    }
    return rows.mapNotNull { row ->
        val id = row.seatString("id", "roomId", "areaId", "area_id")
        if (id.isBlank()) return@mapNotNull null
        LibrarySeatArea(
            id = id,
            venueId = row.seatString("buildingId", "venueId"),
            floorId = row.seatString("floorId"),
            name = row.seatString("name", "roomName").ifBlank { "阅览区 $id" },
            nameE = row.seatString("nameE", "englishName"),
            buildingName = row.seatString("buildingName", "venueName"),
            floorName = row.seatString("floorName"),
            seatTotal = row.optionalSeatInt("seatTotal", "total"),
            seatFree = row.optionalSeatInt("seatFree", "free"),
            seatLock = row.optionalSeatInt("seatLock", "locked"),
            seatScene = row.optionalSeatInt("seatScene", "scene"),
            maxMinute = row.optionalSeatInt("maxMinute"),
            type = row.seatString("type"),
            markMode = row.optionalSeatInt("markMode"),
        )
    }
}

internal fun parseLibrarySeatSeatsPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): List<LibrarySeatStatus> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> {
            val direct = mutableListOf<JSONObject>()
            val keys = payload.keys()
            while (keys.hasNext()) {
                val value = payload.opt(keys.next())
                when (value) {
                    is JSONObject -> direct.add(value)
                    is JSONArray -> direct.addAll(value.platformObjects())
                }
            }
            direct
        }
        else -> emptyList()
    }
    return rows.mapNotNull { row ->
        val id = row.seatString("id", "seatId")
        if (id.isBlank()) return@mapNotNull null
        val status = row.seatString("status")
        LibrarySeatStatus(
            id = id,
            label = row.seatString("label", "seatNo", "no").ifBlank { id },
            name = row.seatString("name", "seatName").ifBlank { "座位 $id" },
            status = status,
            statusText = when (status.uppercase()) {
                "FREE" -> "可预约"
                "IN_USE" -> "已占用"
                "LOCK", "LOCKED" -> "锁定"
                "BROKEN" -> "不可用"
                else -> status.ifBlank { "未知" }
            },
            isFree = status.equals("FREE", ignoreCase = true),
        )
    }.sortedWith(compareBy<LibrarySeatStatus> { it.label.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.label })
}

internal fun parseLibrarySeatTimelinePayload(json: JSONObject): LibrarySeatTimeline {
    val data = json.optJSONObject("data") ?: json
    val free = data.optJSONArray("free").platformObjects().mapNotNull { row ->
        val left = row.optDouble("left", Double.NaN)
        val width = row.optDouble("width", Double.NaN)
        if (left.isNaN() || width.isNaN() || width <= 0.0) return@mapNotNull null
        LibrarySeatTimelineSlice(
            left = left.coerceIn(0.0, 100.0).toFloat(),
            width = width.coerceIn(0.0, 100.0).toFloat(),
        )
    }.sortedBy { it.left }
    val marks = data.optJSONArray("marks").platformObjects().mapNotNull { row ->
        val left = row.optDouble("left", Double.NaN)
        if (left.isNaN()) return@mapNotNull null
        LibrarySeatTimelineMark(
            left = left.coerceIn(0.0, 100.0).toFloat(),
            label = row.seatString("label", "text", "name"),
        )
    }.sortedBy { it.left }
    return LibrarySeatTimeline(free = free, marks = marks)
}

internal fun parseLibrarySeatReservationRecordsPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): List<LibrarySeatReservationRecord> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("list")?.platformObjects()
            ?: payload.optJSONArray("records")?.platformObjects()
            ?: payload.optJSONArray("pageList")?.platformObjects()
            ?: emptyList()
        else -> emptyList()
    }
    return rows.mapNotNull { parseLibrarySeatReservationRecord(it) }
}

internal fun parseLibrarySeatReservationHistoryPayload(
    json: JSONObject,
    jsonArray: JSONArray = JSONArray(),
): LibrarySeatReservationHistory {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("list")?.platformObjects()
            ?: payload.optJSONArray("records")?.platformObjects()
            ?: emptyList()
        else -> emptyList()
    }
    val total = if (payload is JSONObject) payload.optInt("total", payload.optInt("count", rows.size)) else rows.size
    return LibrarySeatReservationHistory(
        total = total,
        records = rows.mapNotNull { parseLibrarySeatReservationRecord(it) },
    )
}

internal fun parseLibrarySeatReservationRecord(row: JSONObject): LibrarySeatReservationRecord? {
    val id = row.seatString("id")
    if (id.isBlank()) return null
    val status = row.seatString("status")
    return LibrarySeatReservationRecord(
        id = id,
        seatId = row.seatString("seatId"),
        seatLabel = row.seatString("seatLabel", "seatNo"),
        receipt = row.seatString("receipt"),
        date = row.seatString("date", "makeDateStr", "makeDate"),
        startTime = row.seatString("startTime", "makeBeginStr"),
        endTime = row.seatString("endTime", "makeEndStr"),
        actualTime = row.seatString("actualTime", "actualStr"),
        location = row.seatString("location"),
        buildName = row.seatString("buildName"),
        floorName = row.seatString("floorName"),
        roomName = row.seatString("roomName"),
        status = status,
        statusText = librarySeatReservationStatusText(status),
        message = row.seatString("message"),
        awayRange = row.seatString("awayRange"),
    )
}

internal fun librarySeatReservationStatusText(status: String): String = when (status.uppercase()) {
    "RESERVE" -> "预约"
    "CHECK_IN" -> "履约中"
    "AWAY" -> "暂离"
    "LEAVE_EARLY" -> "早退"
    "STOP" -> "已结束"
    "MISS" -> "失约"
    "CANCEL" -> "已取消"
    "NO_STOP" -> "未签退"
    else -> status.ifBlank { "未知" }
}

internal fun parseLibrarySeatCurrentUsePayload(json: JSONObject): LibrarySeatReservationRecord? =
    json.optJSONObject("data")?.let { parseLibrarySeatReservationRecord(it) }

internal fun parseLibrarySeatCancelResultPayload(json: JSONObject): LibrarySeatCancelResult {
    val remaining = when (val data = json.opt("data")) {
        is Number -> data.toInt()
        is JSONObject -> data.optionalSeatInt("remainingCancelCount", "count")
        else -> 0
    }
    return LibrarySeatCancelResult(remainingCancelCount = remaining.coerceAtLeast(0))
}

internal fun parseLibrarySeatActionMessage(json: JSONObject, fallback: String): String {
    val data = json.opt("data")
    if (data is String && data.isNotBlank()) return data
    return json.optString("message").takeIf(String::isNotBlank) ?: fallback
}

internal fun parseLibrarySeatBreachPayload(json: JSONObject, jsonArray: JSONArray = JSONArray()): LibrarySeatBreachPage {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("list")?.platformObjects()
            ?: payload.optJSONArray("records")?.platformObjects()
            ?: emptyList()
        else -> emptyList()
    }
    val records = rows.map { row ->
        val status = row.seatString("status")
        LibrarySeatBreachRecord(
            id = row.seatString("id"),
            status = status,
            statusText = row.seatString("statusText").ifBlank { librarySeatReservationStatusText(status) },
            seatLabel = row.seatString("seatLabel", "seatNo"),
            location = row.seatString("location"),
            date = row.seatString("date", "makeDateStr", "makeDate"),
            startTime = row.seatString("startTime", "makeBeginStr"),
            endTime = row.seatString("endTime", "makeEndStr"),
            actualTime = row.seatString("actualTime", "actualStr"),
            awayRange = row.seatString("awayRange"),
        )
    }
    val total = if (payload is JSONObject) {
        payload.optionalSeatInt("total", "count").takeIf { it > 0 } ?: records.size
    } else {
        records.size
    }
    return LibrarySeatBreachPage(total = total, records = records)
}

internal fun parseLibrarySeatDoorLogPayload(json: JSONObject, jsonArray: JSONArray = JSONArray()): List<LibrarySeatDoorLog> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("list")?.platformObjects() ?: emptyList()
        else -> emptyList()
    }
    return rows.map { row ->
        val direction = row.optionalSeatInt("direction")
        LibrarySeatDoorLog(
            id = row.seatString("id"),
            doorName = row.seatString("doorName"),
            dateTime = row.seatString("dateTime", "dateTimeStr"),
            direction = direction,
            directionText = row.seatString("directionText").ifBlank { if (direction == 0) "入馆" else "离馆" },
        )
    }
}

internal fun parseLibrarySeatMakeLifePayload(json: JSONObject, jsonArray: JSONArray = JSONArray()): List<LibrarySeatMakeLife> {
    val payload = json.opt("data") ?: json.takeIf { it.length() > 0 } ?: jsonArray
    val rows = when (payload) {
        is JSONArray -> payload.platformObjects()
        is JSONObject -> payload.optJSONArray("list")?.platformObjects() ?: emptyList()
        else -> emptyList()
    }
    return rows.map { row ->
        LibrarySeatMakeLife(
            stageName = row.seatString("stageName"),
            createdDate = row.seatString("createdDate"),
            sourceName = row.seatString("sourceName"),
        )
    }
}

internal fun JSONObject.toLibrarySeatWaitlistTask(): LibrarySeatWaitlistTask? {
    val id = seatString("id")
    if (id.isBlank()) return null
    val status = seatString("status").ifBlank { "listening" }
    return LibrarySeatWaitlistTask(
        id = id,
        enabled = optBoolean("enabled", false),
        venueId = seatString("venueId"),
        venueName = seatString("venueName"),
        floorId = seatString("floorId"),
        floorName = seatString("floorName"),
        date = seatString("date"),
        startMinute = optInt("startMinute", 0),
        endMinute = optInt("endMinute", 0),
        minLabel = optInt("minLabel", 1),
        maxLabel = optInt("maxLabel", 45),
        seatLabels = optJSONArray("seatLabels").toInts(),
        status = status,
        statusText = when (status) {
            "success" -> "已预约成功"
            "failed" -> "已停止"
            "stopped" -> "已停止"
            "expired" -> "时段已结束"
            else -> "监听中"
        },
        lastMessage = seatString("lastMessage"),
        lastAreaName = seatString("lastAreaName"),
        lastSeatLabel = seatString("lastSeatLabel"),
        lastSeatId = seatString("lastSeatId"),
        consecutiveFailures = optInt("consecutiveFailures", 0),
        createdAt = seatString("createdAt"),
        updatedAt = seatString("updatedAt"),
        lastRunAt = seatString("lastRunAt"),
    )
}

private fun findNestedCampusReservationSpaceRows(value: Any?): List<JSONObject> {
    val queue = ArrayDeque<Any>()
    val foundArrays = mutableListOf<List<JSONObject>>()
    if (value is JSONObject || value is JSONArray) queue.add(value)

    val seen = mutableSetOf<Any>()
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (!seen.add(current)) continue
        when (current) {
            is JSONArray -> {
                val list = current.platformObjects().filter(JSONObject::isNamedCampusReservationSpaceRow)
                if (list.isNotEmpty()) foundArrays.add(list)
                for (i in 0 until current.length()) {
                    current.opt(i)?.let { if (it is JSONObject || it is JSONArray) queue.add(it) }
                }
            }
            is JSONObject -> {
                val keys = current.keys()
                while (keys.hasNext()) {
                    current.opt(keys.next())?.let { if (it is JSONObject || it is JSONArray) queue.add(it) }
                }
            }
        }
    }
    return foundArrays.maxByOrNull { it.size } ?: emptyList()
}

private fun JSONObject.seatString(vararg keys: String): String {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val text = opt(key)?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) return text
    }
    return ""
}

private fun JSONObject.optionalSeatInt(vararg keys: String): Int {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val value = opt(key)
        val number = when (value) {
            is Number -> value.toInt()
            else -> value?.toString()?.trim()?.toIntOrNull()
        }
        if (number != null) return number
    }
    return 0
}

internal fun JSONObject.toCampusReservationSpace(): CampusReservationSpace? {
    val id = campusReservationSpaceId()
    if (id <= 0) return null
    return CampusReservationSpace(
        id = id,
        name = campusReservationSpaceName() ?: "空间 $id",
        bookingPolicy = optJSONObject("bookingPolicy")?.let { policy ->
            CampusReservationBookingPolicy(
                minPeople = policy.optInt("minPeople", 1),
                maxPeople = policy.optInt("maxPeople", 1),
                minMinutes = policy.optInt("minMinutes", 60),
                maxMinutes = policy.optInt("maxMinutes", 240),
                advanceDays = policy.optInt("advanceDays", 3),
                requiresOfficial = policy.optBoolean("requiresOfficial"),
            )
        },
    )
}

private fun JSONObject.isCampusReservationSpaceRow(): Boolean =
    campusReservationSpaceId() > 0

private fun JSONObject.isNamedCampusReservationSpaceRow(): Boolean =
    isCampusReservationSpaceRow() && campusReservationSpaceName() != null

private fun JSONObject.campusReservationSpaceId(): Int =
    optInt("id", optInt("area_id", optInt("areaId", 0)))

private fun JSONObject.campusReservationSpaceName(): String? =
    displayString("name")
        ?: displayString("area_name")
        ?: displayString("areaName")
        ?: displayString("title")
        ?: displayString("room_name")

internal fun formatCampusReservationRulesForDisplay(value: Any?): String {
    val sections = mutableListOf<String>()
    collectCampusReservationRuleSections(value, sections)
    return sections
        .map(::htmlToPlainCampusText)
        .filter { it.isNotBlank() && it != "暂无数据" }
        .distinct()
        .joinToString("\n\n")
        .ifBlank { "暂无规则信息" }
}

private fun collectCampusReservationRuleSections(value: Any?, sections: MutableList<String>) {
    when (value) {
        null, JSONObject.NULL -> Unit
        is JSONObject -> {
            val keys = value.keys()
            while (keys.hasNext()) collectCampusReservationRuleSections(value.opt(keys.next()), sections)
        }
        is JSONArray -> {
            for (index in 0 until value.length()) collectCampusReservationRuleSections(value.opt(index), sections)
        }
        is String -> sections.add(value)
    }
}

private fun htmlToPlainCampusText(value: String): String {
    var text = decodeCampusHtmlEntities(value.trim())
    text = text
        .replace(Regex("(?i)<\\s*br\\s*/?\\s*>"), "\n")
        .replace(Regex("(?i)<\\s*/\\s*(p|div|li|tr|h[1-6])\\s*>"), "\n")
        .replace(Regex("(?i)<\\s*(p|div|li|tr|h[1-6])\\b[^>]*>"), "\n")
        .replace(Regex("<[^>]+>"), "")
    text = decodeCampusHtmlEntities(text)
    return text
        .replace('\u00A0', ' ')
        .replace(Regex("[\\t ]+"), " ")
        .lines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .joinToString("\n")
}

private fun decodeCampusHtmlEntities(value: String): String {
    val named = value
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
    return Regex("&#(x?[0-9a-fA-F]+);").replace(named) { match ->
        val raw = match.groupValues[1]
        val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
            raw.drop(1).toIntOrNull(16)
        } else {
            raw.toIntOrNull()
        }
        if (codePoint != null && Character.isValidCodePoint(codePoint)) {
            String(Character.toChars(codePoint))
        } else {
            match.value
        }
    }
}

private val reservationStartTimeKeys = listOf(
    "startTime",
    "start_time",
    "start",
    "beginTime",
    "begin_time",
    "begin",
    "openTime",
    "open_time",
    "startMinute",
    "start_minute",
)

private val reservationEndTimeKeys = listOf(
    "endTime",
    "end_time",
    "end",
    "closeTime",
    "close_time",
    "finishTime",
    "finish_time",
    "endMinute",
    "end_minute",
)

internal fun JSONArray?.toReservationTimeWindows(): List<CampusReservationTimeWindow> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            optJSONObject(index)?.toReservationTimeWindow()?.let(::add)
        }
    }.distinct()
}

private fun JSONObject.toReservationTimeWindow(): CampusReservationTimeWindow? {
    val start = firstReservationTime(reservationStartTimeKeys)
    val end = firstReservationTime(reservationEndTimeKeys)
    return if (start != null && end != null && end > start) {
        CampusReservationTimeWindow(start = start.toReservationTimeText(), end = end.toReservationTimeText())
    } else {
        null
    }
}

private fun JSONObject.firstReservationTime(keys: List<String>): Int? {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        parseReservationTime(opt(key))?.let { return it }
    }
    return null
}

private fun parseReservationTime(value: Any?): Int? {
    return when (value) {
        is Number -> value.toInt().takeIf { it in 0..1440 }
        else -> {
            val text = value?.toString()?.trim().orEmpty()
            val match = Regex("^(\\d{1,2}):([0-5]\\d)(?::[0-5]\\d)?$").matchEntire(text) ?: return null
            (match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()).takeIf { it in 0..1440 }
        }
    }
}

private fun Int.toReservationTimeText(): String {
    val hour = this / 60
    val minute = this % 60
    return String.format(Locale.ROOT, "%02d:%02d", hour, minute)
}

internal fun JSONObject.toCampusAutoReservationTask(): CampusAutoReservationTask {
    val candidatesArray = optJSONArray("candidates") ?: JSONArray()
    val candidates = buildList {
        for (i in 0 until candidatesArray.length()) {
            val obj = candidatesArray.optJSONObject(i) ?: continue
            add(
                CampusAutoReservationCandidate(
                    areaId = obj.optInt("areaId", obj.optInt("area_id", 0)),
                    startTime = obj.optString("startTime", obj.optString("start_time", "09:00")),
                    endTime = obj.optString("endTime", obj.optString("end_time", "11:00")),
                    participants = obj.optJSONArray("participants")?.let { members ->
                        (0 until members.length()).joinToString(",") { members.optString(it) }
                    } ?: obj.optString("participants"),
                ),
            )
        }
    }
    val attemptsArray = optJSONArray("lastAttempts") ?: JSONArray()
    val attempts = buildList {
        for (i in 0 until attemptsArray.length()) {
            val obj = attemptsArray.optJSONObject(i) ?: continue
            add(
                CampusAutoReservationAttempt(
                    candidateIndex = obj.optInt("candidateIndex", obj.optInt("candidate_index", -1)),
                    status = obj.optString("status"),
                    conflict = obj.optBoolean("conflict", false),
                    transient = obj.optBoolean("transient", false),
                    attempt = obj.optInt("attempt", 1),
                    message = obj.nullableString("message"),
                    code = obj.nullableString("code"),
                    errorStatus = obj.optionalInt("errorStatus"),
                    uncertain = obj.optBoolean("uncertain"),
                    startedAt = obj.nullableString("startedAt"),
                    requestedAt = obj.nullableString("requestedAt"),
                    requestDurationMs = obj.nullableString("requestDurationMs")?.toLongOrNull(),
                    retryDelayMs = obj.nullableString("retryDelayMs")?.toLongOrNull(),
                ),
            )
        }
    }
    val enabled = optBoolean("enabled", true)
    val lastStatus = nullableString("lastStatus")
    val status = optString("status").ifBlank {
        when {
            enabled -> "waiting"
            lastStatus != null -> lastStatus
            else -> "disabled"
        }
    }
    val statusText = optString("statusText").ifBlank { campusAutoReservationStatusText(status) }
    val reservationObject = optJSONObject("lastReservation")
    val timings = optJSONObject("lastTimings")
    return CampusAutoReservationTask(
        id = optString("id"),
        name = optString("name"),
        enabled = enabled,
        status = status,
        statusText = statusText,
        nextRunAt = nullableString("nextRunAt"),
        reservationDate = optString("reservationDate", optString("reservation_date", optString("startDate", optString("start_date", "")))),
        executeDate = optString("executeDate", optString("execute_date", optString("runDate", optString("run_date", "")))),
        executeTime = optString("executeTime", optString("execute_time", "08:30")),
        candidates = candidates,
        title = optString("title"),
        content = optString("content"),
        mobile = optString("mobile", optString("phone", "")),
        open = optBoolean("open", false),
        lastStatus = lastStatus,
        lastMessage = nullableString("lastMessage"),
        lastCandidateIndex = optIntOrNull("lastCandidateIndex"),
        lastRunAt = nullableString("lastRunAt"),
        lastAttempts = attempts,
        lastFirstRequestAt = timings?.nullableString("firstRequestAt"),
        lastFirstRequestDelayMs = timings?.nullableString("firstRequestDelayMs")?.toLongOrNull(),
        lastReservation = reservationObject?.let {
            CampusAutoReservationRecord(
                id = it.optString("id", it.optString("order_id", it.optString("orderId", ""))),
                date = it.optString("date", it.optString("start_date", it.optString("startDate", ""))),
                startTime = it.optString("startTime", it.optString("start_time", "")),
                endTime = it.optString("endTime", it.optString("end_time", "")),
            )
        },
        createdAt = nullableString("createdAt"),
        updatedAt = nullableString("updatedAt"),
    )
}

private fun campusAutoReservationStatusText(status: String): String = when (status) {
    "waiting" -> "等待运行"
    "ready" -> "待执行"
    "running" -> "正在执行"
    "succeeded" -> "已完成"
    "failed" -> "执行失败"
    "auth_required" -> "需重新登录"
    "unconfirmed" -> "结果待确认"
    "stopped" -> "已停止"
    "expired" -> "已过期"
    "invalid" -> "配置无效"
    else -> "已停用"
}

internal fun CampusAutoReservationTask.toJson(): JSONObject = JSONObject().apply {
    put("name", name.trim())
    put("enabled", enabled)
    put("reservationDate", reservationDate.trim())
    put("executeDate", executeDate.trim())
    put("executeTime", executeTime.trim())
    put("title", title.trim())
    put("content", content.trim())
    put("mobile", mobile.trim())
    put("open", open)
    val candidatesArr = JSONArray()
    candidates.forEach { candidate ->
        candidatesArr.put(
            JSONObject().apply {
                put("areaId", candidate.areaId)
                put("startTime", candidate.startTime)
                put("endTime", candidate.endTime)
                if (candidate.participants.isNotBlank()) put("participants", candidate.participants)
            },
        )
    }
    put("candidates", candidatesArr)
}

internal fun JSONObject.toCampusMyReservation(): CampusMyReservation = CampusMyReservation(
    id = optString("id", optString("order_id", optString("orderId", ""))),
    spaceId = optInt("spaceId", optInt("space_id", optInt("areaId", optInt("area_id", 0)))),
    spaceName = optString("spaceName", optString("space_name", optString("areaName", optString("area_name", optString("room_name", optString("name", "研讨间")))))),
    date = optString("date", optString("order_date", optString("reserve_date", ""))),
    startTime = optString("startTime", optString("start_time", optString("begin_time", ""))),
    endTime = optString("endTime", optString("end_time", optString("finish_time", ""))),
    title = optString("title", optString("subject", "个人预约研讨")),
    statusText = optString("statusText", optString("status_text", optString("status_name", optString("status", "预约成功")))),
    statusCode = optString("statusCode", optString("status_code", optString("status", ""))),
    canCancel = optBoolean("canCancel", true),
    canEndUse = optBoolean("canEndUse", false),
    canReschedule = optBoolean("canReschedule", false),
    createdAt = optString("createdAt", optString("created_at", "")),
)

internal fun formatCampusJsonValue(value: Any?): String = when (value) {
    null, JSONObject.NULL, "" -> "暂无数据"
    is JSONObject -> {
        val keys = value.keys()
        val lines = mutableListOf<String>()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = value.opt(key)
            lines.add("$key：${formatCampusJsonValue(item)}")
        }
        lines.joinToString("\n").ifBlank { "暂无数据" }
    }
    is JSONArray -> {
        val lines = mutableListOf<String>()
        for (i in 0 until value.length()) {
            lines.add(formatCampusJsonValue(value.opt(i)))
        }
        lines.joinToString("\n").ifBlank { "暂无数据" }
    }
    else -> value.toString()
}
