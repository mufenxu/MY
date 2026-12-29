package cn.pxyb.mycontrol.data

import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 个人工作台与平台工具域数据访问：外部应用、媒体下载解析、待办、每日早报、
 * 资源到期、AI 助手流式对话、Google 账号同步与认证器保险库。
 */
class WorkspaceRepository internal constructor(private val http: PlatformHttpClient) {

    suspend fun externalApplications(): List<ExternalApplication> = withContext(Dispatchers.IO) {
        parseExternalApplications(http.execute(EXTERNAL_APPLICATIONS_PATH).json)
    }

    suspend fun launchExternalApplication(id: String): ExternalApplicationLaunch = withContext(Dispatchers.IO) {
        parseExternalApplicationLaunch(
            http.execute(
                "$EXTERNAL_APPLICATIONS_PATH/${encodePath(id)}/launch",
                "POST",
                JSONObject(),
            ).json,
        )
    }

    suspend fun parseMediaDownload(shareText: String): MediaDownloadTarget = withContext(Dispatchers.IO) {
        val query = URLEncoder.encode(shareText, "UTF-8")
        parseMediaDownloadTarget(http.execute("$MEDIA_DOWNLOAD_PARSE_PATH?url=$query&hls=1").json)
    }

    suspend fun todos(): TodoSnapshot = withContext(Dispatchers.IO) {
        http.execute(TODOS_PATH).json.toTodoSnapshotEnvelope()
    }

    suspend fun mutateTodos(revision: Int, mutations: List<TodoMutation>): TodoSnapshot =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("revision", revision)
                .put("operations", JSONArray().apply { mutations.forEach { put(it.toJson()) } })
            http.execute("$TODOS_PATH/mutations", "POST", body).json.toTodoSnapshotEnvelope()
        }

    suspend fun dailyNews(): DailyNews = withContext(Dispatchers.IO) {
        val data = http.execute(DAILY_NEWS_PATH).json.optJSONObject("data") ?: JSONObject()
        DailyNews(
            news = data.optJSONArray("news").toStringList(),
            tip = data.optString("tip"),
            date = data.optString("date"),
            isMaintenance = data.optBoolean("isMaintenance"),
        )
    }

    suspend fun resourceExpiries(): List<ResourceExpiry> = withContext(Dispatchers.IO) {
        http.execute(RESOURCE_EXPIRIES_PATH).json.optJSONArray("data").platformObjects().map { item ->
            ResourceExpiry(
                id = item.optString("id"),
                type = item.optString("type"),
                name = item.optString("name", "未命名资源"),
                expiresAt = item.optString("expiresAt"),
                advanceNoticeDays = item.optInt("advanceNoticeDays").coerceAtLeast(0),
            )
        }
    }

    suspend fun assistantChat(
        messages: List<AssistantChatTurn>,
        context: JSONObject,
        onDelta: (String) -> Unit,
        style: String = "balanced",
    ): AssistantChatReply = withContext(Dispatchers.IO) {
        val messageArray = JSONArray()
        messages.forEach { turn ->
            messageArray.put(
                JSONObject()
                    .put("role", turn.role)
                    .put("content", turn.content),
            )
        }
        val body = JSONObject()
            .put("messages", messageArray)
            .put("context", context)
            .put("style", style)
            .put("stream", true)
        val json = http.execute("/api/assistant/chat", "POST", body, timeoutSeconds = 60, onAssistantDelta = onDelta).json
        parseAssistantChatReply(json)
    }

    suspend fun googleAccounts(): GoogleAccountSnapshot = withContext(Dispatchers.IO) {
        http.execute("/api/google-accounts").json.toGoogleAccountSnapshot()
    }

    suspend fun replaceGoogleAccounts(
        accounts: List<GoogleAccountRecord>,
        revision: Int,
    ): GoogleAccountSnapshot = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("revision", revision)
            .put("accounts", JSONArray().apply { accounts.forEach { put(it.toGoogleAccountJson()) } })
        http.execute("/api/google-accounts", "PUT", body).json.toGoogleAccountSnapshot()
    }

    suspend fun authenticatorVault(path: String = "", method: String = "GET", body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            http.withRequestMetadata(allowCache = false) {
                http.execute("/api/authenticator-vault$path", method, body).json
            }.value
        }

    private companion object {
        const val EXTERNAL_APPLICATIONS_PATH = "/api/external-apps"
        const val MEDIA_DOWNLOAD_PARSE_PATH = "/api/download/parse"
        const val TODOS_PATH = "/apps/core/api/todos"
        const val DAILY_NEWS_PATH = "/apps/core/api/news/daily"
        const val RESOURCE_EXPIRIES_PATH = "/apps/core/api/resources/expiry-summary"
    }
}

internal fun parseExternalApplications(json: JSONObject): List<ExternalApplication> =
    json.optJSONArray("applications").platformObjects().map { item ->
        val health = item.optJSONObject("health") ?: JSONObject()
        ExternalApplication(
            id = item.optString("id"),
            kind = item.optString("kind", "oidc"),
            name = item.optString("name", "外部应用"),
            description = item.optString("description"),
            launchUrl = item.optString("launchUrl"),
            healthUrl = item.nullableString("healthUrl"),
            requiredRole = item.optString("requiredRole", "viewer"),
            openMode = item.optString("openMode", "webview"),
            enabled = item.optBoolean("enabled", true),
            canAccess = item.optBoolean("canAccess", false),
            health = ExternalApplicationHealth(
                state = health.optString("state", "unmonitored"),
                httpStatus = health.optIntOrNull("httpStatus"),
                latencyMs = health.optLongOrNull("latencyMs"),
                checkedAt = health.nullableString("checkedAt"),
            ),
        )
    }

internal fun parseExternalApplicationLaunch(json: JSONObject) = ExternalApplicationLaunch(
    loginUrl = json.optString("loginUrl"),
    openMode = json.optString("openMode", "webview"),
    expiresAt = json.nullableString("expiresAt"),
    autoLogin = json.optJSONObject("autoLogin")?.let { autoLogin ->
        ExternalApplicationAutoLogin(
            loginUrl = autoLogin.optString("loginUrl"),
            username = autoLogin.optString("username"),
            password = autoLogin.optString("password"),
            homeUrl = autoLogin.nullableString("homeUrl"),
            allowInsecure = autoLogin.optBoolean("allowInsecure", false),
        )
    },
)

internal fun parseAssistantChatReply(json: JSONObject): AssistantChatReply {
    val suggestionArray = json.optJSONArray("suggestions")
    val suggestions = buildList {
        if (suggestionArray != null) {
            for (i in 0 until suggestionArray.length()) {
                val item = suggestionArray.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val destination = item.optString("destination").trim()
                if (title.isNotEmpty() && destination.isNotEmpty()) {
                    add(AssistantSuggestion(title = title, destination = destination))
                }
            }
        }
    }
    val actionArray = json.optJSONArray("actions")
    val actions = buildList {
        if (actionArray != null) {
            for (i in 0 until actionArray.length()) {
                val item = actionArray.optJSONObject(i) ?: continue
                val type = item.optString("type").trim()
                if (type.isNotEmpty()) {
                    add(AssistantActionItem(type = type, title = item.optString("title").trim()))
                }
            }
        }
    }
    return AssistantChatReply(
        reply = json.optString("reply"),
        suggestions = suggestions,
        actions = actions,
    )
}

internal fun JSONObject.toGoogleAccountSnapshot(): GoogleAccountSnapshot {
    val data = optJSONArray("accounts") ?: optJSONArray("data") ?: JSONArray()
    return GoogleAccountSnapshot(
        accounts = data.toGoogleAccounts(),
        revision = optInt("revision", 0).coerceAtLeast(0),
    )
}

private fun JSONArray.toGoogleAccounts(): List<GoogleAccountRecord> = buildList {
    for (index in 0 until length()) optJSONObject(index)?.let { add(it.toGoogleAccount()) }
}

private fun JSONObject.toGoogleAccount(): GoogleAccountRecord {
    val aliases = (optJSONArray("aliases") ?: JSONArray()).toGoogleAliases()
    return GoogleAccountRecord(
        id = optString("id"),
        primaryEmail = optString("primaryEmail"),
        displayName = optString("displayName"),
        emailStatus = optString("emailStatus", "unknown"),
        openAiStatus = optString("openAiStatus").ifBlank {
            if (aliases.any { it.openAiStatus == "registered" }) "registered" else "unregistered"
        },
        note = optString("note"),
        lastCheckedAt = optLongOrNull("lastCheckedAt"),
        nextReviewAt = optLongOrNull("nextReviewAt"),
        tags = (optJSONArray("tags") ?: JSONArray()).toDistinctTrimmedStrings(),
        archived = optBoolean("archived", false),
        aliases = aliases,
    )
}

private fun JSONArray.toGoogleAliases(): List<GoogleAliasRecord> = buildList {
    for (index in 0 until length()) optJSONObject(index)?.let { add(it.toGoogleAlias()) }
}

private fun JSONObject.toGoogleAlias(): GoogleAliasRecord = GoogleAliasRecord(
    id = optString("id"),
    address = optString("address"),
    aliasType = optString("aliasType", "plus"),
    aliasStatus = optString("aliasStatus", "candidate"),
    openAiStatus = optString("openAiStatus", "unregistered"),
    registeredAt = optLongOrNull("registeredAt"),
    lastVerifiedAt = optLongOrNull("lastVerifiedAt"),
    note = optString("note"),
)

internal fun GoogleAccountRecord.toGoogleAccountJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("primaryEmail", primaryEmail)
    put("displayName", displayName)
    put("emailStatus", emailStatus)
    put("openAiStatus", openAiStatus)
    put("note", note)
    put("lastCheckedAt", lastCheckedAt ?: JSONObject.NULL)
    put("nextReviewAt", nextReviewAt ?: JSONObject.NULL)
    put("tags", JSONArray().apply { tags.forEach { put(it) } })
    put("archived", archived)
    put("aliases", JSONArray().apply { aliases.forEach { put(it.toGoogleAliasJson()) } })
}

private fun GoogleAliasRecord.toGoogleAliasJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("address", address)
    put("aliasType", aliasType)
    put("aliasStatus", aliasStatus)
    put("openAiStatus", openAiStatus)
    put("registeredAt", registeredAt ?: JSONObject.NULL)
    put("lastVerifiedAt", lastVerifiedAt ?: JSONObject.NULL)
    put("note", note)
}

private fun JSONArray.toDistinctTrimmedStrings(): List<String> = buildList {
    for (index in 0 until length()) {
        optString(index).trim().takeIf(String::isNotBlank)?.let(::add)
    }
}.distinct()

internal fun JSONObject.toTodoSnapshotEnvelope(): TodoSnapshot {
    val data = optJSONArray("data") ?: optJSONArray("tasks") ?: JSONArray()
    return TodoSnapshot(
        tasks = data.platformObjects().mapNotNull(JSONObject::toTodoTask),
        revision = optInt("revision", 0).coerceAtLeast(0),
    )
}
