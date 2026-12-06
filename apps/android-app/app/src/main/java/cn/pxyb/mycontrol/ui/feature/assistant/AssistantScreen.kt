package cn.pxyb.mycontrol.ui.feature.assistant

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogForm
import cn.pxyb.mycontrol.ui.components.filter.AppChoiceRow
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.ProvideAppContentLayout
import cn.pxyb.mycontrol.ui.components.layout.appContentWidth
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.components.feedback.AppTypingDots
import cn.pxyb.mycontrol.ui.components.layout.AppPageBottomSpacing
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.NavigationGlass
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.util.DateTimeUtils
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

@Composable
fun AssistantScreen(
    state: AssistantChatUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenWorkspace: (WorkspaceDestination) -> Unit,
    onOpenOperations: () -> Unit,
    onSelectTab: (MainTab) -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onRetryTodoSync: (String) -> Unit,
    onNewConversation: () -> Unit,
    onFindTodos: (String) -> List<TodoTask>,
    onExecuteAction: (String, String?, String?) -> Unit,
) {
    var input by rememberSaveable(state.conversationId) { mutableStateOf("") }
    var pendingAction by remember(state.conversationId) { mutableStateOf<AssistantActionUi?>(null) }
    var newConversation by remember(state.conversationId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val background = MaterialTheme.colorScheme.background
    val messagesBackdrop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        rememberLayerBackdrop {
            drawRect(background)
            drawContent()
        }
    } else {
        null
    }
    val twoPane = useTwoPaneLayout(1040.dp)
    val showPartial = state.partialReply.isNotBlank()
    val showFeedback = state.canRetry || state.error != null
    val lastUserId = state.messages.lastOrNull { it.role == "user" }?.id
    val tailIndex = state.messages.size.coerceAtLeast(1) +
        (if (state.sending || showPartial) 1 else 0) + (if (showFeedback) 1 else 0) + (if (!twoPane) 1 else 0)
    var followedUser by remember(state.conversationId) { mutableStateOf<String?>(null) }

    LaunchedEffect(tailIndex, lastUserId, state.partialReply) {
        if (state.messages.isEmpty()) return@LaunchedEffect
        val visible = listState.layoutInfo
        val messagesEnd = visible.viewportEndOffset - visible.afterContentPadding
        val lastVisibleMessage = visible.visibleItemsInfo.lastOrNull { it.offset < messagesEnd }
        val wasNearTail = (lastVisibleMessage?.index ?: 0) >= visible.totalItemsCount - 2
        if (lastUserId != followedUser || (wasNearTail && !listState.isScrollInProgress)) {
            listState.scrollToItem(tailIndex)
            followedUser = lastUserId
        }
    }

    fun openDestination(destination: String) {
        when (destination) {
            "today" -> onOpenWorkspace(WorkspaceDestination.Today)
            "timetable" -> onOpenWorkspace(WorkspaceDestination.Timetable)
            "todos" -> onOpenWorkspace(WorkspaceDestination.Todos)
            "notifications" -> onOpenWorkspace(WorkspaceDestination.Notifications)
            "operations" -> onOpenOperations()
            "profile" -> onSelectTab(MainTab.Profile)
        }
    }

    AppSubPage(
        title = "AI 助手",
        onBack = onBack,
        contentPadding = contentPadding,
        actions = {
            if (state.messages.isNotEmpty()) {
                AppHeaderIconButton(Icons.Outlined.AddComment, "新建对话", onClick = { newConversation = true })
            }
        },
        listState = listState,
        body = { topContentPadding ->
            Row(Modifier.fillMaxSize()) {
                ProvideAppContentLayout(Modifier.weight(1f).fillMaxHeight()) {
                    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
                        // 同一帧量出输入栏高度，列表末尾随多行输入一起避让。
                        val inputBar = subcompose("input") {
                            AssistantInputBar(
                                value = input,
                                sending = state.sending,
                                backdrop = messagesBackdrop,
                                onValueChange = { input = it },
                                onStop = onStop,
                                onSend = {
                                    val message = input.trim()
                                    if (message.isNotEmpty() && message.length <= AssistantMessageLimit && !state.sending) {
                                        input = ""
                                        onSend(message)
                                    }
                                },
                            )
                        }.single().measure(constraints.copy(minHeight = 0))
                        val listBottomPadding = inputBar.height.toDp() + 12.dp
                        val messages = subcompose("messages") {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().then(
                                    if (messagesBackdrop != null) {
                                        Modifier.layerBackdrop(messagesBackdrop).graphicsLayer()
                                    } else {
                                        Modifier
                                    },
                                ),
                                contentPadding = PaddingValues(
                                    start = AppPageHorizontalPadding,
                                    end = AppPageHorizontalPadding,
                                    top = topContentPadding + 12.dp,
                                    bottom = listBottomPadding,
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (state.messages.isEmpty()) {
                                    item(key = "assistant-welcome") {
                                        AssistantWelcomeCard()
                                    }
                                } else {
                                    items(state.messages, key = { it.id }, contentType = { it.role }) { message ->
                                        Box(Modifier.animateItem(
                                            fadeInSpec = MotionTokens.fastTween(),
                                            placementSpec = MotionTokens.softSpring(),
                                            fadeOutSpec = MotionTokens.fastTween(),
                                        )) {
                                            AssistantMessageBubble(
                                                message = message,
                                                onSuggestionClick = ::openDestination,
                                                onActionClick = { pendingAction = it },
                                                onRetryTodoSync = onRetryTodoSync,
                                            )
                                        }
                                    }
                                }
                                if (state.sending || showPartial) {
                                    item(key = "assistant-stream") {
                                        if (showPartial) {
                                            AssistantMessageBubble(
                                                message = AssistantChatMessageUi(
                                                    id = "assistant-stream",
                                                    role = "assistant",
                                                    content = state.partialReply,
                                                ),
                                                onSuggestionClick = ::openDestination,
                                                onActionClick = {},
                                                onRetryTodoSync = onRetryTodoSync,
                                            )
                                        } else AssistantTypingBubble()
                                    }
                                }
                                if (showFeedback) {
                                    item(key = "assistant-feedback") {
                                        AppFeedbackBanner(
                                            message = state.error ?: "已停止生成。",
                                            type = if (state.error == null) AppFeedbackType.Info else AppFeedbackType.Error,
                                            onRetry = onRetry.takeIf { state.canRetry },
                                            showCloseButton = false,
                                        )
                                    }
                                }
                                if (!twoPane) item(key = "assistant-quick-commands") {
                                    QuickCommandRow(onCommand = onSend, enabled = !state.sending)
                                }
                                item(key = "assistant-tail") { Spacer(Modifier.height(1.dp)) }
                            }
                        }.single().measure(constraints)
                        layout(messages.width, messages.height) {
                            messages.placeRelative(0, 0)
                            inputBar.placeRelative(0, messages.height - inputBar.height)
                        }
                    }
                }
                if (twoPane) {
                    Column(
                        modifier = Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                            .padding(
                                start = 12.dp,
                                end = AppPageHorizontalPadding,
                                top = topContentPadding,
                                bottom = AppPageBottomSpacing,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("快捷指令", style = MaterialTheme.typography.titleMedium)
                        assistantQuickCommands.forEach { command ->
                            AppSecondaryButton(
                                text = command,
                                onClick = { onSend(command) },
                                enabled = !state.sending,
                                modifier = Modifier.fillMaxWidth(),
                                height = 36.dp,
                                compact = true,
                            )
                        }
                    }
                }
            }
        },
    )
    pendingAction?.let { proposal ->
        AssistantActionDialog(
            proposal = proposal,
            onFindTodos = onFindTodos,
            onDismiss = { pendingAction = null },
            onConfirm = { title, targetId ->
                onExecuteAction(proposal.id, title, targetId)
                pendingAction = null
            },
        )
    }
    if (newConversation) {
        AppConfirmDialog(
            title = "新建对话",
            detail = "开启后会清空当前对话。",
            confirmLabel = "新建",
            icon = Icons.Outlined.AddComment,
            onDismiss = { newConversation = false },
            onConfirm = {
                newConversation = false
                onNewConversation()
            },
        )
    }
}

@Composable
private fun AssistantActionDialog(
    proposal: AssistantActionUi,
    onFindTodos: (String) -> List<TodoTask>,
    onDismiss: () -> Unit,
    onConfirm: (String?, String?) -> Unit,
) {
    when (proposal.action.type) {
        "create_todo" -> {
            var title by rememberSaveable(proposal.id) { mutableStateOf(proposal.editedTitle ?: proposal.action.title) }
            val tooLong = title.trim().length > AssistantTodoTitleLimit
            AppDialogForm(
                title = "创建待办",
                onDismissRequest = onDismiss,
                onConfirm = { onConfirm(title, null) },
                enabled = title.isNotBlank() && !tooLong,
            ) {
                AppTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = "待办标题",
                    errorMessage = if (tooLong) "待办标题不能超过 $AssistantTodoTitleLimit 字。" else null,
                )
            }
        }
        "complete_todo" -> {
            val matches = remember(proposal.id) { onFindTodos(proposal.action.title) }
            var selected by rememberSaveable(proposal.id) {
                mutableStateOf(proposal.targetId ?: matches.singleOrNull()?.id.orEmpty())
            }
            AppDialogForm(
                title = "完成待办",
                subtitle = proposal.action.title,
                onDismissRequest = onDismiss,
                onConfirm = { onConfirm(null, selected) },
                confirmText = "确认完成",
                enabled = matches.any { it.id == selected },
            ) {
                if (matches.isEmpty()) {
                    Text("没有找到这项待办。", style = MaterialTheme.typography.bodyMedium)
                } else if (matches.size > 1) {
                    AppChoiceRow(
                        title = "选择要完成的待办",
                        choices = matches.mapIndexed { index, task ->
                            val date = task.dueAt?.let { "截止 " + DateTimeUtils.formatLocalDateTime(it) }
                                ?: ("创建于 " + DateTimeUtils.formatLocalDateTime(task.createdAt))
                            val label = (index + 1).toString() + " · " + date + if (task.completed) " · 已完成" else ""
                            task.id to label
                        },
                        selected = selected,
                        onSelect = { selected = it },
                    )
                } else {
                    Text("将这项待办标记为完成。", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        "mark_alerts_read" -> AppConfirmDialog(
            title = "通知全部标为已读",
            detail = "将通知中心的所有未读通知标为已读。",
            confirmLabel = "确认",
            icon = Icons.Outlined.AutoAwesome,
            onDismiss = onDismiss,
            onConfirm = { onConfirm(null, null) },
        )
    }
}

@Composable
private fun AssistantTypingBubble() {
    AppPanel {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppTypingDots()
            Text(
                text = "AI 助手正在思考",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AssistantWelcomeCard() {
    AppPanel {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        "AI 助手",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    Text(
                        "可以直接提问，或点下方快捷指令生成今日概览",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val assistantQuickCommands = listOf(
    "下一节课在哪？",
    "今天怎么安排？",
    "还有哪些待办？",
    "汇总未读告警",
    "备份和资源到期情况",
)

@Composable
private fun QuickCommandRow(onCommand: (String) -> Unit, enabled: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        assistantQuickCommands.forEach { command ->
            AppSecondaryButton(
                text = command,
                onClick = { onCommand(command) },
                enabled = enabled,
                height = 36.dp,
                compact = true,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantMessageBubble(
    message: AssistantChatMessageUi,
    onSuggestionClick: (String) -> Unit,
    onActionClick: (AssistantActionUi) -> Unit,
    onRetryTodoSync: (String) -> Unit,
) {
    val isUser = message.role == "user"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 18.dp,
            ),
            color = if (isUser) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (isUser) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.widthIn(max = ((appContentWidth() - AppPageHorizontalPadding * 2) * 0.88f).coerceAtMost(640.dp)),
        ) {
            SelectionContainer {
                Text(
                    text = message.content,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        message.sources.forEach { source ->
            AssistantSourceCard(source = source, onOpen = { onSuggestionClick(source.destination) })
        }
        if (message.suggestions.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                message.suggestions.forEach { suggestion ->
                    SuggestionChip(
                        suggestion = suggestion,
                        onClick = { onSuggestionClick(suggestion.destination) },
                    )
                }
            }
        }
        if (message.actions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                message.actions.forEach { action ->
                    AssistantActionCard(
                        action,
                        onClick = { onActionClick(action) },
                        onRetryTodoSync = { onRetryTodoSync(action.id) },
                        onOpen = onSuggestionClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantSourceCard(source: AssistantSourceUi, onOpen: () -> Unit) {
    AppPanel(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(source.title, style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(source.status, source.updatedAt?.let { "更新于 $it" }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (source.detail.isNotBlank()) {
                SelectionContainer { Text(source.detail, style = MaterialTheme.typography.bodyMedium) }
            }
            AppSecondaryButton(text = "打开" + source.title, onClick = onOpen, height = 36.dp, compact = true)
        }
    }
}

@Composable
private fun AssistantActionCard(
    action: AssistantActionUi,
    onClick: () -> Unit,
    onRetryTodoSync: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val label = assistantActionLabel(action.action.copy(title = action.editedTitle ?: action.action.title))
    if (action.status == AssistantActionStatus.Ready) {
        AppSecondaryButton(text = label, onClick = onClick, height = 36.dp, compact = true)
        return
    }
    AppPanel(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            action.result?.let { result ->
                Text(
                    result,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (action.status == AssistantActionStatus.Failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (action.status) {
                AssistantActionStatus.Failed -> AppSecondaryButton(text = "重试", onClick = onClick, height = 36.dp, compact = true)
                AssistantActionStatus.PendingSync ->
                    AppSecondaryButton(text = "重试同步", onClick = onRetryTodoSync, height = 36.dp, compact = true)
                AssistantActionStatus.Done -> {
                    val notification = action.action.type == "mark_alerts_read"
                    AppSecondaryButton(
                        text = if (notification) "打开通知中心" else "打开待办",
                        onClick = { onOpen(if (notification) "notifications" else "todos") },
                        height = 36.dp,
                        compact = true,
                    )
                }
                else -> Unit
            }
        }
    }
}

private fun assistantActionLabel(action: AssistantActionItem): String = when (action.type) {
    "create_todo" -> "创建待办「${action.title}」"
    "complete_todo" -> "完成待办「${action.title}」"
    "mark_alerts_read" -> "通知全部标为已读"
    else -> action.title.ifBlank { "执行操作" }
}

@Composable
private fun SuggestionChip(suggestion: AssistantSuggestion, onClick: () -> Unit) {
    AppSecondaryButton(text = suggestion.title, onClick = onClick, height = 36.dp, compact = true)
}

@Composable
private fun AssistantInputBar(
    value: String,
    sending: Boolean,
    backdrop: Backdrop?,
    onValueChange: (String) -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
) {
    val tooLong = value.trim().length > AssistantMessageLimit
    val canSend = !sending && value.isNotBlank() && !tooLong
    val colors = MaterialTheme.colorScheme
    val dark = isAppInDarkTheme()
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppPageHorizontalPadding),
        shape = shape,
        color = if (backdrop != null) Color.Transparent else colors.surface,
        shadowElevation = if (dark) 0.dp else 4.dp,
    ) {
        Box {
            if (backdrop != null) {
                NavigationGlass(backdrop, shape, colors.surface, dark, Modifier.matchParentSize(), strongerTint = true)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .weight(1f)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter &&
                                (event.isCtrlPressed || event.isMetaPressed) && canSend
                            ) {
                                onSend()
                                true
                            } else false
                        },
                    placeholder = "问问今天怎么安排…",
                    clearable = false,
                    singleLine = false,
                    maxLines = 4,
                    containerColor = if (backdrop != null) Color.Transparent else null,
                    errorMessage = if (tooLong) "消息不能超过 $AssistantMessageLimit 字。" else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                )
                AppHeaderIconButton(
                    icon = if (sending) Icons.Outlined.Stop else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (sending) "停止生成" else "发送消息",
                    onClick = if (sending) onStop else onSend,
                    enabled = sending || canSend,
                    size = 48.dp,
                    iconSize = 21.dp,
                    iconTint = if (sending || canSend) colors.onPrimary else colors.onSurfaceVariant,
                    containerColor = if (sending || canSend) colors.primary else colors.surfaceContainerHigh,
                    shape = CircleShape,
                )
            }
        }
    }
}
