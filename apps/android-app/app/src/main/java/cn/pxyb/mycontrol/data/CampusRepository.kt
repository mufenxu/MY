package cn.pxyb.mycontrol.data

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.YearMonth

class CampusRepository internal constructor(private val http: PlatformHttpClient) {
    suspend fun reportLowBalance(balance: Double, threshold: Double): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("balance", balance).put("threshold", threshold)
        http.execute("/api/app/energy-alert", "POST", body).json.optBoolean("managed")
    }

    suspend fun energyReport(month: String): JSONObject = withContext(Dispatchers.IO) {
        http.withRequestMetadata(allowCache = false) {
            campusData("$CAMPUS_ENERGY_SUMMARY_PATH?time=${YearMonth.parse(month)}")
        }.value
    }
    val chaoxing = ChaoxingRepository(http)
    private val librarySeatSeatCache = LinkedHashMap<String, Pair<Long, List<LibrarySeatStatus>>>()

    suspend fun campusTimetable(): CampusTimetable = withContext(Dispatchers.IO) {
        val envelope = http.execute(CAMPUS_TIMETABLE_PATH).json
        val json = envelope.optJSONObject("data") ?: envelope
        CampusTimetable(
            currentCalendarText = json.optString("currentCalendarText"),
            termText = json.optString("termText"),
            schoolCalendar = json.optJSONObject("schoolCalendar")?.let { calendar ->
                CampusAcademicCalendar(
                    academicYear = calendar.optString("academicYear"),
                    season = calendar.optString("season"),
                    termLabel = calendar.optString("termLabel"),
                    termStartDate = calendar.optString("termStartDate"),
                    termEndDate = calendar.optString("termEndDate"),
                    teachingWeeks = calendar.optIntOrNull("teachingWeeks"),
                    weekFirst = calendar.optInt("weekFirst", 1),
                    currentWeek = calendar.optIntOrNull("currentWeek"),
                    isHoliday = calendar.optBoolean("isHoliday"),
                    statusText = calendar.optString("statusText"),
                    events = calendar.optJSONArray("events").platformObjects().map { event ->
                        CampusCalendarEvent(
                            startDate = event.optString("startDate"),
                            endDate = event.optString("endDate"),
                            label = event.optString("label"),
                        )
                    },
                )
            },
            generatedAt = json.nullableString("generatedAt"),
            live = json.optBoolean("live"),
            staleReason = json.nullableString("staleReason"),
            courses = json.optJSONArray("courses").platformObjects().map { item ->
                val location = item.optJSONObject("location")
                CampusCourse(
                    id = item.optString("id"),
                    courseCode = item.optString("courseCode"),
                    courseName = item.optString("courseName", "课程"),
                    teacher = item.optString("teacher"),
                    weekText = item.optString("weekText"),
                    weeks = item.optJSONArray("weeks").toInts(),
                    day = item.optInt("day"),
                    dayName = item.optString("dayName"),
                    sectionText = item.optString("sectionText"),
                    startSection = item.optInt("startSection"),
                    endSection = item.optInt("endSection"),
                    timeRange = item.optString("timeRange"),
                    location = location?.optString("display") ?: item.optString("location"),
                    sectionNo = item.optString("sectionNo"),
                )
            },
        )
    }

    suspend fun campusDashboard(): CampusDashboard = withContext(Dispatchers.IO) {
        supervisorScope {
            val timetable = async { campusTimetable() }
            val gpa = async { campusRequestOrNull(::campusGpa) }
            val freeClassrooms = async { campusRequestOrNull { campusFreeClassrooms() } }
            val campus = async { campusRequestOrNull(::campusLife) }
            val energy = async { campusRequestOrNull(::campusEnergy) }
            val campusLife = campus.await()
            val campusEnergy = energy.await()
            CampusDashboard(
                timetable = timetable.await(),
                overview = CampusOverview(
                    gpa = gpa.await(),
                    freeClassrooms = freeClassrooms.await(),
                    cardBalance = campusLife?.cardBalance,
                    waterCode = campusLife?.waterCode,
                    dormitory = campusLife?.dormitory,
                    energyBalance = campusEnergy?.balance,
                    energyRoom = campusEnergy?.room,
                ),
            )
        }
    }

    internal suspend fun campusGpa(): CampusGpa = withContext(Dispatchers.IO) {
        val data = campusData(CAMPUS_GPA_PATH)
        val rows = data.optJSONArray("rows").platformObjects()
        fun value(type: String): String? = rows.firstOrNull { it.optString("type") == type }
            ?.displayString("value")

        CampusGpa(
            overall = data.optJSONObject("main")?.displayString("value") ?: value("GPA"),
            core = value("核心课GPA"),
            required = value("必修课GPA"),
            degree = value("学位课GPA"),
        )
    }

    suspend fun campusFreeClassrooms(
        dayplus: Int = 0,
        sections: List<Int> = listOf(11, 12),
        building: String = "study",
    ): CampusFreeClassrooms = withContext(Dispatchers.IO) {
        val safeDayplus = dayplus.coerceIn(0, 2)
        val safeSections = sections.filter { it in 1..12 }.distinct().sorted().ifEmpty { listOf(11, 12) }
        val safeBuilding = building.takeIf {
            it in setOf("study", "all", "111", "112", "201", "202", "203", "205", "701")
        } ?: "study"
        val path = "$CAMPUS_FREE_CLASSROOMS_PATH?dayplus=$safeDayplus&sections=${safeSections.joinToString(",")}&building=${encodePath(safeBuilding)}"
        val data = campusData(path)
        val stats = data.optJSONObject("stats") ?: JSONObject()
        CampusFreeClassrooms(
            rooms = stats.optionalInt("rooms"),
            seats = stats.optionalInt("seats"),
            dayLabel = data.displayString("dayLabel"),
            date = data.displayString("date"),
            weekday = data.displayString("weekday"),
            sections = data.optJSONArray("sections").toInts(),
            sectionTimes = data.optJSONArray("sectionTimes").platformObjects().map { item ->
                CampusSectionTime(
                    section = item.optInt("section"),
                    start = item.optString("start"),
                    end = item.optString("end"),
                )
            },
            building = data.optJSONObject("building")?.let { item ->
                CampusFreeClassroomOption(
                    value = item.optString("value"),
                    name = item.optString("name"),
                )
            },
            buildingOptions = data.optJSONArray("buildingOptions").platformObjects().map { item ->
                CampusFreeClassroomOption(
                    value = item.optString("value"),
                    name = item.optString("name"),
                )
            },
            buildings = data.optJSONArray("buildings").platformObjects().map { item ->
                CampusFreeClassroomBuilding(
                    number = item.optString("number"),
                    name = item.optString("name"),
                    roomCount = item.optInt("roomCount"),
                    seats = item.optInt("seats"),
                    rooms = item.optJSONArray("rooms").platformObjects().map { room ->
                        CampusFreeClassroomRoom(
                            room = room.optString("room"),
                            floor = room.displayString("floor"),
                            seats = room.optionalInt("seats")?.takeIf { it > 0 },
                        )
                    },
                )
            },
            buildingCount = stats.optionalInt("buildings"),
        )
    }

    suspend fun campusReservationSpaces(
        date: String? = null,
        startTime: String? = null,
        endTime: String? = null,
        excludeReservationId: String? = null,
    ): List<CampusReservationSpace> = withContext(Dispatchers.IO) {
        val queryParams = mutableListOf<String>()
        if (!date.isNullOrBlank()) queryParams.add("date=${Uri.encode(date.trim())}")
        if (!startTime.isNullOrBlank()) queryParams.add("startTime=${Uri.encode(startTime.trim())}")
        if (!endTime.isNullOrBlank()) queryParams.add("endTime=${Uri.encode(endTime.trim())}")
        if (!excludeReservationId.isNullOrBlank()) queryParams.add("excludeReservationId=${Uri.encode(excludeReservationId.trim())}")
        val queryString = if (queryParams.isNotEmpty()) "?${queryParams.joinToString("&")}" else ""
        val response = http.execute("$CAMPUS_LIBROOM_SPACES_PATH$queryString")
        parseCampusReservationSpacesPayload(response.json, response.jsonArray)
    }

    suspend fun campusReservationOfficialWebSession(): PlatformWebSession = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBROOM_OFFICIAL_WEBVIEW_LOGIN_PATH)
        val data = response.json.optJSONObject("data") ?: response.json
        val url = data.optString("url").takeIf { it.isNotBlank() }
            ?: throw ApiException("服务端未返回学校官方预约地址。", 500, "LIBROOM_OFFICIAL_URL_MISSING")
        PlatformWebSession(
            url = url,
            cookies = data.optJSONArray("cookies").platformObjects().mapNotNull { item ->
                val cookieUrl = item.optString("url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                val cookieValue = item.optString("value").takeIf { "=" in it } ?: return@mapNotNull null
                PlatformWebCookie(cookieUrl, cookieValue)
            },
        )
    }

    suspend fun librarySeatOfficialWebSession(): PlatformWebSession = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBRARY_SEAT_OFFICIAL_WEBVIEW_LOGIN_PATH)
        val data = response.json.optJSONObject("data") ?: response.json
        val url = data.optString("url").takeIf { it.isNotBlank() }
            ?: throw ApiException("服务端未返回学校座位预约地址。", 500, "LIBRARY_SEAT_OFFICIAL_URL_MISSING")
        PlatformWebSession(
            url = url,
            cookies = data.optJSONArray("cookies").platformObjects().mapNotNull { item ->
                val cookieUrl = item.optString("url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                val cookieValue = item.optString("value").takeIf { "=" in it } ?: return@mapNotNull null
                PlatformWebCookie(cookieUrl, cookieValue)
            },
        )
    }

    suspend fun librarySeatOverview(): LibrarySeatOverview = withContext(Dispatchers.IO) {
        parseLibrarySeatOverviewPayload(http.execute(CAMPUS_LIBRARY_SEAT_OVERVIEW_PATH).json)
    }

    suspend fun librarySeatAreas(
        venueId: String,
        date: String,
        startMinute: Int,
        endMinute: Int = 0,
        floorId: String? = null,
        pageSize: Int = 50,
        currentPage: Int = 1,
        power: Boolean = false,
        window: Boolean = false,
    ): List<LibrarySeatArea> = withContext(Dispatchers.IO) {
        val query = buildList {
            add("venueId=${encodePath(venueId)}")
            add("date=${encodePath(date)}")
            add("startMinute=$startMinute")
            add("endMinute=$endMinute")
            add("pageSize=$pageSize")
            add("currentPage=$currentPage")
            add("power=$power")
            add("window=$window")
            floorId?.takeIf(String::isNotBlank)?.let { add("floorId=${encodePath(it)}") }
        }.joinToString("&", prefix = "?")
        parseLibrarySeatAreasPayload(http.execute("$CAMPUS_LIBRARY_SEAT_AREAS_PATH$query").json)
    }

    suspend fun librarySeatSeats(
        roomId: String,
        date: String,
        startMinute: Int,
        endMinute: Int,
        amPm: Int = 0,
    ): List<LibrarySeatStatus> = withContext(Dispatchers.IO) {
        val cacheKey = "$roomId|$date|$startMinute|$endMinute|$amPm"
        librarySeatSeatCache[cacheKey]
            ?.takeIf { System.currentTimeMillis() - it.first < LIBRARY_SEAT_SEAT_CACHE_MS }
            ?.let { return@withContext it.second }
        val query = buildList {
            add("roomId=${encodePath(roomId)}")
            add("date=${encodePath(date)}")
            add("startMinute=$startMinute")
            add("endMinute=$endMinute")
            if (amPm > 0) add("amPm=$amPm")
        }.joinToString("&", prefix = "?")
        val seats = parseLibrarySeatSeatsPayload(http.execute("$CAMPUS_LIBRARY_SEAT_SEATS_PATH$query").json)
        if (librarySeatSeatCache.size >= LIBRARY_SEAT_SEAT_CACHE_LIMIT) librarySeatSeatCache.clear()
        librarySeatSeatCache[cacheKey] = System.currentTimeMillis() to seats
        seats
    }

    suspend fun submitLibrarySeatReservation(request: LibrarySeatReservationRequest): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("seatId", request.seatId)
            .put("date", request.date)
            .put("startMinute", request.startMinute)
            .put("endMinute", request.endMinute)
            .put("capToken", request.capToken)
        http.execute(CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH, method = "POST", body = body)
        librarySeatSeatCache.clear()
    }

    suspend fun librarySeatTimeline(seatId: String, date: String): LibrarySeatTimeline = withContext(Dispatchers.IO) {
        val query = "?seatId=${encodePath(seatId)}&date=${encodePath(date)}"
        parseLibrarySeatTimelinePayload(http.execute("$CAMPUS_LIBRARY_SEAT_TIMELINE_PATH$query").json)
    }

    suspend fun librarySeatReservations(): List<LibrarySeatReservationRecord> = withContext(Dispatchers.IO) {
        parseLibrarySeatReservationRecordsPayload(http.execute(CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH).json)
    }

    suspend fun librarySeatReservationHistory(page: Int = 0, size: Int = 10): LibrarySeatReservationHistory =
        withContext(Dispatchers.IO) {
            val query = "?page=$page&size=$size"
            parseLibrarySeatReservationHistoryPayload(
                http.execute("$CAMPUS_LIBRARY_SEAT_RESERVATIONS_HISTORY_PATH$query").json,
            )
        }

    suspend fun librarySeatCurrentUse(): LibrarySeatReservationRecord? = withContext(Dispatchers.IO) {
        parseLibrarySeatCurrentUsePayload(http.execute(CAMPUS_LIBRARY_SEAT_CURRENT_USE_PATH).json)
    }

    suspend fun librarySeatCheckIn(): String = withContext(Dispatchers.IO) {
        parseLibrarySeatActionMessage(
            http.execute(CAMPUS_LIBRARY_SEAT_CURRENT_USE_CHECK_IN_PATH, method = "POST").json,
            "签到成功。",
        )
    }

    suspend fun librarySeatLeave(): String = withContext(Dispatchers.IO) {
        parseLibrarySeatActionMessage(
            http.execute(CAMPUS_LIBRARY_SEAT_CURRENT_USE_LEAVE_PATH, method = "POST").json,
            "已成功暂离。",
        )
    }

    suspend fun librarySeatStop(): String = withContext(Dispatchers.IO) {
        parseLibrarySeatActionMessage(
            http.execute(CAMPUS_LIBRARY_SEAT_CURRENT_USE_STOP_PATH, method = "POST").json,
            "已结束使用。",
        )
    }

    suspend fun cancelLibrarySeatReservation(reservationId: String): LibrarySeatCancelResult = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH/${encodePath(reservationId)}/cancel"
        val result = parseLibrarySeatCancelResultPayload(http.execute(path, method = "POST").json)
        librarySeatSeatCache.clear()
        result
    }

    suspend fun librarySeatBreaches(page: Int = 0, size: Int = 10): LibrarySeatBreachPage = withContext(Dispatchers.IO) {
        val query = "?page=$page&size=$size"
        parseLibrarySeatBreachPayload(http.execute("$CAMPUS_LIBRARY_SEAT_BREACHES_PATH$query").json)
    }

    suspend fun librarySeatDoorLogs(date: String): List<LibrarySeatDoorLog> = withContext(Dispatchers.IO) {
        val query = "?date=${encodePath(date)}"
        parseLibrarySeatDoorLogPayload(http.execute("$CAMPUS_LIBRARY_SEAT_DOOR_LOGS_PATH$query").json)
    }

    suspend fun librarySeatMakeLife(reservationId: String): List<LibrarySeatMakeLife> = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBRARY_SEAT_RESERVATIONS_PATH/${encodePath(reservationId)}/life"
        parseLibrarySeatMakeLifePayload(http.execute(path).json)
    }

    suspend fun librarySeatWaitlists(): List<LibrarySeatWaitlistTask> = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH)
        val data = response.json.optJSONArray("data") ?: response.jsonArray
        data.platformObjects().mapNotNull { it.toLibrarySeatWaitlistTask() }
    }

    suspend fun createLibrarySeatWaitlist(request: LibrarySeatWaitlistRequest): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("venueId", request.venueId)
            .put("floorId", request.floorId)
            .put("venueName", request.venueName)
            .put("floorName", request.floorName)
            .put("date", request.date)
            .put("startMinute", request.startMinute)
            .put("endMinute", request.endMinute)
            .put("minLabel", request.minLabel)
            .put("maxLabel", request.maxLabel)
            .put("seatLabels", JSONArray(request.seatLabels))
        http.execute(CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH, method = "POST", body = body)
    }

    suspend fun setLibrarySeatWaitlistEnabled(taskId: String, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH/${encodePath(taskId)}"
        http.execute(path, method = "PUT", body = JSONObject().put("enabled", enabled))
    }

    suspend fun deleteLibrarySeatWaitlist(taskId: String): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBRARY_SEAT_WAITLISTS_PATH/${encodePath(taskId)}"
        http.execute(path, method = "DELETE")
    }

    suspend fun campusReservationRules(spaceId: Int): String = withContext(Dispatchers.IO) {
        val response = http.execute("$CAMPUS_LIBROOM_RULES_PATH?spaceId=$spaceId")
        val data = response.json.opt("data") ?: response.json
        formatCampusReservationRulesForDisplay(data)
    }

    suspend fun campusReservationAvailability(spaceId: Int, date: String): CampusReservationAvailability = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_AVAILABILITY_PATH?spaceId=$spaceId&date=${encodePath(date)}"
        val response = http.execute(path)
        val data = response.json.opt("data") ?: response.json
        val availability = if (data is JSONObject) data.optJSONObject("availability") ?: data else null
        if (availability == null) {
            CampusReservationAvailability(detail = formatCampusJsonValue(data))
        } else {
            CampusReservationAvailability(
                freeWindows = availability.optJSONArray("freeWindows").toReservationTimeWindows(),
                busyWindows = availability.optJSONArray("busyWindows").toReservationTimeWindows(),
                detail = availability.displayString("detail") ?: formatCampusJsonValue(availability),
            )
        }
    }

    suspend fun submitCampusReservation(request: CampusReservationRequest): Unit = withContext(Dispatchers.IO) {
        http.execute(CAMPUS_LIBROOM_RESERVATIONS_PATH, method = "POST", body = request.toReservationBody())
    }

    // 学校预约系统没有修改预约的接口，改期由服务端按「先取消、再创建」执行。
    suspend fun rescheduleCampusReservation(
        reservationId: String,
        request: CampusReservationRequest,
    ): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_RESERVATIONS_PATH/${encodePath(reservationId)}/reschedule"
        http.execute(path, method = "POST", body = request.toReservationBody())
    }

    private fun CampusReservationRequest.toReservationBody(): JSONObject = JSONObject()
        .put("areaId", areaId)
        .put("date", date)
        .put("startTime", startTime)
        .put("endTime", endTime)
        .put("title", title)
        .put("content", content)
        .put("mobile", mobile)
        .put("open", open)
        .put("participants", participants)

    suspend fun campusMyReservations(): List<CampusMyReservation> = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBROOM_RESERVATIONS_PATH)
        val data = response.json.optJSONArray("data") ?: response.jsonArray
        data.platformObjects().map { it.toCampusMyReservation() }
    }

    suspend fun cancelCampusReservation(reservationId: String): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_RESERVATIONS_PATH/${encodePath(reservationId)}/cancel"
        http.execute(path, method = "POST")
    }

    suspend fun endCampusReservation(reservationId: String): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_RESERVATIONS_PATH/${encodePath(reservationId)}/end"
        http.execute(path, method = "POST")
    }

    suspend fun campusAutoReservations(): List<CampusAutoReservationTask> = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBROOM_AUTO_RESERVATIONS_PATH)
        val data = response.json.optJSONArray("data") ?: response.jsonArray
        data.platformObjects().map { it.toCampusAutoReservationTask() }
    }

    suspend fun createCampusAutoReservation(task: CampusAutoReservationTask): CampusAutoReservationTask = withContext(Dispatchers.IO) {
        val response = http.execute(CAMPUS_LIBROOM_AUTO_RESERVATIONS_PATH, method = "POST", body = task.toJson())
        val data = response.json.optJSONObject("data") ?: response.json
        data.toCampusAutoReservationTask()
    }

    suspend fun updateCampusAutoReservation(task: CampusAutoReservationTask): CampusAutoReservationTask = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_AUTO_RESERVATIONS_PATH/${encodePath(task.id)}"
        val response = http.execute(path, method = "PUT", body = task.toJson())
        val data = response.json.optJSONObject("data") ?: response.json
        data.toCampusAutoReservationTask()
    }

    suspend fun deleteCampusAutoReservation(taskId: String): Unit = withContext(Dispatchers.IO) {
        val path = "$CAMPUS_LIBROOM_AUTO_RESERVATIONS_PATH/${encodePath(taskId)}"
        http.execute(path, method = "DELETE")
    }

    internal suspend fun campusLife(): CampusLife {
        val data = campusData(CAMPUS_SUMMARY_PATH)
        return CampusLife(
            cardBalance = data.optJSONObject("card")?.displayString("totalBalance"),
            waterCode = data.optJSONObject("water")
                ?.optJSONObject("waterCode")
                ?.optJSONObject("data")
                ?.displayString("ranCode"),
            dormitory = data.optJSONObject("accommodation")
                ?.optJSONObject("profile")
                ?.displayString("dormitoryInfo"),
        )
    }

    suspend fun campusIdentityCode(): CampusIdentityCode = withContext(Dispatchers.IO) {
        val data = campusData(CAMPUS_IDENTITY_CARD_CODE_PATH, method = "POST")
        CampusIdentityCode(
            qrImage = data.optString("qrImage"),
            expiresAt = data.optString("expiresAt"),
        )
    }

    suspend fun campusWaterValve(): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(CAMPUS_WATER_VALVE_PATH)
    }

    suspend fun campusRechargeUrl(): String = withContext(Dispatchers.IO) {
        val url = campusData(CAMPUS_RECHARGE_LINK_PATH).optString("url")
        val destination = runCatching { URI(url) }.getOrNull()
        if (destination == null || destination.scheme != "https" || destination.rawAuthority != "ykt.hgu.edu.cn") {
            throw ApiException("学校未返回有效的官方充值地址。", 502, "CAMPUS_RECHARGE_URL_INVALID")
        }
        url
    }

    suspend fun campusWaterBill(month: String): CampusWaterBill = withContext(Dispatchers.IO) {
        val data = campusData("$CAMPUS_WATER_PATH?mode=month&time=$month")
        val bill = data.optJSONObject("waterBill")
        val records = bill?.optJSONArray("data").platformObjects().map { item ->
            val amount = item.optDouble("monDeal", Double.NaN)
            CampusWaterBillRecord(
                title = item.optString("deviceName", item.optString("payTypeName", "生活用水")),
                amount = if (amount.isFinite()) "¥%.2f".format(amount) else item.displayString("monDeal") ?: "--",
                time = item.optString("startTime", "--"),
                detail = item.displayString("waterCount")?.let { "$it L" }
                    ?: item.displayString("address") ?: "--",
            )
        }
        val total = records.sumOf { it.amount.removePrefix("¥").toDoubleOrNull() ?: 0.0 }
        CampusWaterBill(
            month = data.optJSONObject("billQuery")?.nullableString("label") ?: month,
            totalAmount = "¥%.2f".format(total),
            records = records,
            error = bill?.nullableString("error"),
        )
    }

    suspend fun bindCampusWaterValve(rawCode: String): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(
            CAMPUS_WATER_VALVE_BIND_PATH,
            method = "POST",
            body = JSONObject().put("rawCode", rawCode),
        )
    }

    suspend fun openCampusWaterValve(seqNo: String): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(
            CAMPUS_WATER_VALVE_OPEN_PATH,
            method = "POST",
            body = JSONObject().put("seqNo", seqNo),
        )
    }

    suspend fun closeCampusWaterValve(seqNo: String): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(
            CAMPUS_WATER_VALVE_CLOSE_PATH,
            method = "POST",
            body = JSONObject().put("seqNo", seqNo),
        )
    }

    suspend fun unbindCampusWaterValve(seqNo: String): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(
            CAMPUS_WATER_VALVE_UNBIND_PATH,
            method = "POST",
            body = JSONObject().put("seqNo", seqNo),
        )
    }

    suspend fun reorderCampusWaterValves(seqNos: List<String>): CampusWaterValve = withContext(Dispatchers.IO) {
        campusWaterValveData(
            CAMPUS_WATER_VALVE_REORDER_PATH,
            method = "POST",
            body = JSONObject().put("seqNos", JSONArray(seqNos)),
        )
    }

    private suspend fun campusWaterValveData(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
    ): CampusWaterValve {
        val envelope = http.execute(path, method = method, body = body).json
        val data = envelope.optJSONObject("data") ?: JSONObject()
        val devices = data.optJSONArray("devices").platformObjects().map { it.toCampusWaterValveDevice() }
        val legacyDevice = data.optBoolean("bound")
            .takeIf { it && devices.isEmpty() }
            ?.let { data.toCampusWaterValveDevice() }
        return CampusWaterValve(
            bound = data.optBoolean("bound") || devices.isNotEmpty(),
            seqNo = data.nullableString("seqNo"),
            deviceName = data.nullableString("deviceName"),
            running = data.optBoolean("running"),
            defaultValue = data.nullableString("defaultValue"),
            balance = data.nullableString("balance"),
            updatedAt = data.nullableString("updatedAt"),
            error = data.nullableString("error"),
            devices = devices.ifEmpty { legacyDevice?.let { listOf(it) } ?: emptyList() },
        )
    }

    private fun JSONObject.toCampusWaterValveDevice() = CampusWaterValveDevice(
        bound = optBoolean("bound", true),
        seqNo = nullableString("seqNo"),
        deviceName = nullableString("deviceName"),
        running = optBoolean("running"),
        defaultValue = nullableString("defaultValue"),
        balance = nullableString("balance"),
        updatedAt = nullableString("updatedAt"),
        error = nullableString("error"),
    )

    internal suspend fun campusEnergy(): CampusEnergy {
        val data = campusData("$CAMPUS_ENERGY_SUMMARY_PATH?time=${YearMonth.now()}")
        val wallet = data.optJSONObject("wallet")
        return CampusEnergy(
            balance = wallet?.optJSONObject("account")?.displayString("remainingSum"),
            room = wallet?.optJSONObject("account")?.displayString("roomName")
                ?: wallet?.optJSONObject("view")?.displayString("roomName")
                ?: data.optJSONObject("meters")?.optJSONObject("view")?.displayString("roomName"),
        )
    }

    private suspend fun campusData(path: String, method: String = "GET"): JSONObject {
        val envelope = http.execute(path, method = method).json
        return envelope.optJSONObject("data") ?: envelope
    }

    /** 服务端课程提醒偏好。必须回源：缓存里的旧值会把刚保存的提前量盖回去。 */
    suspend fun courseReminderPreference(): CampusCourseReminderPreference = withContext(Dispatchers.IO) {
        http.withRequestMetadata(allowCache = false) {
            parseCourseReminderPreference(campusData(CAMPUS_ACADEMIC_INTEGRATIONS_PATH).optJSONObject("reminder"))
        }.value
    }

    /**
     * 只改提前量。接口按整份偏好覆盖，所以先读出是否启用和企业微信收件人再原样带回，
     * 否则会把网页端配置好的服务端提醒关掉。
     */
    suspend fun saveCourseReminderLead(leadMinutes: Int): CampusCourseReminderPreference = withContext(Dispatchers.IO) {
        http.withRequestMetadata(allowCache = false) {
            val current = parseCourseReminderPreference(campusData(CAMPUS_ACADEMIC_INTEGRATIONS_PATH).optJSONObject("reminder"))
            if (current.leadMinutes == leadMinutes) return@withRequestMetadata current
            val envelope = http.execute(
                CAMPUS_ACADEMIC_REMINDER_PATH,
                method = "PUT",
                body = courseReminderLeadBody(current, leadMinutes),
            ).json
            parseCourseReminderPreference(envelope.optJSONObject("data") ?: envelope)
        }.value
    }

    /** 让学校给已绑定学校账号的手机号下发短信验证码。 */
    internal suspend fun sendSchoolSmsCode(phone: String): SchoolSmsChallenge = withContext(Dispatchers.IO) {
        val envelope = http.execute(
            CAMPUS_SMS_SEND_PATH,
            method = "POST",
            body = JSONObject().put("phone", phone),
        ).json
        val data = envelope.optJSONObject("data") ?: envelope
        SchoolSmsChallenge(
            pendingId = data.campusOptionalText("pendingId")
                ?: throw ApiException("学校未返回短信验证会话，请重新获取验证码。", 502, "CAS_SMS_PENDING_MISSING"),
            maskedPhone = data.campusOptionalText("phone") ?: phone,
            expiresInSeconds = data.optInt("expiresInSeconds", 300).coerceAtLeast(60),
        )
    }

    /** 用短信验证码换取学校登录票据，服务端随后零密码激活全部校园子系统。 */
    internal suspend fun verifySchoolSmsCode(pendingId: String, code: String): Unit = withContext(Dispatchers.IO) {
        http.execute(
            CAMPUS_SMS_VERIFY_PATH,
            method = "POST",
            body = JSONObject()
                .put("pendingId", pendingId)
                .put("code", code)
                .put("rememberMe", true),
        )
    }

    private suspend fun <T> campusRequestOrNull(request: suspend () -> T): T? = try {
        request()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    internal data class CampusLife(
        val cardBalance: String?,
        val waterCode: String?,
        val dormitory: String?,
    )

    internal data class CampusEnergy(val balance: String?, val room: String?)

}

private const val LIBRARY_SEAT_SEAT_CACHE_MS = 60_000L

private const val LIBRARY_SEAT_SEAT_CACHE_LIMIT = 40

/** 一次待验证的短信登录会话。 */
internal data class SchoolSmsChallenge(
    val pendingId: String,
    val maskedPhone: String,
    val expiresInSeconds: Int,
)

/** campus-service 的课程提醒偏好：应用收件箱、企业微信提醒与本机课前提醒共用其中的提前量。 */
data class CampusCourseReminderPreference(
    val enabled: Boolean = false,
    val recipientId: String = "",
    val leadMinutes: Int = COURSE_REMINDER_DEFAULT_MINUTES,
)

internal fun parseCourseReminderPreference(json: JSONObject?): CampusCourseReminderPreference = CampusCourseReminderPreference(
    enabled = json?.optBoolean("enabled") ?: false,
    recipientId = json?.campusOptionalText("recipientId").orEmpty(),
    leadMinutes = normalizeCourseReminderMinutes(json?.optInt("leadMinutes", COURSE_REMINDER_DEFAULT_MINUTES) ?: COURSE_REMINDER_DEFAULT_MINUTES),
)

internal fun courseReminderLeadBody(current: CampusCourseReminderPreference, leadMinutes: Int): JSONObject = JSONObject()
    .put("enabled", current.enabled)
    .put("recipientId", current.recipientId)
    .put("leadMinutes", normalizeCourseReminderMinutes(leadMinutes))

/**
 * 服务端对不存在的字段可能返回 JSON null，`optString` 会得到字面量 "null"，
 * 直接透到界面会显示成 "null"。这里统一收敛成 null。
 */
internal fun JSONObject.campusOptionalText(key: String): String? =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }
