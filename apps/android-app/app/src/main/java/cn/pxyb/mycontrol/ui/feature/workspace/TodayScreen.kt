package cn.pxyb.mycontrol.ui.feature.workspace

import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material.icons.outlined.Refresh
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Box
import cn.pxyb.mycontrol.ui.components.layout.appPageContentPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.feature.agenda.AgendaUiState
import cn.pxyb.mycontrol.ui.feature.agenda.agendaItems
import cn.pxyb.mycontrol.data.CampusCourse
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppSkeletonList
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount
import cn.pxyb.mycontrol.ui.components.layout.appGridItems
import cn.pxyb.mycontrol.ui.components.layout.appContentWidth
import cn.pxyb.mycontrol.ui.components.layout.ProvideAppContentLayout
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.feature.campus.CampusOverviewSection
import cn.pxyb.mycontrol.ui.feature.campus.timetable.CourseCard
import cn.pxyb.mycontrol.ui.feature.campus.timetable.TermTimetable
import cn.pxyb.mycontrol.ui.feature.todos.TodoCard
import cn.pxyb.mycontrol.ui.feature.todos.TodoEditorDialog
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.sectionError
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val TODO_DELETE_UNDO_WINDOW_MS = 5_000L

private enum class CampusWorkspaceSection { Today, Timetable, Campus, Todos }

@Composable
fun TodayScreen(
    state: TodayUiState,
    agendaState: AgendaUiState,
    onRefreshAgenda: () -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSaveTodo: (TodoTask) -> Unit,
    onToggleTodo: (String) -> Unit,
    onDeleteTodo: (String) -> Unit,
    onSyncCalendar: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenFreeClassrooms: () -> Unit,
    onOpenReservation: () -> Unit,
    onOpenLibrarySeatReservation: () -> Unit,
    onOpenWaterValve: () -> Unit,
    onOpenChaoxing: () -> Unit,
    onOpenSchoolAccountLogin: () -> Unit = {},
    onConsumeSharedDraft: () -> Unit,
    onOpenFeature: (String) -> Unit = {},
    initialSection: WorkspaceDestination = WorkspaceDestination.Today,
    onSectionChange: (WorkspaceDestination) -> Unit = {},
    searchTarget: cn.pxyb.mycontrol.ui.feature.search.GlobalSearchItem? = null,
    onSearchTargetConsumed: () -> Unit = {},
) {
    var editingTodoId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingTodo = state.todoSnapshot.tasks.firstOrNull { it.id == editingTodoId }
    var addingTodo by rememberSaveable { mutableStateOf(false) }
    // 删除先在界面上隐藏，5 秒内可撤销；超时或离开页面时才真正提交。
    var pendingDeleteTodoId by remember { mutableStateOf<String?>(null) }
    val pendingDeleteTodo = state.todoSnapshot.tasks.firstOrNull { it.id == pendingDeleteTodoId }
    val visibleTodos = state.todoSnapshot.tasks.filterNot { it.id == pendingDeleteTodoId }
    val currentOnDeleteTodo by rememberUpdatedState(onDeleteTodo)
    LaunchedEffect(pendingDeleteTodoId) {
        val id = pendingDeleteTodoId ?: return@LaunchedEffect
        kotlinx.coroutines.delay(TODO_DELETE_UNDO_WINDOW_MS)
        if (pendingDeleteTodoId == id) {
            pendingDeleteTodoId = null
            currentOnDeleteTodo(id)
        }
    }
    DisposableEffect(Unit) {
        onDispose { pendingDeleteTodoId?.let { currentOnDeleteTodo(it) } }
    }
    val queueTodoDelete: (String) -> Unit = { id ->
        pendingDeleteTodoId?.takeIf { it != id }?.let { currentOnDeleteTodo(it) }
        pendingDeleteTodoId = id
    }
    var confirmCalendarSync by remember { mutableStateOf(false) }
    var campusSection by rememberSaveable(initialSection) {
        mutableStateOf(when (initialSection) {
            WorkspaceDestination.Timetable -> CampusWorkspaceSection.Timetable
            WorkspaceDestination.Campus -> CampusWorkspaceSection.Campus
            WorkspaceDestination.Todos -> CampusWorkspaceSection.Todos
            else -> CampusWorkspaceSection.Today
        })
    }
    var selectedDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val visibleDestination = when (campusSection) {
        CampusWorkspaceSection.Today -> WorkspaceDestination.Today
        CampusWorkspaceSection.Timetable -> WorkspaceDestination.Timetable
        CampusWorkspaceSection.Campus -> WorkspaceDestination.Campus
        CampusWorkspaceSection.Todos -> WorkspaceDestination.Todos
    }
    val sections = when (campusSection) {
        CampusWorkspaceSection.Timetable -> listOf(cn.pxyb.mycontrol.ui.DataSection.Campus)
        CampusWorkspaceSection.Todos -> listOf(cn.pxyb.mycontrol.ui.DataSection.Todos)
        CampusWorkspaceSection.Campus -> listOf(cn.pxyb.mycontrol.ui.DataSection.CampusGpa, cn.pxyb.mycontrol.ui.DataSection.CampusLife, cn.pxyb.mycontrol.ui.DataSection.CampusEnergy, cn.pxyb.mycontrol.ui.DataSection.CampusFreeClassrooms)
        CampusWorkspaceSection.Today -> listOf(cn.pxyb.mycontrol.ui.DataSection.Campus, cn.pxyb.mycontrol.ui.DataSection.Todos, cn.pxyb.mycontrol.ui.DataSection.Resources)
    }.mapNotNull { state.sectionLoadStates[it] }
    val refreshing = sections.any { it.refreshing }
    val sectionError = sections.mapNotNull { it.error }.firstOrNull()
    val cachedAtMillis = sections.filter { it.fromCache }.mapNotNull { it.cachedAtMillis }.minOrNull()
    LaunchedEffect(campusSection) {
        onSectionChange(visibleDestination)
        if (campusSection == CampusWorkspaceSection.Today) onRefreshAgenda()
    }
    LaunchedEffect(searchTarget, state.todoSnapshot.tasks) {
        if (searchTarget?.destination == cn.pxyb.mycontrol.ui.feature.search.SearchDestination.Todos) {
            val task = state.todoSnapshot.tasks.firstOrNull { it.id == searchTarget.focusId } ?: return@LaunchedEffect
            campusSection = CampusWorkspaceSection.Todos
            editingTodoId = task.id
            onSearchTargetConsumed()
        }
    }
    val refreshWorkspace = {
        onRefresh()
        if (campusSection == CampusWorkspaceSection.Today) onRefreshAgenda()
    }
    LaunchedEffect(state.sharedTodoDraft) {
        if (!state.sharedTodoDraft.isNullOrBlank()) {
            editingTodoId = null
            addingTodo = true
        }
    }
    val week = remember(state.timetable?.currentCalendarText) {
        Regex("第(\\d+)周").find(state.timetable?.currentCalendarText.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
    val currentDate = LocalDate.now()
    val tomorrowDate = currentDate.plusDays(1)
    val today = currentDate.dayOfWeek.value
    val tomorrow = tomorrowDate.dayOfWeek.value
    val currentWeek = week
    val tomorrowWeek = if (today == 7 && currentWeek != null) currentWeek + 1 else currentWeek

    val courses = remember(state.timetable, currentWeek, today) {
        state.timetable?.courses.orEmpty()
            .filter { it.day == today && (currentWeek == null || it.weeks.isEmpty() || currentWeek in it.weeks) }
            .sortedBy(CampusCourse::startSection)
    }
    val tomorrowCourses = remember(state.timetable, tomorrowWeek, tomorrow) {
        state.timetable?.courses.orEmpty()
            .filter { it.day == tomorrow && (tomorrowWeek == null || it.weeks.isEmpty() || tomorrowWeek in it.weeks) }
            .sortedBy(CampusCourse::startSection)
    }
    val tomorrowDayName = when (tomorrow) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "明日"
    }
    val activeTodos = remember(visibleTodos) {
        visibleTodos.filterNot(TodoTask::completed)
    }
    val expiringResources = remember(state.resourceExpiries, currentDate) {
        state.resourceExpiries.mapNotNull { resource ->
            val date = runCatching { LocalDate.parse(resource.expiresAt) }.getOrNull() ?: return@mapNotNull null
            val days = ChronoUnit.DAYS.between(currentDate, date).toInt()
            (resource to days).takeIf { days <= maxOf(60, resource.advanceNoticeDays) }
        }.sortedBy { it.second }
    }
    if (searchTarget?.id?.startsWith("resource:") == true) {
        state.resourceExpiries.firstOrNull { it.id == searchTarget.focusId }?.let { resource ->
            cn.pxyb.mycontrol.ui.components.dialog.AppDialog(
                title = resource.name,
                subtitle = "搜索定位 · 资源到期",
                onDismissRequest = onSearchTargetConsumed,
                footer = { cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton(text = "关闭", onClick = onSearchTargetConsumed) },
            ) {
                Text("${resource.type} · 到期时间：${resource.expiresAt}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    val isTablet = useTwoPaneLayout()
    val pageListState = rememberLazyListState()
    val attentionListState = rememberLazyListState()
    LaunchedEffect(searchTarget) {
        if (searchTarget?.destination == cn.pxyb.mycontrol.ui.feature.search.SearchDestination.Timetable) {
            campusSection = CampusWorkspaceSection.Timetable
            pageListState.scrollToItem(0)
        }
    }
    val recordColumns = adaptiveGridColumnCount(
        appContentWidth() - AppPageHorizontalPadding * 2,
        androidx.compose.ui.platform.LocalDensity.current.fontScale, 360.dp, 2,
    )
    val timetableState = rememberSaveableStateHolder()
    val workspaceTabs: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            listOf(
                CampusWorkspaceSection.Today to "日程",
                CampusWorkspaceSection.Todos to "个人待办",
                CampusWorkspaceSection.Timetable to "课表",
                CampusWorkspaceSection.Campus to "校园服务",
            ).forEach { (section, label) ->
                AppFilterChip(label = label, selected = campusSection == section, onClick = { campusSection = section })
            }
        }
    }
    val timetableContent: @Composable (Modifier, Boolean) -> Unit = { modifier, bounded ->
        timetableState.SaveableStateProvider("timetable") {
            TermTimetable(
                courses = state.timetable?.courses.orEmpty(),
                currentCalendarText = state.timetable?.currentCalendarText,
                schoolCalendar = state.timetable?.schoolCalendar,
                modifier = modifier,
                bounded = bounded,
                focusedCourseId = searchTarget?.takeIf { it.destination == cn.pxyb.mycontrol.ui.feature.search.SearchDestination.Timetable }?.focusId,
                onFocusConsumed = onSearchTargetConsumed,
            )
        }
    }
    val wideTimetable = campusSection == CampusWorkspaceSection.Timetable && isTablet

    val todoItems: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        item(key = "todos-title", contentType = "section") {
            AppSectionHeader(
                title = "${activeTodos.size} 项未完成",
                trailing = {
                    IconButton(onClick = { addingTodo = true }) {
                        Icon(Icons.Outlined.Add, contentDescription = "添加待办")
                    }
                },
            )
        }
        if (visibleTodos.isEmpty()) {
            item(key = "todos-empty", contentType = "empty") {
                AppPanel(onClick = { addingTodo = true }) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIconTile(Icons.Outlined.Add, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
                        Column {
                            Text("添加第一项待办", style = MaterialTheme.typography.titleMedium)
                            Text("支持截止时间、优先级、重复和课程关联", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            appGridItems(visibleTodos, recordColumns, TodoTask::id, "todo", animateRows = true) { task ->
                TodoCard(task, onToggleTodo, { editingTodoId = task.id }, queueTodoDelete)
            }
        }
    }

    @Composable
    fun featureLinks() {
        val routes = cn.pxyb.mycontrol.ui.navigation.AppRoute
        val entries = if (campusSection == CampusWorkspaceSection.Campus) listOf("电费账单与提醒" to routes.Energy, "成绩与学分" to routes.Grades)
            else listOf("截图转待办" to routes.Screenshot, "学习计时" to routes.Study)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            entries.forEach { (label, route) ->
                cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton(text = label, onClick = { onOpenFeature(route) })
            }
        }
    }

    val workspaceSubtitle = listOfNotNull(
            state.timetable?.currentCalendarText?.takeIf(String::isNotBlank),
            "${courses.size} 节课",
            "${activeTodos.size} 项待办",
        ).joinToString(" · ")

    val workspaceHeaderContent: LazyListScope.() -> Unit = {
        if (cachedAtMillis != null || state.pendingTodoMutations > 0) {
            item(key = "today-offline", contentType = "banner") {
                AppFeedbackBanner(
                    message = if (state.pendingTodoMutations > 0) {
                        "${state.pendingTodoMutations} 项更改已保存在本机，联网后自动同步。"
                    } else {
                        "当前展示缓存，更新于 ${cn.pxyb.mycontrol.util.DateTimeUtils.formatStandardTime(cachedAtMillis)}。${if (refreshing) "正在获取最新数据。" else "联网后将自动更新。"}"
                    },
                    type = AppFeedbackType.Info,
                    showCloseButton = false,
                )
            }
        }
        sectionError?.let { message ->
            item(key = "today-error", contentType = "banner") {
                AppFeedbackBanner("部分今日数据暂不可用：$message", error = true, onRetry = refreshWorkspace)
            }
        }

        item(key = "workspace-sections", contentType = "filter") {
            workspaceTabs()
        }
        item(key = "workspace-features") { featureLinks() }
    }

    val agendaContent: LazyListScope.() -> Unit = {
        agendaItems(
            state = agendaState,
            timetable = state.timetable,
            todos = visibleTodos,
            date =LocalDate.parse(selectedDate),
            onDateChange = { selectedDate = it.toString() },
            onRefresh = refreshWorkspace,
            onOpen = { kind ->
                when (kind) {
                    "课程" -> campusSection = CampusWorkspaceSection.Timetable
                    "研讨间" -> onOpenReservation()
                    "座位" -> onOpenLibrarySeatReservation()
                    else -> campusSection = CampusWorkspaceSection.Todos
                }
            },
            wide = isTablet,
        )
        item(key = "todo-actions") {
            cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton(
                text = "添加待办",
                onClick = { addingTodo = true },
            )
        }
    }

    val attentionContent: LazyListScope.() -> Unit = {
        // 🌟 明日课程预告
        item(key = "tomorrow-courses-title", contentType = "section") {
            AppSectionHeader(
                title = "明日课程预告",
                subtitle = if (tomorrowCourses.isNotEmpty()) {
                    "第${tomorrowWeek ?: currentWeek ?: 1}周 · $tomorrowDayName (共 ${tomorrowCourses.size} 节)"
                } else {
                    "$tomorrowDayName 暂无排课"
                },
            )
        }
        if (tomorrowCourses.isEmpty()) {
            item(key = "tomorrow-courses-empty", contentType = "empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppIconTile(
                            icon = Icons.Outlined.CheckCircle,
                            tint = ColorTokens.Green.foreground,
                            background = ColorTokens.Green.container,
                            modifier = Modifier.size(34.dp),
                        )
                        Column {
                            Text(
                                "明天暂无排课",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            )
                            Text(
                                "可以提前规划自主学习或处理个人待办",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        } else {
            items(tomorrowCourses, key = { "tomorrow-${it.id}" }, contentType = { "course-tomorrow" }) { course ->
                CourseCard(
                    course = course,
                    selectedWeek = tomorrowWeek,
                    tag = "明日",
                )
            }
        }

        item(key = "attention-title", contentType = "section") {
            AppSectionHeader(title = "需要处理", subtitle = "系统提醒统一进入通知中心")
        }
        item(key = "attention-cards", contentType = "card") {
            AttentionCard(
                label = "系统通知",
                value = state.unreadAlerts,
                onClick = onOpenNotifications,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (expiringResources.isNotEmpty()) {
            item(key = "expiring-title", contentType = "section") {
                AppSectionHeader(title = "即将到期", subtitle = "脱敏资源摘要，不包含密码或连接凭据")
            }
            items(
                items = expiringResources.take(6),
                key = { it.first.id },
                contentType = { "resource-expiry" },
            ) { (resource, days) ->
                ResourceExpiryCard(resource, days)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    AppSubPage(
        title = when (campusSection) {
            CampusWorkspaceSection.Today -> "日程"
            CampusWorkspaceSection.Timetable -> "课表"
            CampusWorkspaceSection.Campus -> "校园服务"
            CampusWorkspaceSection.Todos -> "个人待办"
        },
        subtitle = workspaceSubtitle,
        listState = pageListState,
        body = if (isTablet && campusSection == CampusWorkspaceSection.Today) ({ topPadding ->
            Row(Modifier.fillMaxSize()) {
                ProvideAppContentLayout(Modifier.weight(1.6f).fillMaxHeight()) {
                    AppSubPage(
                        title = "日程", onBack = onBack,
                        showHeader = false, showBack = false,
                        contentPadding = PaddingValues(top = topPadding),
                        subtitle = workspaceSubtitle, listState = pageListState,
                        refreshing = refreshing || agendaState.loading,
                        onRefresh = refreshWorkspace,
                    ) {
                        workspaceHeaderContent()
                        agendaContent()
                    }
                }
                ProvideAppContentLayout(Modifier.weight(1f).fillMaxHeight()) {
                    AppSubPage(
                        title = "日程提醒", onBack = onBack,
                        showHeader = false, showBack = false,
                        contentPadding = PaddingValues(top = topPadding),
                        listState = attentionListState,
                        content = attentionContent,
                    )
                }
            }
        }) else null,
        contentPadding = contentPadding,
        onBack = onBack,
        refreshing = refreshing || (campusSection == CampusWorkspaceSection.Today && agendaState.loading),
        onRefresh = refreshWorkspace,
        actions = {
            if (wideTimetable) {
                AppHeaderIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新课表",
                    onClick = onRefresh,
                    loading = refreshing,
                )
            }
            if (campusSection == CampusWorkspaceSection.Today || campusSection == CampusWorkspaceSection.Timetable) {
                AppHeaderIconButton(
                    icon = Icons.Outlined.CalendarMonth,
                    contentDescription = "同步到 Android 日历",
                    onClick = { confirmCalendarSync = true },
                    enabled = !state.calendarSyncing,
                    loading = state.calendarSyncing,
                )
            }
        },
    ) {
        workspaceHeaderContent()

        when (campusSection) {
            CampusWorkspaceSection.Today -> {
                agendaContent()
                attentionContent()
            }
            CampusWorkspaceSection.Todos -> todoItems()
            CampusWorkspaceSection.Timetable -> item(key = "timetable", contentType = "workspace") {
                timetableContent(Modifier, false)
            }
            CampusWorkspaceSection.Campus -> item(key = "campus-overview", contentType = "workspace") {
                CampusOverviewSection(
                    overview = state.campusOverview,
                    onOpenFreeClassrooms = onOpenFreeClassrooms,
                    onOpenReservation = onOpenReservation,
                    onOpenLibrarySeatReservation = onOpenLibrarySeatReservation,
                    onOpenWaterValve = onOpenWaterValve,
                    onOpenChaoxing = onOpenChaoxing,
                    onOpenSchoolAccountLogin = onOpenSchoolAccountLogin,
                )
            }
        }
    }
        pendingDeleteTodo?.let { task ->
            AppFeedbackBanner(
                message = "已删除「${task.title}」",
                type = AppFeedbackType.Success,
                onRetry = { pendingDeleteTodoId = null },
                retryText = "撤销",
                showCloseButton = false,
                autoDismissDurationMillis = null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(appPageContentPadding(contentPadding, bottomSpacing = 12.dp, topPadding = 0.dp)),
            )
        }
    }

    if (confirmCalendarSync) {
        AppConfirmDialog(
            title = "同步到系统日历？",
            detail = "将用当前课表、待办和到期提醒重新生成 MY 日历中的日程，在系统日历中对这些日程的手动修改会被覆盖。",
            confirmLabel = "确认同步",
            icon = Icons.Outlined.CalendarMonth,
            danger = true,
            busy = state.calendarSyncing,
            onDismiss = { confirmCalendarSync = false },
            onConfirm = { confirmCalendarSync = false; onSyncCalendar() },
        )
    }
    if (addingTodo || editingTodo != null) {
        TodoEditorDialog(
            task = editingTodo,
            initialTitle = if (editingTodo == null) state.sharedTodoDraft.orEmpty() else "",
            courses = state.timetable?.courses.orEmpty().distinctBy(CampusCourse::id),
            onDismiss = {
                addingTodo = false
                editingTodoId = null
                onConsumeSharedDraft()
            },
            onSave = {
                onSaveTodo(it)
                addingTodo = false
                editingTodoId = null
                onConsumeSharedDraft()
            },
        )
    }
}
