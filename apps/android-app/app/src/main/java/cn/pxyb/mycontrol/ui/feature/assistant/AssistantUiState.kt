package cn.pxyb.mycontrol.ui.feature.assistant

import androidx.compose.runtime.Immutable
import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import java.util.UUID

internal const val AssistantMessageLimit = 2_000
internal const val AssistantTodoTitleLimit = 200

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
data class AssistantChatUiState(
    val messages: List<AssistantChatMessageUi> = emptyList(),
    val conversationId: String = UUID.randomUUID().toString(),
    val requestId: String? = null,
    val partialReply: String = "",
    val canRetry: Boolean = false,
    val error: String? = null,
) {
    val sending: Boolean get() = requestId != null
}
