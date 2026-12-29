package cn.pxyb.mycontrol.ui.feature.assistant

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import java.util.UUID

internal const val AssistantMessageLimit = 2_000
internal const val AssistantTodoTitleLimit = 200
internal const val AssistantMaxStoredConversations = 20
internal const val AssistantMaxStoredMessages = 60

internal val defaultAssistantQuickCommands = listOf(
    "今天怎么安排？",
    "下一节课在哪？",
    "还有哪些待办？",
    "汇总未读告警",
    "备份和资源到期情况",
)

@Immutable
data class AssistantSourceUi(
    val title: String,
    val destination: String,
    val status: String,
    val updatedAt: String?,
    val detail: String,
)

enum class AssistantActionStatus { Ready, Running, Saved, PendingSync, Done, Failed }

@Immutable
data class AssistantActionUi(
    val action: AssistantActionItem,
    val id: String = UUID.randomUUID().toString(),
    val status: AssistantActionStatus = AssistantActionStatus.Ready,
    val result: String? = null,
    val editedTitle: String? = null,
    val targetId: String? = null,
)

@Immutable
data class AssistantChatMessageUi(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val content: String,
    val suggestions: List<AssistantSuggestion> = emptyList(),
    val actions: List<AssistantActionUi> = emptyList(),
    val sources: List<AssistantSourceUi> = emptyList(),
    val includeInModel: Boolean = true,
)

@Immutable
data class AssistantConversationSummary(
    val id: String,
    val title: String,
    val preview: String,
    val updatedAtMillis: Long,
)

@Immutable
data class AssistantChatSettings(
    val sendContext: Boolean = true,
    val answerStyle: String = "balanced",
    val autoSpeak: Boolean = false,
)

@Immutable
data class AssistantChatUiState(
    val messages: List<AssistantChatMessageUi> = emptyList(),
    val conversationId: String = UUID.randomUUID().toString(),
    val requestId: String? = null,
    val partialReply: String = "",
    val canRetry: Boolean = false,
    val error: String? = null,
    val conversations: List<AssistantConversationSummary> = emptyList(),
    val quickCommands: List<String> = defaultAssistantQuickCommands,
    val greeting: String = "可以直接提问，或点下方快捷指令生成今日概览",
    val settings: AssistantChatSettings = AssistantChatSettings(),
) {
    val sending: Boolean get() = requestId != null
}
