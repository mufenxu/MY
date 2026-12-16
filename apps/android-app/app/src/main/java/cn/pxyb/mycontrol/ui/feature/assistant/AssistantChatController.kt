package cn.pxyb.mycontrol.ui.feature.assistant

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.AssistantChatTurn
import cn.pxyb.mycontrol.data.PlatformApi
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.data.newTodoTask
import cn.pxyb.mycontrol.ui.AppUiState
import cn.pxyb.mycontrol.ui.feature.workspace.PersonalWorkspaceUiState
import cn.pxyb.mycontrol.ui.feature.campus.CampusDataUiState
import cn.pxyb.mycontrol.ui.feature.operations.OperationsDataUiState
import cn.pxyb.mycontrol.ui.feature.notifications.NotificationController
import cn.pxyb.mycontrol.ui.feature.todos.TodoController
import cn.pxyb.mycontrol.ui.feature.todos.TodoSaveStatus
import cn.pxyb.mycontrol.ui.state.handleFeatureRequestFailure
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val AssistantFollowUp = Regex("""(?:那)?(?:今天|明天|现在)?(?:呢|在哪(?:里|儿)?|几点|是什么|还有吗|具体呢)""")

/**
 * AI 助手对话与建议动作控制器，从 AppViewModel 剥离以独立管理流式会话生命周期。
 */
internal class AssistantChatController(
    private val scope: CoroutineScope,
    private val api: PlatformApi,
    private val currentAppState: () -> AppUiState,
    private val currentCampusState: () -> CampusDataUiState,
    private val currentOperationsState: () -> OperationsDataUiState,
    private val currentPersonalState: () -> PersonalWorkspaceUiState,
    private val todos: TodoController,
    private val notifications: () -> NotificationController,
    private val forceReauthentication: (String) -> Unit,
) {
    private val mutableState = MutableStateFlow(AssistantChatUiState())
    val state: StateFlow<AssistantChatUiState> = mutableState.asStateFlow()
    private var replyJob: Job? = null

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

    fun stopReply() {
        val chat = mutableState.value
        if (!chat.sending) return
        mutableState.value = chat.copy(requestId = null, canRetry = true)
        replyJob?.cancel()
    }

    fun newConversation() {
        replyJob?.cancel()
        mutableState.value = AssistantChatUiState()
    }

    fun reset() {
        replyJob?.cancel()
        replyJob = null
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
            "complete_todo" -> todoTargets(proposal.action.title).find { it.id == targetId }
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
        if (proposal.action.type == "complete_todo" && target == null) {
            updateAction(AssistantActionStatus.Failed, "待办已不存在，请重新选择。")
            return
        }
        if (target?.completed == true) {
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

    private fun requestReply(messages: List<AssistantChatMessageUi>) {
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
            it.copy(messages = messages, requestId = requestId, partialReply = "", canRetry = false, error = null)
        }
        fun updateRequest(transform: (AssistantChatUiState) -> AssistantChatUiState) {
            mutableState.update { chat -> if (chat.requestId == requestId) transform(chat) else chat }
        }
        replyJob = scope.launch {
            try {
                val context = buildAssistantChatContext(
                    question, current, currentCampusState(),
                    relatedQuestion = relatedQuestion, operations = currentOperationsState(), personal = currentPersonalState(),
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
                    val reply = api.withRequestMetadata(allowCache = false) {
                        api.workspace.assistantChat(turns, context.data) { delta ->
                            updateRequest { state -> state.copy(partialReply = state.partialReply + delta) }
                        }
                    }.value
                    AssistantChatMessageUi(
                        role = "assistant",
                        content = reply.reply,
                        suggestions = reply.suggestions.filterNot { suggestion ->
                            context.sources.any { it.destination == suggestion.destination }
                        },
                        actions = reply.actions.distinct().map { AssistantActionUi(it) },
                        sources = context.sources,
                    )
                }
                updateRequest {
                    it.copy(messages = it.messages + message, requestId = null, partialReply = "")
                }
            } catch (error: Exception) {
                handleFeatureRequestFailure(error, forceReauthentication)
                updateRequest { it.copy(requestId = null, canRetry = true, error = mapAssistantError(error)) }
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
    }
}

private fun AssistantActionUi.withTodoStatus(status: TodoSaveStatus): AssistantActionUi = when (status) {
    TodoSaveStatus.Saved -> copy(status = AssistantActionStatus.Saved, result = "已保存到本机，正在同步…")
    TodoSaveStatus.Synced -> copy(status = AssistantActionStatus.Done, result = "待办已同步。")
    TodoSaveStatus.PendingSync -> copy(status = AssistantActionStatus.PendingSync, result = "已保存到本机，等待待办同步。")
    TodoSaveStatus.Failed -> copy(status = AssistantActionStatus.Failed, result = "待办保存失败，请重试。")
}

internal fun mapAssistantError(error: Throwable): String = when {
    error is ApiException && error.code == "AI_RATE_LIMITED" -> "AI 助手请求过于频繁，请稍后再试。"
    error is ApiException && error.code == "AI_NOT_CONFIGURED" -> "AI 助手服务未配置，请联系管理员。"
    error is ApiException && error.code == "PLATFORM_SESSION_REQUIRED" -> "登录会话已失效，请重新登录。"
    error is ApiException -> error.message ?: "请求失败，请稍后再试。"
    error is IOException -> error.message ?: "网络异常，请稍后再试。"
    else -> "网络异常，请稍后再试。"
}
