package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.AssistantChatPreferences
import cn.pxyb.mycontrol.data.AssistantChatTurn
import cn.pxyb.mycontrol.data.AssistantHistoryStore
import cn.pxyb.mycontrol.data.AssistantPreferences
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.data.isSnoozedAt
import cn.pxyb.mycontrol.data.newTodoTask
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.notifications.NotificationController
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.ui.feature.overview.WorkspaceDataUiState
import cn.pxyb.mycontrol.ui.feature.todos.TodoController
import cn.pxyb.mycontrol.ui.feature.todos.TodoSaveStatus
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.state.handleFeatureRequestFailure
import java.io.IOException
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

private val AssistantFollowUp = Regex("""(?:那)?(?:今天|明天|现在)?(?:呢|在哪(?:里|儿)?|几点|是什么|还有吗|具体呢)""")
private val campusZone = ZoneId.of("Asia/Shanghai")
private val AssistantStyleValues = setOf("concise", "balanced", "detailed")

/**
 * AI 助手对话与建议动作控制器，从 AppViewModel 剥离以独立管理流式会话生命周期。
 */
internal class AssistantChatController(
    private val scope: CoroutineScope,
    private val api: PlatformApi,
    private val history: AssistantHistoryStore,
    private val preferences: AssistantPreferences,
    private val currentAppState: () -> AppUiState,
    private val currentCampusState: () -> CampusDataUiState,
    private val currentOperationsState: () -> OperationsDataUiState,
    private val currentPersonalState: () -> PersonalWorkspaceUiState,
    private val currentWorkspaceState: () -> WorkspaceDataUiState,
    private val todos: TodoController,
    private val notifications: () -> NotificationController,
    private val forceReauthentication: (String) -> Unit,
) {
    private val mutableState = MutableStateFlow(AssistantChatUiState())
    val state: StateFlow<AssistantChatUiState> = mutableState.asStateFlow()
    private var replyJob: Job? = null
    private var storedConversations: List<AssistantConversationRecord> = emptyList()
    private var historyLoadedFor: String? = null

    fun refreshForCurrentUser() {
        val settings = preferences.readChat().toUi()
        ensureHistoryLoaded()
        mutableState.update {
            it.copy(
                conversations = storedConversations.map(::assistantConversationSummary),
                settings = settings,
            )
        }
        refreshHints()
    }

    fun updateSettings(settings: AssistantChatSettings) {
        val normalized = settings.copy(
            answerStyle = settings.answerStyle.takeIf { it in AssistantStyleValues } ?: "balanced",
        )
        preferences.writeChat(
            AssistantChatPreferences(
                sendContext = normalized.sendContext,
                answerStyle = normalized.answerStyle,
                autoSpeak = normalized.autoSpeak,
            ),
        )
        mutableState.update { it.copy(settings = normalized) }
    }

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        val chat = mutableState.value
        if (trimmed.isEmpty() || trimmed.length > AssistantMessageLimit || chat.sending) return
        val messages = if (chat.partialReply.isBlank()) chat.messages else chat.messages +
            AssistantChatMessageUi(role = "assistant", content = chat.partialReply, includeInModel = false)
        requestReply(messages + AssistantChatMessageUi(role = "user", content = trimmed))
    }

    fun retryMessage() {
        val chat = mutableState.value
        if (!chat.sending && chat.canRetry) requestReply(chat.messages)
    }

    fun regenerateLast() {
        val chat = mutableState.value
        if (chat.sending) return
        val messages = if (chat.messages.lastOrNull()?.role == "assistant") chat.messages.dropLast(1) else chat.messages
        if (messages.lastOrNull()?.role != "user") return
        requestReply(messages, canRetry = false)
    }

    fun stopReply() {
        val chat = mutableState.value
        if (!chat.sending) return
        mutableState.value = chat.copy(requestId = null, canRetry = true)
        replyJob?.cancel()
        persistCurrentConversation()
    }

    fun newConversation() {
        persistCurrentConversation()
        replyJob?.cancel()
        val current = mutableState.value
        mutableState.value = AssistantChatUiState(
            conversationId = UUID.randomUUID().toString(),
            conversations = current.conversations,
            quickCommands = current.quickCommands,
            greeting = current.greeting,
            settings = current.settings,
        )
    }

    fun openConversation(id: String) {
        val user = currentAppState().user?.username ?: return
        ensureHistoryLoaded(user)
        val record = storedConversations.firstOrNull { it.id == id } ?: return
        if (mutableState.value.conversationId == id && mutableState.value.messages.isNotEmpty()) return
        replyJob?.cancel()
        val current = mutableState.value
        mutableState.value = current.copy(
            conversationId = record.id,
            messages = record.messages,
            requestId = null,
            partialReply = "",
            canRetry = false,
            error = null,
        )
        refreshHints()
    }

    fun deleteConversation(id: String) {
        val user = currentAppState().user?.username ?: return
        ensureHistoryLoaded(user)
        val remaining = storedConversations.filterNot { it.id == id }
        storedConversations = remaining
        history.write(user, encodeAssistantHistory(remaining))
        if (mutableState.value.conversationId == id) {
            replyJob?.cancel()
            val current = mutableState.value
            mutableState.value = AssistantChatUiState(
                conversations = remaining.map(::assistantConversationSummary),
                quickCommands = current.quickCommands,
                greeting = current.greeting,
                settings = current.settings,
            )
        } else {
            mutableState.update { it.copy(conversations = remaining.map(::assistantConversationSummary)) }
        }
    }

    fun reset() {
        replyJob?.cancel()
        replyJob = null
        historyLoadedFor = null
        storedConversations = emptyList()
        mutableState.value = AssistantChatUiState()
    }

    fun clearPendingState() {
        replyJob = null
        mutableState.update { it.copy(requestId = null, partialReply = "", canRetry = false) }
    }

    fun onTodosSynced() {
        mutableState.update { chat ->
            chat.copy(
                messages = chat.messages.map { message ->
                    if (message.actions.none { it.status == AssistantActionStatus.PendingSync }) message
                    else message.copy(
                        actions = message.actions.map {
                            if (it.status == AssistantActionStatus.PendingSync) it.withTodoStatus(TodoSaveStatus.Synced)
                            else it
                        },
                    )
                },
            )
        }
        persistCurrentConversation()
    }

    fun todoTargets(title: String): List<TodoTask> = currentPersonalState().todoSnapshot.tasks
        .filter { it.title.trim() == title.trim() }

    fun performAction(actionId: String, title: String?, targetId: String?) {
        val current = currentAppState()
        val chat = mutableState.value
        if (current.user == null || current.user.role == "viewer" || current.locked || current.busyAction == "logout") return
        val proposal = chat.messages.asSequence().flatMap { it.actions.asSequence() }.find { it.id == actionId } ?: return
        if (proposal.status != AssistantActionStatus.Ready && proposal.status != AssistantActionStatus.Failed) return
        val editedTitle = title?.trim()
        val target = when (proposal.action.type) {
            "create_todo" -> {
                if (editedTitle.isNullOrBlank() || editedTitle.length > AssistantTodoTitleLimit) return
                null
            }
            "complete_todo", "delete_todo" -> todoTargets(proposal.action.title).find { it.id == targetId }
            "mark_alerts_read" -> null
            else -> return
        }
        fun updateAction(status: AssistantActionStatus, result: String) =
            updateAssistantAction(chat.conversationId, actionId) {
                it.copy(
                    status = status,
                    result = result,
                    editedTitle = editedTitle,
                    targetId = targetId,
                )
            }
        if (proposal.action.type in setOf("complete_todo", "delete_todo") && target == null) {
            updateAction(AssistantActionStatus.Failed, "待办已不存在，请重新选择。")
            return
        }
        if (proposal.action.type == "complete_todo" && target?.completed == true) {
            updateAction(AssistantActionStatus.Done, "这项待办已经完成。")
            return
        }
        updateAction(AssistantActionStatus.Running, "正在执行…")
        val onTodoResult: (TodoSaveStatus) -> Unit = { result ->
            updateAssistantAction(chat.conversationId, actionId) { it.withTodoStatus(result) }
        }
        when (proposal.action.type) {
            "create_todo" -> todos.save(newTodoTask(requireNotNull(editedTitle)).copy(id = actionId), onTodoResult)
            "complete_todo" -> todos.setCompleted(requireNotNull(target).id, true, onResult = onTodoResult)
            "delete_todo" -> todos.delete(requireNotNull(target).id) {
                updateAssistantAction(chat.conversationId, actionId) {
                    it.copy(status = AssistantActionStatus.Done, result = "待办已删除。")
                }
            }
            "mark_alerts_read" -> notifications().markAllRead { failure ->
                if (failure == null) updateAction(AssistantActionStatus.Done, "已将通知标为已读。")
                else updateAction(AssistantActionStatus.Failed, failure)
            }
        }
    }

    fun retryTodoSync(actionId: String) {
        val chat = mutableState.value
        if (chat.messages.none { message ->
                message.actions.any { it.id == actionId && it.status == AssistantActionStatus.PendingSync }
            }
        ) return
        todos.retryPending { status ->
            updateAssistantAction(chat.conversationId, actionId) { it.withTodoStatus(status) }
        }
    }

    private fun requestReply(messages: List<AssistantChatMessageUi>, canRetry: Boolean = false) {
        val current = currentAppState()
        if (current.user == null || current.locked || current.busyAction == "logout") {
            mutableState.update { it.copy(error = "请先登录后再使用 AI 助手。") }
            return
        }
        val question = messages.lastOrNull { it.role == "user" }?.content ?: return
        val relatedQuestion = if (AssistantFollowUp.matches(question.trimEnd('？', '?', '。'))) {
            messages.asReversed().filter { it.role == "user" }.getOrNull(1)?.content
        } else null
        val requestId = UUID.randomUUID().toString()
        mutableState.update {
            it.copy(messages = messages, requestId = requestId, partialReply = "", canRetry = canRetry, error = null)
        }
        persistCurrentConversation()
        fun updateRequest(transform: (AssistantChatUiState) -> AssistantChatUiState) {
            mutableState.update { chat -> if (chat.requestId == requestId) transform(chat) else chat }
        }
        replyJob = scope.launch {
            try {
                val settings = preferences.readChat()
                val context = buildAssistantChatContext(
                    question, current, currentCampusState(),
                    relatedQuestion = relatedQuestion, operations = currentOperationsState(), personal = currentPersonalState(),
                    workspace = currentWorkspaceState(),
                )
                val message = if (context.directReply != null) {
                    AssistantChatMessageUi(
                        role = "assistant",
                        content = context.directReply,
                        sources = context.sources,
                        includeInModel = false,
                    )
                } else {
                    val turns = messages.filter(AssistantChatMessageUi::includeInModel).takeLast(12)
                        .map { AssistantChatTurn(role = it.role, content = it.content) }
                    val payload = if (settings.sendContext) context.data else JSONObject()
                        .put("date", java.time.LocalDate.now(campusZone).toString())
                        .put("contextDisabled", true)
                    val reply = requestModelReply(requestId, turns, payload, settings.answerStyle, ::updateRequest)
                    AssistantChatMessageUi(
                        role = "assistant",
                        content = reply.reply,
                        suggestions = reply.suggestions.filterNot { suggestion ->
                            context.sources.any { it.destination == suggestion.destination }
                        },
                        actions = reply.actions.distinct().map { AssistantActionUi(it) },
                        sources = if (settings.sendContext) context.sources else emptyList(),
                    )
                }
                updateRequest {
                    it.copy(messages = it.messages + message, requestId = null, partialReply = "")
                }
            } catch (error: Exception) {
                handleFeatureRequestFailure(error, forceReauthentication)
                updateRequest { it.copy(requestId = null, canRetry = true, error = mapAssistantError(error)) }
            } finally {
                persistCurrentConversation()
            }
        }
    }

    private suspend fun requestModelReply(
        requestId: String,
        turns: List<AssistantChatTurn>,
        context: JSONObject,
        style: String,
        updateRequest: ((AssistantChatUiState) -> AssistantChatUiState) -> Unit,
    ): cn.pxyb.mycontrol.data.AssistantChatReply {
        var retried = false
        while (true) {
            var sawDelta = false
            try {
                return api.withRequestMetadata(allowCache = false) {
                    api.workspace.assistantChat(turns, context, { delta ->
                        sawDelta = true
                        updateRequest { state -> state.copy(partialReply = state.partialReply + delta) }
                    }, style)
                }.value
            } catch (error: IOException) {
                // 只在还没有任何增量、且仅一次的网络抖动时静默重试，避免重复展示半截回答。
                if (retried || sawDelta) throw error
                retried = true
                updateRequest { it.copy(partialReply = "") }
                if (mutableState.value.requestId != requestId) throw error
            }
        }
    }

    private fun updateAssistantAction(
        conversationId: String,
        actionId: String,
        transform: (AssistantActionUi) -> AssistantActionUi,
    ) {
        mutableState.update { state ->
            if (state.conversationId != conversationId) state else state.copy(
                messages = state.messages.map { message ->
                    if (message.actions.none { it.id == actionId }) message else message.copy(
                        actions = message.actions.map { if (it.id == actionId) transform(it) else it },
                    )
                },
            )
        }
        persistCurrentConversation()
    }

    private fun ensureHistoryLoaded(username: String? = currentAppState().user?.username) {
        if (username.isNullOrBlank()) {
            storedConversations = emptyList()
            historyLoadedFor = null
            return
        }
        if (historyLoadedFor == username) return
        storedConversations = decodeAssistantHistory(history.read(username))
        historyLoadedFor = username
    }

    private fun persistCurrentConversation() {
        val chat = mutableState.value
        val user = currentAppState().user?.username ?: return
        if (chat.messages.isEmpty()) return
        ensureHistoryLoaded(user)
        val record = AssistantConversationRecord(
            id = chat.conversationId,
            title = assistantConversationTitle(chat.messages),
            updatedAtMillis = System.currentTimeMillis(),
            messages = chat.messages.takeLast(AssistantMaxStoredMessages),
        )
        val updated = (storedConversations.filterNot { it.id == record.id } + record)
            .sortedByDescending(AssistantConversationRecord::updatedAtMillis)
            .take(AssistantMaxStoredConversations)
        storedConversations = updated
        history.write(user, encodeAssistantHistory(updated))
        mutableState.update { it.copy(conversations = updated.map(::assistantConversationSummary)) }
    }

    private fun refreshHints() {
        val personal = currentPersonalState()
        val operations = currentOperationsState()
        val hour = LocalTime.now(campusZone).hour
        val now = System.currentTimeMillis()
        val pending = personal.todoSnapshot.tasks.count { !it.completed }
        val unread = personal.alerts.count { !it.read && !it.isSnoozedAt(now) }
        val incidents = operations.activeIncidents.size
        mutableState.update {
            it.copy(
                quickCommands = buildAssistantQuickCommands(hour, pending, unread, incidents),
                greeting = buildAssistantGreeting(hour, pending, unread, incidents),
            )
        }
    }
}

private fun AssistantChatPreferences.toUi(): AssistantChatSettings = AssistantChatSettings(
    sendContext = sendContext,
    answerStyle = answerStyle,
    autoSpeak = autoSpeak,
)

private fun AssistantActionUi.withTodoStatus(status: TodoSaveStatus): AssistantActionUi = when (status) {
    TodoSaveStatus.Saved -> copy(status = AssistantActionStatus.Saved, result = "已保存到本机，正在同步…")
    TodoSaveStatus.Synced -> copy(status = AssistantActionStatus.Done, result = "待办已同步。")
    TodoSaveStatus.PendingSync -> copy(status = AssistantActionStatus.PendingSync, result = "已保存到本机，等待待办同步。")
    TodoSaveStatus.Failed -> copy(status = AssistantActionStatus.Failed, result = "待办保存失败，请重试。")
}

internal fun mapAssistantError(error: Throwable): String = when {
    error is ApiException && error.code == "AI_RATE_LIMITED" -> "AI 助手请求过于频繁，请稍后再试。"
    error is ApiException && error.code == "AI_NOT_CONFIGURED" -> "AI 助手服务未配置，请联系管理员。"
    error is ApiException && error.code == "AI_MODEL_NOT_FOUND" -> "AI 助手配置的模型不可用，请联系管理员检查模型名称。"
    error is ApiException && error.code == "AI_AUTH_FAILED" -> "AI 助手上游凭证无效，请联系管理员检查接口密钥。"
    error is ApiException && error.code == "AI_UPSTREAM_RATE_LIMITED" -> "AI 模型当前请求较多，请稍后再试。"
    error is ApiException && error.code == "AI_TIMEOUT" -> "AI 助手响应超时，请稍后再试。"
    error is ApiException && error.code == "AI_EMPTY_REPLY" -> "AI 助手没有返回有效内容，请重试。"
    error is ApiException && error.code == "PLATFORM_SESSION_REQUIRED" -> "登录会话已失效，请重新登录。"
    error is ApiException -> error.message ?: "请求失败，请稍后再试。"
    error is IOException -> error.message ?: "网络异常，请稍后再试。"
    else -> "网络异常，请稍后再试。"
}
