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
class PersonalWorkspaceStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val codec = EncryptedPreferenceCodec(preferences, KEY_ALIAS)
    @Volatile private var accountScope: String? = null

    fun setAccount(username: String?) {
        accountScope = accountStorageScope(username)
    }

    fun readReservationDirectory(): CampusReservationDirectory? = synchronized(storeLock) {
        scopedKey(KEY_RESERVATION_DIRECTORY)
            ?.let(codec::read)
            ?.let(::parseObject)
            ?.let { json ->
                CampusReservationDirectory(
                    spaces = json.optJSONArray("spaces").objects().mapNotNull { room ->
                        val id = room.optInt("id")
                        val name = room.optString("name")
                        if (id > 0 && name.isNotBlank()) room.toCampusReservationSpace() else null
                    },
                    savedAtMillis = json.optLong("savedAtMillis"),
                )
            }
    }

    fun writeReservationDirectory(spaces: List<CampusReservationSpace>) = synchronized(storeLock) {
        if (spaces.isEmpty()) return@synchronized
        val key = scopedKey(KEY_RESERVATION_DIRECTORY) ?: return@synchronized
        val json = JSONObject()
            .put("savedAtMillis", System.currentTimeMillis())
            .put("spaces", JSONArray().apply {
                spaces.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("bookingPolicy", it.bookingPolicy?.toJson())) }
            })
        codec.write(key, json.toString())
    }

    fun readReservationDrafts(): List<CampusAutoReservationTask> = synchronized(storeLock) {
        scopedKey(KEY_RESERVATION_DRAFTS)
            ?.let(codec::read)
            ?.let(::parseArray)
            .objects()
            .map { json ->
                json.toCampusAutoReservationTask().copy(
                    enabled = false,
                    isLocalDraft = true,
                    status = "draft",
                    statusText = "待选房草稿",
                )
            }
    }

    fun writeReservationDrafts(drafts: List<CampusAutoReservationTask>) = synchronized(storeLock) {
        val key = scopedKey(KEY_RESERVATION_DRAFTS) ?: return@synchronized
        codec.write(key, JSONArray().apply {
            drafts.forEach { put(it.copy(enabled = false).toJson().put("id", it.id)) }
        }.toString())
    }

    fun readTodoSnapshot(): TodoSnapshot = synchronized(storeLock) {
        scopedKey(KEY_TODOS)?.let { key -> codec.read(key) }
            ?.let(::parseObject)
            ?.toTodoSnapshot()
            ?: TodoSnapshot()
    }

    fun writeTodoSnapshot(snapshot: TodoSnapshot) = synchronized(storeLock) {
        scopedKey(KEY_TODOS)?.let { key -> codec.write(key, snapshot.toJson().toString()) }
        Unit
    }

    fun readPendingTodoMutations(): List<TodoMutation> = synchronized(storeLock) {
        scopedKey(KEY_TODO_QUEUE)?.let { key -> codec.read(key) }
            ?.let(::parseArray)
            .objects()
            .mapNotNull(JSONObject::toTodoMutation)
    }

    fun commitTodoChanges(snapshot: TodoSnapshot, pending: List<TodoMutation>) = synchronized(storeLock) {
        val snapshotKey = scopedKey(KEY_TODOS)
        val queueKey = scopedKey(KEY_TODO_QUEUE)
        check(snapshotKey != null && queueKey != null) { "当前账号不可用，无法保存待办。" }
        val queue = JSONArray().apply { pending.forEach { put(it.toJson()) } }
        check(codec.commit(mapOf(snapshotKey to snapshot.toJson().toString(), queueKey to queue.toString()))) {
            "待办变更未能写入本机，请检查可用存储空间后重试。"
        }
    }

    fun readAlerts(): List<AppAlertRecord> = synchronized(storeLock) {
        val raw = scopedKey(KEY_ALERTS)?.let { key -> codec.read(key) }
            ?.let(::parseArray)
            .objects()
            .mapNotNull(JSONObject::toAlertRecord)
            .sortedByDescending(AppAlertRecord::createdAt)
            .orEmpty()
        val cleaned = raw.filter { it.type != "task" }
        if (cleaned.size != raw.size) {
            writeAlerts(cleaned)
        }
        cleaned
    }

    fun writeAlerts(alerts: List<AppAlertRecord>) = synchronized(storeLock) {
        scopedKey(KEY_ALERTS)?.let { key ->
            codec.write(key, JSONArray().apply { alerts.sortedByDescending(AppAlertRecord::createdAt).take(MAX_ALERTS).forEach { put(it.toJson()) } }.toString())
        }
        Unit
    }

    fun appendAlerts(alerts: List<AppAlertRecord>) = synchronized(storeLock) {
        if (alerts.isEmpty()) return@synchronized
        val existing = readAlerts().associateBy(AppAlertRecord::id).toMutableMap()
        alerts.forEach { existing[it.id] = it }
        writeAlerts(existing.values.toList())
    }

    fun readAlertPreferences(): AlertPreferences = synchronized(storeLock) {
        AlertPreferences(
            remoteEnabled = scopedKey(KEY_REMOTE_ENABLED)?.let { preferences.getBoolean(it, true) } ?: true,
            quietHoursEnabled = scopedKey(KEY_QUIET_ENABLED)?.let { preferences.getBoolean(it, false) } ?: false,
            quietStartHour = scopedKey(KEY_QUIET_START)?.let { preferences.getInt(it, 22) }?.coerceIn(0, 23) ?: 22,
            quietEndHour = scopedKey(KEY_QUIET_END)?.let { preferences.getInt(it, 7) }?.coerceIn(0, 23) ?: 7,
            dailyBriefEnabled = scopedKey(KEY_DAILY_BRIEF_ENABLED)?.let { preferences.getBoolean(it, true) } ?: true,
            morningBriefHour = scopedKey(KEY_MORNING_BRIEF_HOUR)?.let { preferences.getInt(it, 7) }?.coerceIn(0, 23) ?: 7,
            eveningBriefHour = scopedKey(KEY_EVENING_BRIEF_HOUR)?.let { preferences.getInt(it, 21) }?.coerceIn(0, 23) ?: 21,
            classFocusEnabled = scopedKey(KEY_CLASS_FOCUS_ENABLED)?.let { preferences.getBoolean(it, false) } ?: false,
            severityFilter = scopedKey(KEY_SEVERITY_FILTER)?.let { preferences.getString(it, "all") } ?: "all",
            incidentAlerts = scopedKey(KEY_INCIDENT_ALERTS)?.let { preferences.getBoolean(it, true) } ?: true,
            iotAlerts = scopedKey(KEY_IOT_ALERTS)?.let { preferences.getBoolean(it, true) } ?: true,
            campusAlerts = scopedKey(KEY_CAMPUS_ALERTS)?.let { preferences.getBoolean(it, true) } ?: true,
            backupAlerts = scopedKey(KEY_BACKUP_ALERTS)?.let { preferences.getBoolean(it, true) } ?: true,
            courseReminderMinutes = normalizeCourseReminderMinutes(
                scopedKey(KEY_COURSE_REMINDER_MINUTES)?.let { preferences.getInt(it, COURSE_REMINDER_DEFAULT_MINUTES) }
                    ?: COURSE_REMINDER_DEFAULT_MINUTES,
            ),
        )
    }

    fun writeAlertPreferences(value: AlertPreferences) = synchronized(storeLock) {
        val scope = accountScope ?: return@synchronized
        preferences.edit()
            .putBoolean("account_${scope}_$KEY_REMOTE_ENABLED", value.remoteEnabled)
            .putBoolean("account_${scope}_$KEY_QUIET_ENABLED", value.quietHoursEnabled)
            .putInt("account_${scope}_$KEY_QUIET_START", value.quietStartHour.coerceIn(0, 23))
            .putInt("account_${scope}_$KEY_QUIET_END", value.quietEndHour.coerceIn(0, 23))
            .putBoolean("account_${scope}_$KEY_DAILY_BRIEF_ENABLED", value.dailyBriefEnabled)
            .putInt("account_${scope}_$KEY_MORNING_BRIEF_HOUR", value.morningBriefHour.coerceIn(0, 23))
            .putInt("account_${scope}_$KEY_EVENING_BRIEF_HOUR", value.eveningBriefHour.coerceIn(0, 23))
            .putBoolean("account_${scope}_$KEY_CLASS_FOCUS_ENABLED", value.classFocusEnabled)
            .putString("account_${scope}_$KEY_SEVERITY_FILTER", value.severityFilter)
            .putBoolean("account_${scope}_$KEY_INCIDENT_ALERTS", value.incidentAlerts)
            .putBoolean("account_${scope}_$KEY_IOT_ALERTS", value.iotAlerts)
            .putBoolean("account_${scope}_$KEY_CAMPUS_ALERTS", value.campusAlerts)
            .putBoolean("account_${scope}_$KEY_BACKUP_ALERTS", value.backupAlerts)
            .putInt("account_${scope}_$KEY_COURSE_REMINDER_MINUTES", normalizeCourseReminderMinutes(value.courseReminderMinutes))
            .apply()
    }

    fun readAssistantSnapshot(): PersonalAssistantSnapshot? = synchronized(storeLock) {
        scopedKey(KEY_ASSISTANT_SNAPSHOT)
            ?.let(codec::read)
            ?.let(::parseObject)
            ?.toAssistantSnapshot()
    }

    fun writeAssistantSnapshot(snapshot: PersonalAssistantSnapshot) = synchronized(storeLock) {
        scopedKey(KEY_ASSISTANT_SNAPSHOT)?.let { key -> codec.write(key, snapshot.toJson().toString()) }
        Unit
    }

    fun readNotificationMutations(): List<NotificationMutation> = synchronized(storeLock) {
        scopedKey(KEY_NOTIFICATION_QUEUE)
            ?.let(codec::read)
            ?.let(::parseArray)
            .objects()
            .mapNotNull(JSONObject::toNotificationMutation)
    }

    fun writeNotificationMutations(mutations: List<NotificationMutation>) = synchronized(storeLock) {
        scopedKey(KEY_NOTIFICATION_QUEUE)?.let { key ->
            codec.write(
                key,
                JSONArray().apply { mutations.takeLast(MAX_PENDING_MUTATIONS).forEach { put(it.toJson()) } }.toString(),
            )
        }
        Unit
    }

    fun readQuickScene(): QuickScenePreference? = synchronized(storeLock) {
        scopedKey(KEY_QUICK_SCENE)
            ?.let(codec::read)
            ?.let(::parseObject)
            ?.let { json ->
                val id = json.optString("sceneId").trim()
                val name = json.optString("sceneName").trim()
                if (id.isBlank() || name.isBlank()) null else QuickScenePreference(id, name)
            }
    }

    fun writeQuickScene(value: QuickScenePreference?) = synchronized(storeLock) {
        val key = scopedKey(KEY_QUICK_SCENE) ?: return@synchronized
        if (value == null) {
            preferences.edit().remove(key).apply()
        } else {
            codec.write(key, JSONObject().put("sceneId", value.sceneId).put("sceneName", value.sceneName).toString())
        }
    }

    fun sizeInBytes(): Long = synchronized(storeLock) {
        val scope = accountScope ?: return@synchronized 0L
        val prefix = "account_${scope}_"
        preferences.all.entries
            .filter { it.key.startsWith(prefix) }
            .sumOf { (_, value) ->
                when (value) {
                    is String -> value.toByteArray(Charsets.UTF_8).size.toLong()
                    is Int -> 4L
                    is Long -> 8L
                    is Boolean -> 1L
                    else -> 16L
                }
            }
    }

    fun clearAccountData(preservePendingTodos: Boolean = false) = synchronized(storeLock) {
        val scope = accountScope ?: return@synchronized
        val prefix = "account_${scope}_"
        // 未同步的待办和预约草稿仍属于原账号，重新登录前不能当作可丢弃缓存删除。
        val retainedKeys = if (preservePendingTodos) {
            buildSet {
                add("$prefix$KEY_RESERVATION_DRAFTS")
                if (readPendingTodoMutations().isNotEmpty()) {
                    add("$prefix$KEY_TODOS")
                    add("$prefix$KEY_TODO_QUEUE")
                }
            }
        } else {
            emptySet()
        }
        preferences.edit().apply {
            preferences.all.keys.filter { it.startsWith(prefix) && it !in retainedKeys }.forEach(::remove)
        }.apply()
    }

    private fun scopedKey(base: String): String? = accountScope?.let { "account_${it}_$base" }

    private companion object {
        val storeLock = Any()
        const val PREFERENCES_NAME = "personal_workspace"
        const val KEY_ALIAS = "my_control_personal_workspace_v1"
        const val KEY_TODOS = "todos"
        const val KEY_TODO_QUEUE = "todo_queue"
        const val KEY_ALERTS = "alerts"
        const val KEY_REMOTE_ENABLED = "remote_enabled"
        const val KEY_QUIET_ENABLED = "quiet_enabled"
        const val KEY_QUIET_START = "quiet_start"
        const val KEY_QUIET_END = "quiet_end"
        const val KEY_DAILY_BRIEF_ENABLED = "daily_brief_enabled"
        const val KEY_MORNING_BRIEF_HOUR = "morning_brief_hour"
        const val KEY_EVENING_BRIEF_HOUR = "evening_brief_hour"
        const val KEY_CLASS_FOCUS_ENABLED = "class_focus_enabled"
        const val KEY_SEVERITY_FILTER = "severity_filter"
        const val KEY_INCIDENT_ALERTS = "incident_alerts"
        const val KEY_IOT_ALERTS = "iot_alerts"
        const val KEY_CAMPUS_ALERTS = "campus_alerts"
        const val KEY_BACKUP_ALERTS = "backup_alerts"
        const val KEY_COURSE_REMINDER_MINUTES = "course_reminder_minutes"
        const val KEY_ASSISTANT_SNAPSHOT = "assistant_snapshot"
        const val KEY_NOTIFICATION_QUEUE = "notification_queue"
        const val KEY_QUICK_SCENE = "quick_scene"
        const val KEY_RESERVATION_DIRECTORY = "reservation_directory"
        const val KEY_RESERVATION_DRAFTS = "reservation_drafts"
        const val MAX_PENDING_MUTATIONS = 100
        const val MAX_ALERTS = 200
    }
}

fun newTodoTask(title: String): TodoTask = TodoTask(
    id = UUID.randomUUID().toString(),
    title = title.trim(),
)

internal fun TodoTask.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("completed", completed)
    .put("dueAt", dueAt ?: JSONObject.NULL)
    .put("priority", priority)
    .put("recurrence", recurrence)
    .put("courseRef", courseRef?.let { JSONObject().put("id", it.id).put("name", it.name) } ?: JSONObject.NULL)
    .put("reminderAt", reminderAt ?: JSONObject.NULL)
    .put("reminderStatus", reminderStatus)
    .put("remindedAt", remindedAt ?: JSONObject.NULL)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)

internal fun TodoMutation.toJson(): JSONObject = JSONObject().put("type", type).apply {
    task?.let { put("task", it.toJson()) }
    id?.let { put("id", it) }
}

private fun TodoSnapshot.toJson(): JSONObject = JSONObject()
    .put("revision", revision)
    .put("tasks", JSONArray().apply { tasks.forEach { put(it.toJson()) } })

private fun AppAlertRecord.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("type", type)
    .put("sourceId", sourceId)
    .put("title", title)
    .put("body", body)
    .put("createdAt", createdAt)
    .put("read", read)
    .put("snoozedUntil", snoozedUntil ?: JSONObject.NULL)
    .put("origin", origin)
    .put("priority", priority)
    .put("contentKind", contentKind)
    .put("contentBlocks", JSONArray().apply { contentBlocks.forEach { put(it.toJson()) } })
    .put("actions", JSONArray().apply { actions.forEach { put(it.toJson()) } })

private fun PersonalAssistantSnapshot.toJson(): JSONObject = JSONObject()
    .put("nextAction", JSONObject()
        .put("id", nextAction.id)
        .put("title", nextAction.title)
        .put("detail", nextAction.detail)
        .put("destination", nextAction.destination.name)
        .put("priority", nextAction.priority.name))
    .put("morningBrief", morningBrief)
    .put("eveningBrief", eveningBrief)
    .put("classFocusUntilMillis", classFocusUntilMillis ?: JSONObject.NULL)
    .put("generatedAtMillis", generatedAtMillis)

private fun NotificationMutation.toJson(): JSONObject = JSONObject()
    .put("type", type.name)
    .put("alertId", alertId)
    .put("snoozedUntilMillis", snoozedUntilMillis ?: JSONObject.NULL)

internal fun JSONObject.toTodoTask(): TodoTask? {
    val id = optString("id").trim()
    val title = optString("title").trim()
    if (id.isBlank() || title.isBlank()) return null
    val course = optJSONObject("courseRef")?.let {
        TodoCourseRef(it.optString("id"), it.optString("name")).takeIf { ref -> ref.id.isNotBlank() || ref.name.isNotBlank() }
    }
    return TodoTask(
        id = id,
        title = title,
        completed = optBoolean("completed"),
        dueAt = nullableLong("dueAt"),
        priority = optString("priority", "normal"),
        recurrence = optString("recurrence", "none"),
        courseRef = course,
        reminderAt = nullableLong("reminderAt"),
        reminderStatus = optString("reminderStatus", "pending"),
        remindedAt = nullableLong("remindedAt"),
        createdAt = optLong("createdAt", System.currentTimeMillis()),
        updatedAt = optLong("updatedAt", System.currentTimeMillis()),
    )
}

private fun JSONObject.toTodoSnapshot(): TodoSnapshot = TodoSnapshot(
    tasks = optJSONArray("tasks").objects().mapNotNull(JSONObject::toTodoTask),
    revision = optInt("revision", 0).coerceAtLeast(0),
)

private fun JSONObject.toTodoMutation(): TodoMutation? {
    val type = optString("type")
    return when (type) {
        "upsert" -> optJSONObject("task")?.toTodoTask()?.let { TodoMutation(type, task = it) }
        "delete" -> optString("id").takeIf(String::isNotBlank)?.let { TodoMutation(type, id = it) }
        else -> null
    }
}

private fun JSONObject.toAlertRecord(): AppAlertRecord? {
    val id = optString("id")
    if (id.isBlank()) return null
    return AppAlertRecord(
        id = id,
        type = optString("type", "system"),
        sourceId = optString("sourceId"),
        title = optString("title"),
        body = optString("body"),
        createdAt = optLong("createdAt"),
        read = optBoolean("read"),
        snoozedUntil = nullableLong("snoozedUntil"),
        origin = optString("origin", "local"),
        priority = optString("priority", "normal"),
        contentKind = optString("contentKind", "text"),
        contentBlocks = optJSONArray("contentBlocks").objects().mapNotNull(JSONObject::toAppNotificationBlock),
        actions = optJSONArray("actions").objects().mapNotNull(JSONObject::toAppNotificationAction),
    )
}

private fun AppNotificationBlock.toJson(): JSONObject = JSONObject()
    .put("type", type)
    .put("text", text)
    .put("markdown", markdown)
    .put("items", JSONArray().apply { items.forEach { put(JSONObject().put("key", it.key).put("value", it.value)) } })
    .put("listItems", JSONArray().apply { listItems.forEach { put(JSONObject().put("title", it.title).put("description", it.description)) } })
    .put("url", url)
    .put("alt", alt)
    .put("value", value ?: JSONObject.NULL)
    .put("label", label)
    .put("fileName", fileName)
    .put("mediaType", mediaType)

private fun AppNotificationAction.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("label", label)
    .put("deepLink", deepLink)

private fun JSONObject.toAppNotificationBlock(): AppNotificationBlock? {
    val type = optString("type").takeIf(String::isNotBlank) ?: return null
    val items = optJSONArray("items").objects().mapNotNull { item ->
        val key = item.optString("key").trim()
        if (key.isBlank()) null else AppNotificationKeyValue(key, item.optString("value"))
    }
    val listItems = optJSONArray("listItems").objects().mapNotNull { item ->
        val title = item.optString("title").trim()
        if (title.isBlank()) null else AppNotificationListItem(title, item.optString("description"))
    }
    return AppNotificationBlock(
        type = type,
        text = optString("text"),
        markdown = optString("markdown"),
        items = items,
        listItems = listItems,
        url = optString("url"),
        alt = optString("alt"),
        value = if (has("value") && !isNull("value")) optInt("value") else null,
        label = optString("label"),
        fileName = optString("fileName"),
        mediaType = optString("mediaType"),
    )
}

private fun JSONObject.toAppNotificationAction(): AppNotificationAction? {
    val id = optString("id").trim()
    val label = optString("label").trim()
    val deepLink = optString("deepLink").trim()
    return if (id.isBlank() || label.isBlank() || deepLink.isBlank()) null else AppNotificationAction(id, label, deepLink)
}

private fun JSONObject.toAssistantSnapshot(): PersonalAssistantSnapshot? {
    val action = optJSONObject("nextAction") ?: return null
    val id = action.optString("id").trim()
    val title = action.optString("title").trim()
    if (id.isBlank() || title.isBlank()) return null
    val destination = runCatching { AssistantDestination.valueOf(action.optString("destination")) }.getOrNull() ?: return null
    val priority = runCatching { AssistantPriority.valueOf(action.optString("priority")) }.getOrDefault(AssistantPriority.Normal)
    return PersonalAssistantSnapshot(
        nextAction = AssistantAction(
            id = id,
            title = title,
            detail = action.optString("detail"),
            destination = destination,
            priority = priority,
        ),
        morningBrief = optString("morningBrief"),
        eveningBrief = optString("eveningBrief"),
        classFocusUntilMillis = nullableLong("classFocusUntilMillis"),
        generatedAtMillis = optLong("generatedAtMillis"),
    )
}

private fun JSONObject.toNotificationMutation(): NotificationMutation? {
    val type = runCatching { NotificationMutationType.valueOf(optString("type")) }.getOrNull() ?: return null
    val alertId = optString("alertId").trim().takeIf(String::isNotBlank) ?: return null
    return NotificationMutation(type, alertId, nullableLong("snoozedUntilMillis"))
}

private fun parseObject(raw: String): JSONObject? = runCatching { JSONObject(raw) }.getOrNull()

private fun parseArray(raw: String): JSONArray = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else buildList {
    for (index in 0 until length()) optJSONObject(index)?.let(::add)
}

private fun JSONObject.nullableLong(key: String): Long? =
    takeIf { has(key) && !isNull(key) }?.optLong(key)?.takeIf { it > 0L }
