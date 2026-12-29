package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.data.AppAlertRecord
import cn.pxyb.mycontrol.data.BackupQuality
import cn.pxyb.mycontrol.data.CampusCourse
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.data.IncidentInfo
import cn.pxyb.mycontrol.data.ResourceExpiry
import cn.pxyb.mycontrol.data.TodoSnapshot
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import java.time.LocalDate
import cn.pxyb.mycontrol.data.DailyNews
import cn.pxyb.mycontrol.ui.feature.overview.WorkspaceDataUiState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 助手上下文是「助手知不知道自己该知道什么」的唯一来源，字段漏了就是一次答非所问。
 * 校验问题只携带相应的业务数据，且缺失与空列表语义保持一致。
 */
class AssistantChatContextTest {
    private val today = LocalDate.of(2026, 11, 2)
    private val nowMillis = 1_761_000_000_000L

    @Test
    fun `empty state only carries the envelope`() {
        val context = buildAssistantChatContext("你好", AppUiState(), CampusDataUiState(), today, nowMillis, operations = OperationsDataUiState(), personal = PersonalWorkspaceUiState()).data

        assertEquals("2026-11-02", context.getString("date"))
        assertEquals(nowMillis, context.getLong("generatedAt"))
        val snapshot = context.getJSONObject("snapshot")
        assertEquals("周一", snapshot.getString("weekday"))
        assertEquals(0, snapshot.getInt("pendingTodoCount"))
        assertEquals(0, snapshot.getInt("unreadAlertCount"))
        assertFalse(context.has("unreadAlertCount"))
        assertFalse(context.has("pendingTodos"))
        assertFalse(context.has("timetable"))
        assertFalse(context.has("incidents"))
        assertFalse(context.has("backupRpoState"))
    }

    @Test
    fun `timetable and incident summaries keep the agreed formatting`() {
        val operations = OperationsDataUiState(
            incidents = listOf(
                incident("数据库连接异常", "critical"),
                incident("证书 30 天后到期", "warning"),
                incident("已恢复的旧问题", "critical", status = "resolved"),
            ),
        )
        val campus = CampusDataUiState(
            timetable = CampusTimetable(
                currentCalendarText = "第2教学周",
                courses = listOf(
                    course("高等数学", "10:00-11:40", dayName = "周一", location = "教三 201"),
                    course("大学物理", "14:00-15:40", dayName = "周一", location = "教一 105"),
                    course("不在本周的课", "08:00-09:40", dayName = "周一", location = "教一 101").copy(weeks = listOf(3)),
                ),
            ),
        )

        val context = buildAssistantChatContext("今天的课表和运维事件", AppUiState(), campus, today, nowMillis, operations = operations, personal = PersonalWorkspaceUiState()).data
        val courses = context.getJSONObject("timetable").getJSONArray("courses")

        assertEquals(2, courses.length())
        assertEquals("2026-11-02 · 第 2 周 · 10:00-11:40 · 高等数学 · 教三 201", courses.getString(0))
        assertEquals("2026-11-02 · 第 2 周 · 14:00-15:40 · 大学物理 · 教一 105", courses.getString(1))
        // 已解决的问题不该进上下文，否则助手会把历史问题当成当前故障。
        assertEquals("critical 数据库连接异常；warning 证书 30 天后到期", context.getString("incidents"))
    }

    @Test
    fun `unread count skips read and snoozed alerts but the list keeps unread ones`() {
        val personal = PersonalWorkspaceUiState(
            alerts = listOf(
                alert("备份延迟", read = false),
                alert("磁盘接近上限", read = false),
                alert("已读提醒", read = true),
                alert("稍后提醒", read = false, snoozedUntil = nowMillis + 3_600_000L),
            ),
        )

        val reply = buildAssistantChatContext("汇总未读告警", AppUiState(), CampusDataUiState(), today, nowMillis, operations = OperationsDataUiState(), personal = personal)
        val context = reply.data

        assertEquals("当前有 2 条未读通知（不含稍后提醒）。", reply.directReply)
        assertEquals("notifications", reply.sources.single().destination)
        assertEquals(2, context.getInt("unreadAlertCount"))
        assertEquals("备份延迟；磁盘接近上限", context.getString("recentAlerts"))
    }

    @Test
    fun `pending todo count covers every task while the detail list is capped`() {
        val tasks = (1..10).map { TodoTask("todo-$it", "待办 $it") } + TodoTask("todo-done", "已完成", completed = true)
        val personal = PersonalWorkspaceUiState(todoSnapshot = TodoSnapshot(tasks))

        val reply = buildAssistantChatContext("还有哪些待办？", AppUiState(), CampusDataUiState(), today, nowMillis, operations = OperationsDataUiState(), personal = personal)
        val context = reply.data

        assertEquals("有 10 项未完成待办。", reply.directReply)
        assertEquals("todos", reply.sources.single().destination)
        // 计数要覆盖全部未完成项，明细只带 8 条，避免把 prompt 撑爆。
        assertEquals(10, context.getInt("pendingTodoCount"))
        val detail = context.getString("pendingTodos")
        assertEquals(8, detail.split("；").size)
        assertTrue(detail.startsWith("待办 1；待办 2"))
        assertFalse(detail.contains("已完成"))
    }

    @Test
    fun `backup health and expiring resources are always reported`() {
        val operations = OperationsDataUiState(
            backup = BackupQuality(
                latestName = "db-20261102.sql.gz",
                latestAt = null,
                ageHours = 3.5,
                rpoHours = 24,
                rpoState = "healthy",
                validBackups = 7,
                offsiteConfigured = true,
                offsiteHealthy = true,
                canBackup = true,
                checkedAt = null,
            ),
        )
        val campus = CampusDataUiState(
            resourceExpiries = listOf(
                ResourceExpiry(id = "r1", type = "云服务", name = "云主机", expiresAt = "2026-11-30", advanceNoticeDays = 7),
            ),
        )

        val context = buildAssistantChatContext("备份和资源到期情况", AppUiState(), campus, today, nowMillis, operations = operations, personal = PersonalWorkspaceUiState()).data

        assertEquals("3.5", context.getString("backupAgeHours"))
        assertEquals("healthy", context.getString("backupRpoState"))
        assertEquals(7, context.getInt("backupValidCount"))
        assertEquals("云服务 云主机 于 2026-11-30 到期", context.getString("resourceExpiries"))
    }

    @Test
    fun `missing backup age is reported as unknown instead of an empty string`() {
        val operations = OperationsDataUiState(
            backup = BackupQuality(
                latestName = null,
                latestAt = null,
                ageHours = null,
                rpoHours = 24,
                rpoState = "unknown",
                validBackups = 0,
                offsiteConfigured = false,
                offsiteHealthy = null,
                canBackup = false,
                checkedAt = null,
            ),
        )

        val context: JSONObject = buildAssistantChatContext("备份状态", AppUiState(), CampusDataUiState(), today, nowMillis, operations = operations, personal = PersonalWorkspaceUiState()).data

        assertEquals("未知", context.getString("backupAgeHours"))
    }


    @Test
    fun `always carries a lightweight snapshot with time counts and due todos`() {
        val due = nowMillis + 3_600_000L
        val personal = PersonalWorkspaceUiState(
            todoSnapshot = TodoSnapshot(listOf(TodoTask("t1", "交实验报告", dueAt = due))),
            alerts = listOf(alert("备份延迟", read = false)),
        )
        val operations = OperationsDataUiState(
            incidents = listOf(incident("证书即将到期", "warning")),
        )

        val snapshot = buildAssistantChatContext(
            "随便聊聊", AppUiState(), CampusDataUiState(), today, nowMillis,
            operations = operations, personal = personal,
        ).data.getJSONObject("snapshot")

        assertEquals(1, snapshot.getInt("pendingTodoCount"))
        assertEquals(1, snapshot.getInt("unreadAlertCount"))
        assertEquals(1, snapshot.getInt("activeIncidentCount"))
        assertTrue(snapshot.getString("dueSoonTodos").contains("交实验报告"))
        assertTrue(snapshot.has("localTime"))
    }

    @Test
    fun `daily news is included when asked and missing data is marked loaded false`() {
        val workspace = WorkspaceDataUiState(
            dailyNews = DailyNews(news = listOf("今日要闻一", "今日要闻二"), tip = "带伞", date = "2026-11-02"),
        )

        val context = buildAssistantChatContext(
            "今天有什么新闻", AppUiState(), CampusDataUiState(), today, nowMillis,
            operations = OperationsDataUiState(), personal = PersonalWorkspaceUiState(), workspace = workspace,
        )
        assertEquals("今日要闻一；今日要闻二", context.data.getString("dailyNews"))
        assertEquals("带伞", context.data.getString("dailyNewsTip"))
        assertEquals("每日资讯", context.sources.last().title)

        val missing = buildAssistantChatContext(
            "今天有什么新闻", AppUiState(), CampusDataUiState(), today, nowMillis,
            operations = OperationsDataUiState(), personal = PersonalWorkspaceUiState(), workspace = WorkspaceDataUiState(),
        )
        assertEquals("暂无数据", missing.data.getString("dailyNewsStatus"))
        assertFalse(missing.data.has("dailyNews"))
    }

    @Test
    fun `next course summary is included in the snapshot when timetable is loaded`() {
        val campus = CampusDataUiState(
            timetable = CampusTimetable(
                currentCalendarText = "第2教学周",
                courses = listOf(course("大学物理", "14:00-15:40", dayName = "周一", location = "教一 105")),
            ),
        )
        val morningMillis = today.atTime(8, 0).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
        val context = buildAssistantChatContext(
            "下一节课在哪", AppUiState(), campus, today, morningMillis,
            operations = OperationsDataUiState(), personal = PersonalWorkspaceUiState(),
        )
        val snapshot = context.data.getJSONObject("snapshot")
        assertEquals(2, snapshot.getInt("teachingWeek"))
        assertTrue(snapshot.getString("nextCourse").contains("大学物理"))
    }

    private fun course(name: String, timeRange: String, dayName: String, location: String) = CampusCourse(
        id = name,
        courseCode = name,
        courseName = name,
        teacher = "老师",
        weekText = "1-16",
        weeks = (1..16).toList(),
        day = 1,
        dayName = dayName,
        sectionText = "1-2",
        startSection = 1,
        endSection = 2,
        timeRange = timeRange,
        location = location,
    )

    private fun incident(title: String, severity: String, status: String = "open") = IncidentInfo(
        id = title,
        title = title,
        description = "",
        severity = severity,
        status = status,
        source = "test",
        serviceId = null,
        openedAt = null,
        updatedAt = null,
    )

    private fun alert(title: String, read: Boolean, snoozedUntil: Long? = null) = AppAlertRecord(
        id = title,
        type = "backup",
        sourceId = title,
        title = title,
        body = "",
        createdAt = 0L,
        read = read,
        snoozedUntil = snoozedUntil,
    )
}
