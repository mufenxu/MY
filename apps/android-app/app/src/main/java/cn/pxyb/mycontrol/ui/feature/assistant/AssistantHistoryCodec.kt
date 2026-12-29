package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import org.json.JSONArray
import org.json.JSONObject

internal data class AssistantConversationRecord(
    val id: String,
    val title: String,
    val updatedAtMillis: Long,
    val messages: List<AssistantChatMessageUi>,
)

internal fun encodeAssistantHistory(records: List<AssistantConversationRecord>): String {
    val now = System.currentTimeMillis()
    return JSONArray().apply {
        records
            .sortedByDescending(AssistantConversationRecord::updatedAtMillis)
            .take(AssistantMaxStoredConversations)
            .forEach { record ->
                put(
                    JSONObject()
                        .put("id", record.id)
                        .put("title", record.title.take(80))
                        .put("updatedAtMillis", record.updatedAtMillis.takeIf { it > 0 } ?: now)
                        .put("messages", JSONArray().apply {
                            record.messages
                                .filter { it.role == "user" || it.role == "assistant" }
                                .takeLast(AssistantMaxStoredMessages)
                                .forEach { put(it.toHistoryJson()) }
                        }),
                )
            }
    }.toString()
}

internal fun decodeAssistantHistory(raw: String?): List<AssistantConversationRecord> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { JSONArray(raw) }.getOrNull()?.objects()?.mapNotNull { item ->
        val id = item.optString("id").trim()
        if (id.isBlank()) return@mapNotNull null
        val messages = item.optJSONArray("messages").objects().mapNotNull(JSONObject::toHistoryMessage)
        if (messages.isEmpty()) return@mapNotNull null
        AssistantConversationRecord(
            id = id,
            title = item.optString("title").ifBlank { assistantConversationTitle(messages) },
            updatedAtMillis = item.optLong("updatedAtMillis").coerceAtLeast(0L),
            messages = messages,
        )
    }.orEmpty()
}

internal fun assistantConversationTitle(messages: List<AssistantChatMessageUi>): String {
    val firstUser = messages.firstOrNull { it.role == "user" }?.content?.trim().orEmpty()
    if (firstUser.isBlank()) return "新对话"
    val singleLine = firstUser.replace(Regex("\\s+"), " ")
    return if (singleLine.length <= 24) singleLine else singleLine.take(24) + "…"
}

internal fun assistantConversationPreview(messages: List<AssistantChatMessageUi>): String {
    val last = messages.lastOrNull { it.content.isNotBlank() }?.content?.trim().orEmpty()
    if (last.isBlank()) return ""
    val singleLine = last.replace(Regex("\\s+"), " ")
    return if (singleLine.length <= 60) singleLine else singleLine.take(60) + "…"
}

internal fun assistantConversationSummary(record: AssistantConversationRecord): AssistantConversationSummary =
    AssistantConversationSummary(
        id = record.id,
        title = record.title.ifBlank { assistantConversationTitle(record.messages) },
        preview = assistantConversationPreview(record.messages),
        updatedAtMillis = record.updatedAtMillis,
    )

private fun AssistantChatMessageUi.toHistoryJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("role", role)
    .put("content", content.take(AssistantMessageLimit))
    .put("includeInModel", includeInModel)
    .put("suggestions", JSONArray().apply {
        suggestions.forEach { put(JSONObject().put("title", it.title).put("destination", it.destination)) }
    })
    .put("sources", JSONArray().apply {
        sources.forEach {
            put(
                JSONObject()
                    .put("title", it.title)
                    .put("destination", it.destination)
                    .put("status", it.status)
                    .put("updatedAt", it.updatedAt ?: JSONObject.NULL)
                    .put("detail", it.detail),
            )
        }
    })
    .put("actions", JSONArray().apply {
        actions.forEach { action ->
            put(
                JSONObject()
                    .put("id", action.id)
                    .put("type", action.action.type)
                    .put("title", action.action.title)
                    .put("status", action.status.name)
                    .put("result", action.result ?: JSONObject.NULL)
                    .put("editedTitle", action.editedTitle ?: JSONObject.NULL)
                    .put("targetId", action.targetId ?: JSONObject.NULL),
            )
        }
    })

private fun JSONObject.toHistoryMessage(): AssistantChatMessageUi? {
    val role = optString("role").trim()
    if (role != "user" && role != "assistant") return null
    val content = optString("content")
    if (content.isBlank()) return null
    return AssistantChatMessageUi(
        id = optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
        role = role,
        content = content,
        suggestions = optJSONArray("suggestions").objects().mapNotNull { item ->
            val title = item.optString("title").trim()
            val destination = item.optString("destination").trim()
            if (title.isBlank() || destination.isBlank()) null else AssistantSuggestion(title, destination)
        },
        actions = optJSONArray("actions").objects().mapNotNull { item ->
            val type = item.optString("type").trim()
            if (type.isBlank()) return@mapNotNull null
            val storedStatus = runCatching { AssistantActionStatus.valueOf(item.optString("status")) }
                .getOrDefault(AssistantActionStatus.Ready)
            // 进程被杀时仍处于执行中的动作恢复为可重试；已落本机但未同步的继续提示同步。
            val status = when (storedStatus) {
                AssistantActionStatus.Running, AssistantActionStatus.Saved -> AssistantActionStatus.Failed
                else -> storedStatus
            }
            AssistantActionUi(
                id = item.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                action = AssistantActionItem(type = type, title = item.optString("title").trim()),
                status = status,
                result = item.nullableString("result") ?: if (status == AssistantActionStatus.Failed) "上次操作未完成，请重试。" else null,
                editedTitle = item.nullableString("editedTitle"),
                targetId = item.nullableString("targetId"),
            )
        },
        sources = optJSONArray("sources").objects().mapNotNull { item ->
            val title = item.optString("title").trim()
            val destination = item.optString("destination").trim()
            if (title.isBlank() || destination.isBlank()) return@mapNotNull null
            AssistantSourceUi(
                title = title,
                destination = destination,
                status = item.optString("status"),
                updatedAt = item.nullableString("updatedAt"),
                detail = item.optString("detail"),
            )
        },
        includeInModel = optBoolean("includeInModel", true),
    )
}

private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else buildList {
    for (index in 0 until length()) optJSONObject(index)?.let(::add)
}

private fun JSONObject.nullableString(key: String): String? =
    takeIf { has(key) && !isNull(key) }?.optString(key)?.takeIf(String::isNotBlank)
