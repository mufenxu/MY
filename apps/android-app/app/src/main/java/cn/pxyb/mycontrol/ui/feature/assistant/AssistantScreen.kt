package cn.pxyb.mycontrol.ui.feature.assistant

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.AssistantActionItem
import cn.pxyb.mycontrol.data.AssistantSuggestion
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.clipboard.rememberAppClipboard
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogForm
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppTypingDots
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.filter.AppChoiceRow
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPageBottomSpacing
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.NavigationGlass
import cn.pxyb.mycontrol.ui.components.layout.ProvideAppContentLayout
import cn.pxyb.mycontrol.ui.components.layout.appContentWidth
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.util.DateTimeUtils
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.util.Locale
import kotlinx.coroutines.launch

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
    onRegenerate: () -> Unit,
    onRetryTodoSync: (String) -> Unit,
    onNewConversation: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onUpdateSettings: (AssistantChatSettings) -> Unit,
    onFindTodos: (String) -> List<TodoTask>,
    onExecuteAction: (String, String?, String?) -> Unit,
) {
    var input by rememberSaveable(state.conversationId) { mutableStateOf("") }
    var pendingAction by remember(state.conversationId) { mutableStateOf<AssistantActionUi?>(null) }
    var newConversation by remember(state.conversationId) { mutableStateOf(false) }
    var showHistory by remember(state.conversationId) { mutableStateOf(false) }
    var showSettings by remember(state.conversationId) { mutableStateOf(false) }
    var deletingConversation by remember(state.conversationId) { mutableStateOf<AssistantConversationSummary?>(null) }
    val listState = rememberLazyListState()
    val background = MaterialTheme.colorScheme.background
    val context = LocalContext.current
    val feedback = LocalAppFeedback.current
    val clipboard = rememberAppClipboard()
    val coroutineScope = rememberCoroutineScope()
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
    val lastAssistantId = state.messages.lastOrNull { it.role == "assistant" }?.id
    val lastUserId = state.messages.lastOrNull { it.role == "user" }?.id
    val tailIndex = state.messages.size.coerceAtLeast(1) +
        (if (state.sending || showPartial) 1 else 0) + (if (showFeedback) 1 else 0)
    var followedUser by remember(state.conversationId) { mutableStateOf<String?>(null) }
    val showJumpToBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last == null || last.index < info.totalItemsCount - 1 || last.offset + last.size > info.viewportEndOffset + 48
        }
    }

    // 系统语音合成：用于单条回答朗读与“自动朗读回答”。
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context) {
        var engineRef: TextToSpeech? = null
        val created = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engineRef?.language = Locale.SIMPLIFIED_CHINESE
            }
        }
        engineRef = created
        tts = created
        onDispose {
            tts = null
            created.stop()
            created.shutdown()
        }
    }
    fun speak(text: String) {
        val engine = tts ?: run {
            feedback.show("当前设备暂不支持语音朗读", true)
            return
        }
        val clean = text.trim()
        if (clean.isBlank()) return
        engine.stop()
        engine.language = Locale.SIMPLIFIED_CHINESE
        engine.speak(clean.take(4_000), TextToSpeech.QUEUE_FLUSH, null, "assistant-${System.nanoTime()}")
    }
    var lastAutoSpokenId by remember(state.conversationId) { mutableStateOf(lastAssistantId) }
    LaunchedEffect(lastAssistantId, state.sending, state.settings.autoSpeak) {
        if (lastAssistantId != null && lastAssistantId != lastAutoSpokenId && !state.sending) {
            lastAutoSpokenId = lastAssistantId
            val text = state.messages.lastOrNull { it.id == lastAssistantId }?.content
            if (state.settings.autoSpeak && !text.isNullOrBlank()) speak(text)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!heard.isNullOrBlank()) {
                input = if (input.isBlank()) heard else input + " " + heard
            }
        }
    }
    fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出你的问题")
        }
        runCatching { speechLauncher.launch(intent) }
            .onFailure { feedback.show("当前设备没有可用的语音识别服务", true) }
    }
    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "分享回答")) }
            .onFailure { feedback.show("无法打开分享面板", true) }
    }
    fun copyText(text: String) {
        clipboard.copy(text, "AI 回答", sensitive = false)
        feedback.show("已复制回答", false)
    }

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
                AppHeaderIconButton(
                    Icons.Outlined.Share,
                    "分享当前对话",
                    onClick = {
                        shareText(
                            state.messages.joinToString("\n\n") { message ->
                                (if (message.role == "user") "我：" else "AI 助手：") + message.content
                            },
                        )
                    },
                )
            }
            AppHeaderIconButton(Icons.Outlined.History, "历史对话", onClick = { showHistory = true })
            AppHeaderIconButton(Icons.Outlined.Settings, "助手设置", onClick = { showSettings = true })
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
                            Column(Modifier.fillMaxWidth()) {
                                // 已有对话时快捷指令收成一排横滑胶囊，固定在输入栏上方；空态由欢迎区的卡片网格承担。
                                if (!twoPane && state.messages.isNotEmpty()) {
                                    QuickCommandRow(
                                        commands = state.quickCommands,
                                        onCommand = onSend,
                                        enabled = !state.sending,
                                    )
                                }
                                AssistantInputBar(
                                    value = input,
                                    sending = state.sending,
                                    backdrop = messagesBackdrop,
                                    onValueChange = { input = it },
                                    onVoiceInput = ::startVoiceInput,
                                    onStop = onStop,
                                    onSend = {
                                        val message = input.trim()
                                        if (message.isNotEmpty() && message.length <= AssistantMessageLimit && !state.sending) {
                                            input = ""
                                            onSend(message)
                                        }
                                    },
                                )
                            }
                        }.single().measure(constraints.copy(minHeight = 0))
                        val listBottomPadding = inputBar.height.toDp() + 12.dp
                        val jump = if (showJumpToBottom) {
                            subcompose("jump") {
                                AppSecondaryButton(
                                    text = "回到底部",
                                    onClick = {
                                        coroutineScope.launch { listState.animateScrollToItem(tailIndex) }
                                    },
                                    height = 36.dp,
                                    compact = true,
                                )
                            }.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                        } else null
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
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            AssistantWelcomeHeader(greeting = state.greeting)
                                            if (!twoPane && state.quickCommands.isNotEmpty()) {
                                                QuickCommandSection(
                                                    commands = state.quickCommands,
                                                    onCommand = onSend,
                                                    enabled = !state.sending,
                                                )
                                            }
                                        }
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
                                                onCopy = ::copyText,
                                                onSpeak = ::speak,
                                                onShare = ::shareText,
                                                onRegenerate = onRegenerate.takeIf { message.id == lastAssistantId && !state.sending },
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
                                item(key = "assistant-tail") { Spacer(Modifier.height(1.dp)) }
                            }
                        }.single().measure(constraints)
                        layout(messages.width, messages.height) {
                            messages.placeRelative(0, 0)
                            inputBar.placeRelative(0, messages.height - inputBar.height)
                            jump?.placeRelative(
                                x = (messages.width - jump.width) / 2,
                                y = (messages.height - inputBar.height - jump.height - 8.dp.roundToPx()).coerceAtLeast(0),
                            )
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
                        if (state.conversations.isNotEmpty()) {
                            Text("历史对话", style = MaterialTheme.typography.titleMedium)
                            state.conversations.take(8).forEach { conversation ->
                                AppSecondaryButton(
                                    text = conversation.title,
                                    onClick = { onOpenConversation(conversation.id) },
                                    enabled = !state.sending,
                                    modifier = Modifier.fillMaxWidth(),
                                    height = 36.dp,
                                    compact = true,
                                )
                            }
                        }
                        Text("快捷指令", style = MaterialTheme.typography.titleMedium)
                        state.quickCommands.forEach { command ->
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
            detail = "当前对话会保留在历史记录中，并开启一个新对话。",
            confirmLabel = "新建",
            icon = Icons.Outlined.AddComment,
            onDismiss = { newConversation = false },
            onConfirm = {
                newConversation = false
                onNewConversation()
            },
        )
    }
    deletingConversation?.let { conversation ->
        AppConfirmDialog(
            title = "删除对话",
            detail = "将删除「${conversation.title}」及其全部消息，且无法恢复。",
            confirmLabel = "删除",
            icon = Icons.Outlined.DeleteOutline,
            onDismiss = { deletingConversation = null },
            onConfirm = {
                deletingConversation = null
                onDeleteConversation(conversation.id)
            },
        )
    }
    if (showHistory) {
        AssistantHistoryDialog(
            conversations = state.conversations,
            activeId = state.conversationId,
            enabled = !state.sending,
            onSelect = {
                showHistory = false
                onOpenConversation(it)
            },
            onDelete = { deletingConversation = it },
            onNew = {
                showHistory = false
                newConversation = true
            },
            onDismiss = { showHistory = false },
        )
    }
    if (showSettings) {
        AssistantSettingsDialog(
            settings = state.settings,
            onUpdate = onUpdateSettings,
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun AssistantHistoryDialog(
    conversations: List<AssistantConversationSummary>,
    activeId: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onDelete: (AssistantConversationSummary) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Outlined.History,
        title = "历史对话",
        subtitle = if (conversations.isEmpty()) "暂无历史对话，发一条消息后会自动保存" else "最多保留最近 $AssistantMaxStoredConversations 个对话",
        content = {
            if (conversations.isEmpty()) {
                Text("还没有保存的对话。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    conversations.forEach { conversation ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppSecondaryButton(
                                text = conversation.title + if (conversation.id == activeId) "（当前）" else "",
                                onClick = { onSelect(conversation.id) },
                                enabled = enabled,
                                modifier = Modifier.weight(1f),
                                height = 40.dp,
                            )
                            AppHeaderIconButton(
                                icon = Icons.Outlined.DeleteOutline,
                                contentDescription = "删除对话 ${conversation.title}",
                                onClick = { onDelete(conversation) },
                                enabled = enabled,
                                iconTint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
        footer = {
            AppSecondaryButton(
                text = "新建对话",
                onClick = onNew,
                enabled = true,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.AddComment,
            )
        },
    )
}

@Composable
private fun AssistantSettingsDialog(
    settings: AssistantChatSettings,
    onUpdate: (AssistantChatSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Outlined.Settings,
        title = "助手设置",
        subtitle = "设置只保存在本机，随时可以调整",
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppSwitchRow(
                    title = "发送工作台数据",
                    subtitle = "关闭后只发送问题本身，不上传课表、待办和通知等上下文",
                    checked = settings.sendContext,
                    onCheckedChange = { onUpdate(settings.copy(sendContext = it)) },
                )
                AppChoiceRow(
                    title = "回答风格",
                    choices = listOf(
                        "concise" to "简洁",
                        "balanced" to "均衡",
                        "detailed" to "详细",
                    ),
                    selected = settings.answerStyle,
                    onSelect = { onUpdate(settings.copy(answerStyle = it)) },
                )
                AppSwitchRow(
                    title = "自动朗读回答",
                    subtitle = "回答完成后用系统语音朗读",
                    checked = settings.autoSpeak,
                    onCheckedChange = { onUpdate(settings.copy(autoSpeak = it)) },
                )
            }
        },
    )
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
        "complete_todo", "delete_todo" -> {
            val deleting = proposal.action.type == "delete_todo"
            val matches = remember(proposal.id) { onFindTodos(proposal.action.title) }
            var selected by rememberSaveable(proposal.id) {
                mutableStateOf(proposal.targetId ?: matches.singleOrNull()?.id.orEmpty())
            }
            AppDialogForm(
                title = if (deleting) "删除待办" else "完成待办",
                subtitle = proposal.action.title,
                onDismissRequest = onDismiss,
                onConfirm = { onConfirm(null, selected) },
                confirmText = if (deleting) "确认删除" else "确认完成",
                danger = deleting,
                enabled = matches.any { it.id == selected },
            ) {
                if (matches.isEmpty()) {
                    Text("没有找到这项待办。", style = MaterialTheme.typography.bodyMedium)
                } else if (matches.size > 1) {
                    AppChoiceRow(
                        title = if (deleting) "选择要删除的待办" else "选择要完成的待办",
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
                    Text(
                        if (deleting) "将删除这项待办，删除后无法恢复。" else "将这项待办标记为完成。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
    Surface(
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 6.dp, bottomEnd = 18.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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

/** 空态欢迎区的品牌星芒位：沿用主按钮的纵向微渐变配方，深浅色都读 onPrimary。 */
@Composable
private fun AssistantOrb() {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(62.dp)
            .clip(MaterialTheme.shapes.large)
            .background(
                Brush.linearGradient(
                    listOf(
                        lerp(primary, Color.White, 0.16f),
                        primary,
                        lerp(primary, Color.Black, 0.14f),
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(30.dp),
        )
    }
}

@Composable
private fun AssistantWelcomeHeader(greeting: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AssistantOrb()
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "你好，我是 AI 助手",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Text(
                text = greeting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 快捷指令按语义归类图标与副标题；未知文案回落到通用星芒与「快捷提问」。 */
private fun assistantCommandIcon(command: String): ImageVector = when {
    "下一节" in command -> Icons.Outlined.Place
    "待办" in command -> Icons.Outlined.CheckBox
    "告警" in command || "通知" in command -> Icons.Outlined.NotificationsNone
    "故障" in command || "事件" in command -> Icons.Outlined.WarningAmber
    "备份" in command || "资源" in command -> Icons.Outlined.Storage
    "安排" in command || "日程" in command -> Icons.Outlined.CalendarMonth
    else -> Icons.Outlined.AutoAwesome
}

private fun assistantCommandHint(command: String): String = when {
    "下一节" in command -> "时间 · 教室 · 楼层"
    "待办" in command -> "未完成的待办"
    "告警" in command || "通知" in command -> "未读通知速览"
    "故障" in command || "事件" in command -> "未恢复的事件"
    "备份" in command || "资源" in command -> "最近备份 · 资源到期"
    "明天" in command -> "明日课程与安排"
    "今天怎么安排" in command -> "日程 · 待办 · 提醒"
    "今天有哪些安排" in command -> "今日日程一览"
    else -> "快捷提问"
}

@Composable
private fun QuickCommandSection(commands: List<String>, onCommand: (String) -> Unit, enabled: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "快捷指令",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = "选一项直接开始",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        commands.chunked(2).forEach { pair ->
            if (pair.size == 1) {
                QuickCommandCard(
                    command = pair.first(),
                    wide = true,
                    enabled = enabled,
                    onClick = { onCommand(pair.first()) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { command ->
                        QuickCommandCard(
                            command = command,
                            wide = false,
                            enabled = enabled,
                            onClick = { onCommand(command) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCommandCard(
    command: String,
    wide: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = assistantCommandIcon(command)
    val hint = assistantCommandHint(command)
    AppPanel(onClick = onClick, enabled = enabled, modifier = modifier) {
        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIconTile(
                    icon = icon,
                    tint = MaterialTheme.colorScheme.primary,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = command,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIconTile(
                    icon = icon,
                    tint = MaterialTheme.colorScheme.primary,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = command,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickCommandRow(commands: List<String>, onCommand: (String) -> Unit, enabled: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = AppPageHorizontalPadding, end = AppPageHorizontalPadding, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        commands.forEach { command ->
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
    onCopy: (String) -> Unit = {},
    onSpeak: (String) -> Unit = {},
    onShare: (String) -> Unit = {},
    onRegenerate: (() -> Unit)? = null,
) {
    val isUser = message.role == "user"
    val maxBubbleWidth = ((appContentWidth() - AppPageHorizontalPadding * 2) * 0.88f).coerceAtMost(640.dp)
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isUser) 18.dp else 6.dp,
        bottomEnd = if (isUser) 6.dp else 18.dp,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (isUser) {
            Box(
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(bubbleShape)
                    .background(assistantBubbleBrush())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        } else {
            Surface(
                shape = bubbleShape,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.widthIn(max = maxBubbleWidth),
            ) {
                SelectionContainer {
                    AssistantMarkdownText(
                        text = message.content,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }
        }
        if (!isUser && message.content.isNotBlank() && message.id != "assistant-stream") {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppHeaderIconButton(Icons.Outlined.ContentCopy, "复制回答", onClick = { onCopy(message.content) })
                if (onRegenerate != null) {
                    AppHeaderIconButton(Icons.Outlined.Refresh, "重新生成回答", onClick = onRegenerate)
                }
                AppHeaderIconButton(Icons.AutoMirrored.Outlined.VolumeUp, "朗读回答", onClick = { onSpeak(message.content) })
                AppHeaderIconButton(Icons.Outlined.Share, "分享回答", onClick = { onShare(message.content) })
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

/** 用户气泡沿用主按钮的纵向微渐变：浅色蓝底白字，深色浅蓝底深字。 */
@Composable
private fun assistantBubbleBrush(): Brush {
    val primary = MaterialTheme.colorScheme.primary
    return Brush.verticalGradient(
        listOf(
            lerp(primary, Color.White, 0.085f),
            primary,
            lerp(primary, Color.Black, 0.05f),
        ),
    )
}

@Composable
private fun AssistantSourceCard(source: AssistantSourceUi, onOpen: () -> Unit) {
    AppPanel(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpen)
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = if (source.detail.isBlank()) 12.dp else 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIconTile(
                    icon = assistantSourceIcon(source.destination),
                    tint = MaterialTheme.colorScheme.primary,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = source.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = listOfNotNull(source.status, source.updatedAt?.let { "更新于 $it" }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (source.detail.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = source.detail,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

private fun assistantSourceIcon(destination: String): ImageVector = when (destination) {
    "timetable" -> Icons.Outlined.CalendarMonth
    "todos" -> Icons.Outlined.CheckBox
    "notifications" -> Icons.Outlined.NotificationsNone
    "operations" -> Icons.Outlined.Dns
    else -> Icons.Outlined.AutoAwesome
}

@Composable
private fun AssistantActionCard(
    action: AssistantActionUi,
    onClick: () -> Unit,
    onRetryTodoSync: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val label = assistantActionLabel(action.action.copy(title = action.editedTitle ?: action.action.title))
    AppPanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "建议操作",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            action.result?.let { result ->
                Text(
                    text = result,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (action.status == AssistantActionStatus.Failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (action.status) {
                AssistantActionStatus.Ready -> if (action.action.type == "delete_todo") {
                    AppDangerButton(
                        text = assistantActionButtonLabel(action.action.type),
                        onClick = onClick,
                        height = 40.dp,
                    )
                } else {
                    AppButton(
                        text = assistantActionButtonLabel(action.action.type),
                        onClick = onClick,
                        height = 40.dp,
                    )
                }
                AssistantActionStatus.Failed -> AppButton(text = "重试", onClick = onClick, height = 40.dp)
                AssistantActionStatus.PendingSync ->
                    AppSecondaryButton(text = "重试同步", onClick = onRetryTodoSync, height = 40.dp)
                AssistantActionStatus.Done -> {
                    val notification = action.action.type == "mark_alerts_read"
                    AppSecondaryButton(
                        text = if (notification) "打开通知中心" else "打开待办",
                        onClick = { onOpen(if (notification) "notifications" else "todos") },
                        height = 40.dp,
                    )
                }
                else -> Unit
            }
        }
    }
}

private fun assistantActionButtonLabel(type: String): String = when (type) {
    "create_todo" -> "添加待办"
    "complete_todo" -> "标记完成"
    "delete_todo" -> "删除待办"
    "mark_alerts_read" -> "标为已读"
    else -> "去确认"
}

private fun assistantActionLabel(action: AssistantActionItem): String = when (action.type) {
    "create_todo" -> "创建待办「${action.title}」"
    "complete_todo" -> "完成待办「${action.title}」"
    "delete_todo" -> "删除待办「${action.title}」"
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
    onVoiceInput: () -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
) {
    val tooLong = value.trim().length > AssistantMessageLimit
    val canSend = !sending && value.isNotBlank() && !tooLong
    val active = sending || canSend
    val colors = MaterialTheme.colorScheme
    val dark = isAppInDarkTheme()
    val shape = RoundedCornerShape(28.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor = when {
        tooLong -> colors.error
        focused -> colors.primary.copy(alpha = 0.78f)
        else -> colors.outlineVariant
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppPageHorizontalPadding)
                .drawBehind {
                    // 聚焦时在胶囊外缘铺一圈主色柔光，对应设计稿的 4dp 聚焦光环。
                    if (focused && !tooLong) {
                        val ring = 4.dp.toPx()
                        drawRoundRect(
                            color = colors.primary.copy(alpha = if (dark) 0.16f else 0.13f),
                            topLeft = Offset(-ring / 2f, -ring / 2f),
                            size = Size(size.width + ring, size.height + ring),
                            cornerRadius = CornerRadius(28.dp.toPx() + ring / 2f, 28.dp.toPx() + ring / 2f),
                            style = Stroke(width = ring),
                        )
                    }
                },
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = shape,
                color = if (backdrop != null) Color.Transparent else colors.surface,
                shadowElevation = if (dark) 0.dp else 4.dp,
            ) {
                Box(Modifier.fillMaxWidth()) {
                    if (backdrop != null) {
                        NavigationGlass(backdrop, shape, colors.surface, dark, Modifier.matchParentSize(), strongerTint = true)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        if (!sending) {
                            AppHeaderIconButton(
                                icon = Icons.Outlined.Mic,
                                contentDescription = "语音输入",
                                onClick = onVoiceInput,
                                enabled = true,
                                size = 40.dp,
                                iconSize = 20.dp,
                                iconTint = colors.onSurfaceVariant,
                            )
                        }
                        // 无边框内嵌输入：占满胶囊中段，随 1–4 行文本增高，两侧圆形按钮始终贴底对齐。
                        BasicTextField(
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
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            minLines = 1,
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                            interactionSource = interactionSource,
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (value.isEmpty()) {
                                        Text(
                                            text = "问问今天怎么安排…",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        AppHeaderIconButton(
                            icon = if (sending) Icons.Outlined.Stop else Icons.Filled.ArrowUpward,
                            contentDescription = if (sending) "停止生成" else "发送消息",
                            onClick = if (sending) onStop else onSend,
                            enabled = active,
                            size = 44.dp,
                            iconSize = 20.dp,
                            iconTint = if (active) colors.onPrimary else colors.onSurfaceVariant.copy(alpha = 0.72f),
                            containerColor = if (active) colors.primary else colors.surfaceContainerHigh,
                        )
                    }
                    // 细描边压在玻璃层上方：常态发丝边，聚焦转主色，超长转错误色。
                    Box(Modifier.matchParentSize().border(1.dp, borderColor, shape))
                }
            }
        }
        if (tooLong) {
            Text(
                text = "消息不能超过 $AssistantMessageLimit 字。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.padding(
                    start = AppPageHorizontalPadding + 16.dp,
                    end = AppPageHorizontalPadding + 16.dp,
                    top = 4.dp,
                ),
            )
        }
    }
}
