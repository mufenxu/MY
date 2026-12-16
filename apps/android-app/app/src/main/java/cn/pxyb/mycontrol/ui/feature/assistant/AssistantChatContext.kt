package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.assistant.currentTeachingWeek
import cn.pxyb.mycontrol.data.CampusCourse
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.data.isSnoozedAt
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.util.DateTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject

internal data class AssistantContext(
    val data: JSONObject,
    val sources: List<AssistantSourceUi>,
    val directReply: String?,
)

private enum class CourseQuery { Today, Tomorrow, TomorrowFirst, Next }

private val campusZone = ZoneId.of("Asia/Shanghai")
private val nextCourse = Regex("""(?:请问|查一下)?(?:我的?)?(?:下一节课|下节课)(?:是?什么(?:课|时候)?|是?哪门(?:课)?|(?:在)?哪(?:里|儿)?(?:上课|上)?|几点(?:上课|上)?|在哪个教室)?""")
private val firstCourse = Regex("""明天(?:的)?第一节课(?:是?什么(?:课|时候)?|是?哪门(?:课)?|(?:在)?哪(?:里|儿)?(?:上课|上)?|几点(?:上课|上)?|在哪个教室)?""")
private val dayCourses = Regex("""(?:请问)?(?:我)?(今天|明天)(?:我)?(?:有(?:什么|哪些)?课(?:吗)?|上什么课|的课表|课表|课程|课程安排)""")
private val pendingTodos = Regex("""(?:(?:我)?还有|(?:我)?有|查看)?(?:哪些|多少|未完成的?|剩余)?待办(?:还没做|未完成|有哪些|还有哪些|吗)?""")
private val unreadAlerts = Regex("""(?:汇总|看看|查看|有|有哪些|多少|我的)?未读(?:告警|通知)(?:汇总|有哪些|有多少|吗)?""")
private val newTodo = Regex("""(?:创建|新建|新增|添加|加[一个条]*|记[一下条个]*|写[一个条]*).{0,10}待办""")

internal fun buildAssistantChatContext(
    question: String,
    state: AppUiState,
    campus: CampusDataUiState,
    today: LocalDate = LocalDate.now(campusZone),
    nowMillis: Long = System.currentTimeMillis(),
    relatedQuestion: String? = null,
    operations: OperationsDataUiState,
    personal: PersonalWorkspaceUiState,
): AssistantContext {
    val questionText = question.trim().trimEnd('？', '?', '。', '！', '!')
    val creation = newTodo.find(questionText)
    val text = when {
        creation != null -> questionText.substring(0, creation.range.first)
        relatedQuestion != null -> "$relatedQuestion $questionText"
        else -> questionText
    }
    val courseQuery = when {
        nextCourse.matches(questionText) -> CourseQuery.Next
        firstCourse.matches(questionText) -> CourseQuery.TomorrowFirst
        dayCourses.matches(questionText) -> if (questionText.contains("明天")) CourseQuery.Tomorrow else CourseQuery.Today
        relatedQuestion != null && nextCourse.matches(relatedQuestion.trimEnd('？', '?', '。')) ->
            if (questionText.contains("明天")) CourseQuery.TomorrowFirst else CourseQuery.Next
        else -> null
    }
    val directTodo = pendingTodos.matches(questionText)
    val directAlert = unreadAlerts.matches(questionText)
    val plan = listOf("怎么安排", "安排一下", "今日概览", "今天的日程", "明天的日程", "今天要做什么", "明天要做什么")
        .any(text::contains)
    val data = JSONObject().put("date", today.toString()).put("generatedAt", nowMillis)
    val sources = mutableListOf<AssistantSourceUi>()
    var directReply: String? = null

    fun source(section: DataSection, title: String, destination: String, available: Boolean, detail: String = ""): AssistantSourceUi {
        val load = state.sectionLoadStates[section]
        val cached = load?.fromCache == true || load?.cacheFallback == true
        val status = when {
            !available && load?.refreshing == true -> "正在加载"
            !available -> "暂无数据"
            cached -> "缓存"
            load?.error != null -> "刷新失败，显示已有数据"
            else -> "工作台数据"
        }
        val updated = if (cached) load?.cachedAtMillis ?: load?.updatedAtMillis else load?.updatedAtMillis
        return AssistantSourceUi(title, destination, status, updated?.let(DateTimeUtils::formatLocalDateTime), detail)
    }

    if (plan || courseQuery != null || listOf("课程", "课表", "节课", "什么课", "上课").any(text::contains)) {
        val timetable = campus.timetable
        val base = source(DataSection.Campus, "课表", "timetable", timetable != null)
        val query = courseQuery ?: when {
            text.contains("下节") || text.contains("下一节") -> CourseQuery.Next
            text.contains("明天") -> CourseQuery.Tomorrow
            else -> CourseQuery.Today
        }
        val (summary, rows) = courseSummary(timetable, query, today, nowMillis)
        val courseSource = base.copy(
            status = if (timetable != null && !timetable.live && base.status == "工作台数据") "课表快照" else base.status,
            updatedAt = timetable?.generatedAt?.takeIf(String::isNotBlank)?.let(DateTimeUtils::formatPlatformTime) ?: base.updatedAt,
            detail = rows.joinToString("\n"),
        )
        sources += courseSource
        data.put("timetable", JSONObject().put("status", courseSource.status)
            .put("updatedAt", courseSource.updatedAt ?: JSONObject.NULL).put("summary", summary).put("courses", JSONArray(rows)))
        if (courseQuery != null) directReply = summary
    }

    if (plan || directTodo || text.contains("待办")) {
        val pending = personal.todoSnapshot.tasks.filterNot { it.completed }
        val loaded = personal.todoSnapshot.tasks.isNotEmpty() || state.sectionLoadStates[DataSection.Todos]?.updatedAtMillis != null
        val titles = pending.take(8).map { it.title.take(100) }
        val todoSource = source(DataSection.Todos, "待办", "todos", loaded, titles.joinToString("\n"))
        sources += todoSource
        data.put("todoStatus", todoSource.status)
        if (loaded) {
            data.put("pendingTodoCount", pending.size)
            if (titles.isNotEmpty()) data.put("pendingTodos", titles.joinToString("；"))
        }
        if (directTodo) directReply = if (loaded) "有 " + pending.size + " 项未完成待办。" else "待办数据尚未加载。"
    }

    val wantsAlerts = directAlert || listOf("告警", "通知", "未读").any(text::contains) &&
        !listOf("标为已读", "标记已读", "标记为已读", "全部已读").any(questionText::contains)
    if (wantsAlerts) {
        val unread = personal.alerts.filter { !it.read && !it.isSnoozedAt(nowMillis) }
        val loaded = personal.alerts.isNotEmpty() || state.sectionLoadStates[DataSection.Notifications]?.updatedAtMillis != null
        val titles = unread.take(6).map { it.title.take(100) }
        val alertSource = source(DataSection.Notifications, "通知中心", "notifications", loaded, titles.joinToString("\n"))
        sources += alertSource
        data.put("notificationStatus", alertSource.status)
        if (loaded) {
            data.put("unreadAlertCount", unread.size)
            if (titles.isNotEmpty()) data.put("recentAlerts", titles.joinToString("；"))
        }
        if (directAlert) directReply = if (loaded) "当前有 " + unread.size + " 条未读通知（不含稍后提醒）。" else "通知数据尚未加载。"
    }
    if (listOf("故障", "事件", "运维", "事故").any(text::contains)) {
        val details = operations.activeIncidents.take(6).map { it.severity + " " + it.title.take(85) }
        val loaded = state.sectionLoadStates[DataSection.Incidents]?.updatedAtMillis != null || details.isNotEmpty()
        val incidentSource = source(DataSection.Incidents, "运行事件", "operations", loaded, details.joinToString("\n"))
        sources += incidentSource
        data.put("incidentStatus", incidentSource.status)
        if (loaded) data.put("incidents", details.joinToString("；"))
    }
    if (text.contains("到期") || text.contains("续费")) {
        val details = campus.resourceExpiries.take(6).map { it.type.take(24) + " " + it.name.take(56) + " 于 " + it.expiresAt.take(24) + " 到期" }
        val loaded = state.sectionLoadStates[DataSection.Resources]?.updatedAtMillis != null || details.isNotEmpty()
        val resourceSource = source(DataSection.Resources, "资源到期", "today", loaded, details.joinToString("\n"))
        sources += resourceSource
        data.put("resourceStatus", resourceSource.status)
        if (loaded) data.put("resourceExpiries", details.joinToString("；"))
    }
    if (text.contains("备份") || text.contains("容灾")) {
        val backup = operations.backup
        val backupSource = source(DataSection.Backup, "备份状态", "operations", backup != null)
        sources += backupSource
        data.put("backupStatus", backupSource.status)
        if (backup != null) {
            data.put("backupAgeHours", backup.ageHours?.toString() ?: "未知")
            data.put("backupRpoState", backup.rpoState)
            data.put("backupValidCount", backup.validBackups)
        }
    }
    return AssistantContext(data, sources, directReply)
}

private fun courseSummary(
    timetable: CampusTimetable?,
    query: CourseQuery,
    today: LocalDate,
    nowMillis: Long,
): Pair<String, List<String>> {
    if (timetable == null) return "课表尚未加载，打开课表后可查看或刷新。" to emptyList()
    val start = if (query == CourseQuery.Tomorrow || query == CourseQuery.TomorrowFirst) today.plusDays(1) else today
    val dates = if (query == CourseQuery.Next) (0L..7L).map(start::plusDays) else listOf(start)
    val nowMinute = Instant.ofEpochMilli(nowMillis).atZone(campusZone).toLocalTime().toSecondOfDay() / 60
    for (date in dates) {
        val week = teachingWeekOn(timetable, date, today)
            ?: return "课表缺少可核对的教学周，暂时无法确认课程安排。" to emptyList()
        if (week <= 0) continue
        val courses = timetable.courses
            .filter { it.day == date.dayOfWeek.value && (it.weeks.isEmpty() || week in it.weeks) }
            .sortedBy(CampusCourse::startSection)
        if (query == CourseQuery.Next && date == today && courses.any { courseStartMinutes(it) == null }) {
            return "今天有课程缺少上课时间，请打开课表确认下一节课。" to emptyList()
        }
        val upcoming = if (query == CourseQuery.Next && date == today) courses.filter {
            (courseStartMinutes(it) ?: -1) > nowMinute
        } else courses
        if (upcoming.isEmpty()) continue
        val limit = if (query == CourseQuery.Next || query == CourseQuery.TomorrowFirst) 1 else 8
        val rows = upcoming.take(limit).map {
            listOf(date.toString(), "第 $week 周", it.timeRange.take(28), it.courseName.take(60), it.location.take(48))
                .filter(String::isNotBlank).joinToString(" · ")
        }
        val title = when (query) {
            CourseQuery.Next -> "课表中的下一节课"
            CourseQuery.TomorrowFirst -> "明天的第一节课"
            else -> "$start 共 " + upcoming.size + " 节课"
        }
        return title to rows
    }
    val summary = if (query == CourseQuery.Next) "截至 " + dates.last() + "，这份课表没有后续课程。"
        else "$start 的课表没有课程安排。"
    return summary to emptyList()
}

private fun teachingWeekOn(timetable: CampusTimetable, date: LocalDate, today: LocalDate): Int? {
    val calendar = timetable.schoolCalendar
    val start = calendar?.termStartDate?.let(::parseDate)
    val end = calendar?.termEndDate?.let(::parseDate)
    if (start != null && date < start || end != null && date > end) return 0

    val generatedDay = timetable.generatedAt?.let { timestamp ->
        runCatching { Instant.parse(timestamp).atZone(campusZone).toLocalDate() }.getOrNull()
            ?: parseDate(timestamp.take(10))
    }
    if (calendar?.isHoliday == true && date == (generatedDay ?: today)) return 0
    val week = if (start != null) {
        1 + ChronoUnit.WEEKS.between(monday(start), monday(date)).toInt()
    } else {
        val currentWeek = timetable.currentTeachingWeek() ?: return null
        currentWeek + ChronoUnit.WEEKS.between(monday(generatedDay ?: today), monday(date)).toInt()
    }
    return if (week <= 0 || calendar?.teachingWeeks?.let { week > it } == true) 0 else week
}

private fun monday(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())

private fun parseDate(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()

private fun courseStartMinutes(course: CampusCourse): Int? =
    DateTimeUtils.parseTimeMinutes(course.timeRange.split('-', '–', '—', '~', '～', '至', limit = 2).first().trim())
