package cn.pxyb.mycontrol.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 个人数据备份（换机迁移用）：导出/导入当前账号的待办、提醒偏好与快捷场景。
 *
 * 账本由云端与记账工具页独立备份，这里不包含，避免覆盖云端账本 revision。
 * 文件为明文 JSON，导出后由用户自行保管，界面需提示其中包含待办与偏好。
 */
internal object PersonalDataBackup {
    const val FORMAT = "mycontrol-personal-backup"
    const val VERSION = 1
    const val MAX_BYTES = 4 * 1024 * 1024

    internal data class Document(
        val account: String,
        val exportedAt: Long,
        val todoTasks: List<TodoTask>,
        val alertPreferences: AlertPreferences?,
        val quickScene: QuickScenePreference?,
    )

    fun export(context: Context, account: String): String {
        val store = PersonalWorkspaceStore(context).apply { setAccount(account) }
        val snapshot = store.readTodoSnapshot()
        val preferences = store.readAlertPreferences()
        val scene = store.readQuickScene()
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("account", account)
            .put(
                "todos",
                JSONObject()
                    .put("revision", snapshot.revision)
                    .put("tasks", JSONArray().apply { snapshot.tasks.forEach { put(it.toJson()) } }),
            )
            .put("alertPreferences", preferences.toBackupJson())
            .apply {
                scene?.let {
                    put("quickScene", JSONObject().put("sceneId", it.sceneId).put("sceneName", it.sceneName))
                }
            }
        return root.toString(2)
    }

    fun parse(raw: String): Document {
        require(raw.length <= MAX_BYTES) { "备份文件过大，无法导入。" }
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw IllegalArgumentException("备份文件不是有效的 JSON。")
        require(root.optString("format") == FORMAT) { "这不是 MY Control 的个人数据备份文件。" }
        require(root.optInt("version") == VERSION) { "备份文件版本不受支持。" }
        val tasks = ArrayList<TodoTask>()
        root.optJSONObject("todos")?.optJSONArray("tasks")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                item.toTodoTask()?.let(tasks::add)
            }
        }
        val scene = root.optJSONObject("quickScene")?.let { item ->
            val id = item.optString("sceneId").trim()
            if (id.isBlank()) null else QuickScenePreference(id, item.optString("sceneName"))
        }
        return Document(
            account = root.optString("account"),
            exportedAt = root.optLong("exportedAt"),
            todoTasks = tasks,
            alertPreferences = root.optJSONObject("alertPreferences")?.toAlertPreferences(),
            quickScene = scene,
        )
    }

    fun applyPreferences(context: Context, account: String, document: Document) {
        val store = PersonalWorkspaceStore(context).apply { setAccount(account) }
        document.alertPreferences?.let(store::writeAlertPreferences)
    }

    private fun AlertPreferences.toBackupJson(): JSONObject = JSONObject()
        .put("quietHoursEnabled", quietHoursEnabled)
        .put("quietStartHour", quietStartHour)
        .put("quietEndHour", quietEndHour)
        .put("dailyBriefEnabled", dailyBriefEnabled)
        .put("morningBriefHour", morningBriefHour)
        .put("eveningBriefHour", eveningBriefHour)
        .put("classFocusEnabled", classFocusEnabled)
        .put("severityFilter", severityFilter)
        .put("incidentAlerts", incidentAlerts)
        .put("iotAlerts", iotAlerts)
        .put("campusAlerts", campusAlerts)
        .put("backupAlerts", backupAlerts)
        .put("courseReminderMinutes", courseReminderMinutes)

    private fun JSONObject.toAlertPreferences(): AlertPreferences = AlertPreferences(
        quietHoursEnabled = optBoolean("quietHoursEnabled", false),
        quietStartHour = optInt("quietStartHour", 22).coerceIn(0, 23),
        quietEndHour = optInt("quietEndHour", 7).coerceIn(0, 23),
        dailyBriefEnabled = optBoolean("dailyBriefEnabled", true),
        morningBriefHour = optInt("morningBriefHour", 7).coerceIn(0, 23),
        eveningBriefHour = optInt("eveningBriefHour", 21).coerceIn(0, 23),
        classFocusEnabled = optBoolean("classFocusEnabled", false),
        severityFilter = optString("severityFilter", "all").ifBlank { "all" },
        incidentAlerts = optBoolean("incidentAlerts", true),
        iotAlerts = optBoolean("iotAlerts", true),
        campusAlerts = optBoolean("campusAlerts", true),
        backupAlerts = optBoolean("backupAlerts", true),
        courseReminderMinutes = normalizeCourseReminderMinutes(
            optInt("courseReminderMinutes", COURSE_REMINDER_DEFAULT_MINUTES),
        ),
    )
}
