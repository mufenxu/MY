package cn.pxyb.mycontrol.ui.feature.workspace

import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.material.icons.outlined.Refresh
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import androidx.compose.material.icons.outlined.Build
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.feature.agenda.AgendaSource
import cn.pxyb.mycontrol.ui.feature.agenda.agendaCourseWeek
import cn.pxyb.mycontrol.ui.feature.agenda.agendaTime
import cn.pxyb.mycontrol.ui.feature.agenda.buildAgenda
import cn.pxyb.mycontrol.ui.feature.campus.timetable.CourseDetailDialog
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import cn.pxyb.mycontrol.ui.components.layout.appPageContentPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.feature.agenda.AgendaUiState
import cn.pxyb.mycontrol.ui.feature.agenda.agendaItems
import cn.pxyb.mycontrol.data.CampusCourse
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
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
import cn.pxyb.mycontrol.ui.feature.campus.timetable.CourseCard
import cn.pxyb.mycontrol.ui.feature.campus.timetable.TermTimetable
import cn.pxyb.mycontrol.ui.feature.todos.TodoCard
import cn.pxyb.mycontrol.ui.feature.todos.TodoEditorDialog
import cn.pxyb.mycontrol.ui.feature.todos.TodoEditorSave
import cn.pxyb.mycontrol.ui.navigation.AppRoute
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import cn.pxyb.mycontrol.ui.components.feedback.AppUndoBanner
import cn.pxyb.mycontrol.ui.components.feedback.rememberAppPendingRemoval


private enum class WorkspaceSection { Today, Timetable, Todos }

@Composable
fun TodayScreen(
    state: TodayUiState,
    agendaState: AgendaUiState,
    onRefreshAgenda: () -> Unit,
    onRetryAgenda: (AgendaSource) -> Unit,
    onRetrySection: (DataSection) -> Unit,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    editorSave: TodoEditorSave?,
    onSaveTodo: (TodoTask, String) -> Unit,
    onToggleTodo: (String) -> Unit,
    onDeleteTodo: (String) -> Unit,
    onSyncCalendar: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenReservation: () -> Unit,
    onOpenLibrarySeatReservation: () -> Unit,
    onConsumeSharedDraft: () -> Unit,
    onOpenFeature: (String) -> Unit = {},
    initialSection: WorkspaceDestination = WorkspaceDestination.Today,
    onSectionChange: (WorkspaceDestination) -> Unit = {},
    searchTarget: cn.pxyb.mycontrol.ui.feature.search.GlobalSearchItem? = null,
    onSearchTargetConsumed: () -> Unit = {},
) {
    var editingTodoId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingTodo = remember(state.todoSnapshot.tasks, editingTodoId) {
        state.todoSnapshot.tasks.firstOrNull { it.id == editingTodoId }
    }
    var addingTodo by rememberSaveable { mutableStateOf(false) }
    val pendingRemoval = rememberAppPendingRemoval()
    val pendingDeleteTodo = remember(state.todoSnapshot.tasks, pendingRemoval.id) {
        state.todoSnapshot.tasks.firstOrNull { it.id == pendingRemoval.id }
    }
    val visibleTodos = remember(state.todoSnapshot.tasks, pendingRemoval.id) {
        state.todoSnapshot.tasks.filterNot { it.id == pendingRemoval.id }
    }
    val queueTodoDelete: (String) -> Unit = { pendingRemoval.stage(it, onDeleteTodo) }
    var showTools by rememberSaveable { mutableStateOf(false) }
    if (showTools) AppDialog(title = "日程工具", onDismissRequest = { showTools = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("截图转待办" to AppRoute.Screenshot, "学习计时" to AppRoute.Study).forEach { (name, route) ->
                cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton(name, onClick = {
                    showTools = false
                    onOpenFeature(route)
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    var confirmCalendarSync by remember { mutableStateOf(false) }
    var workspaceSection by rememberSaveable(initialSection) {
        mutableStateOf(when (initialSection) {
            WorkspaceDestination.Timetable -> WorkspaceSection.Timetable
            WorkspaceDestination.Todos -> WorkspaceSection.Todos
            else -> WorkspaceSection.Today
        })
    }
    var selectedDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val visibleDestination = when (workspaceSection) {
        WorkspaceSection.Today -> WorkspaceDestination.Today
        WorkspaceSection.Timetable -> WorkspaceDestination.Timetable
        WorkspaceSection.Todos -> WorkspaceDestination.Todos
    }
    val sectionKeys = when (workspaceSection) {
        WorkspaceSection.Timetable -> listOf(DataSection.Campus)
        WorkspaceSection.Todos -> listOf(DataSection.Todos)
        WorkspaceSection.Today -> listOf(DataSection.Campus, DataSection.Todos, DataSection.Resources)
    }
    val sections = sectionKeys.mapNotNull { state.sectionLoadStates[it] }
    val refreshing = sections.any { it.refreshing }
    val cachedAtMillis = remember(sections) { sections.filter { it.fromCache }.mapNotNull { it.cachedAtMillis }.minOrNull() }
    LaunchedEffect(workspaceSection) {
        onSectionChange(visibleDestination)
        if (workspaceSection == WorkspaceSection.Today) onRefreshAgenda()
    }
    LaunchedEffect(searchTarget, state.todoSnapshot.tasks) {
        if (searchTarget?.destination == cn.pxyb.mycontrol.ui.feature.search.SearchDestination.Todos) {
            val task = state.todoSnapshot.tasks.firstOrNull { it.id == searchTarget.focusId } ?: return@LaunchedEffect
            workspaceSection = WorkspaceSection.Todos
            editingTodoId = task.id
            onSearchTargetConsumed()
        }
    }
    val refreshWorkspace = {
        onRefresh()
        if (workspaceSection == WorkspaceSection.Today) onRefreshAgenda()
    }
    LaunchedEffect(state.sharedTodoDraft) {
        if (initialSection != WorkspaceDestination.Timetable && !state.sharedTodoDraft.isNullOrBlank()) {
            editingTodoId = null
            addingTodo = true
        }
    }
    val currentDate = LocalDate.now()
    val date = remember(selectedDate) { LocalDate.parse(selectedDate) }
    val inAgenda = workspaceSection == WorkspaceSection.Today
    val entries = remember(inAgenda, date, currentDate, state.timetable, visibleTodos, agendaState.rooms, agendaState.seats) {
        if (inAgenda) buildAgenda(date, state.timetable, visibleTodos, agendaState.rooms, agendaState.seats) else emptyList()
    }
    var selectedEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    selectedEntryId?.let { id ->
        val entry = entries.firstOrNull { it.id == id }
        val dismiss = { selectedEntryId = null }
        if (entry == null) {
            LaunchedEffect(id) { dismiss() }
        } else if (id.startsWith("course:")) {
            state.timetable?.let { timetable ->
                timetable.courses.firstOrNull { "course:${it.id}:$date" == id }?.let { course ->
                    CourseDetailDialog(course, agendaCourseWeek(timetable, date) ?: 0, dismiss)
                }
            }
        } else {
            val room = agendaState.rooms.firstOrNull { "room:${it.id}" == id }
            val seat = agendaState.seats.firstOrNull { "seat:${it.id}" == id }
            AppDialog(
                title = entry.title, subtitle = "${entry.kind}预约详情", onDismissRequest = dismiss,
                footer = {
                    AppDialogPrimaryButton("管理预约", onClick = {
                        dismiss()
                        if (room != null) onOpenReservation() else onOpenLibrarySeatReservation()
                    }, modifier = Modifier.fillMaxWidth())
                },
            ) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AppDetailRow("日期", date.toString())
                    AppDetailRow("时间", "${agendaTime(entry.start)} – ${agendaTime(entry.end)}")
                    if (entry.location.isNotBlank()) AppDetailRow("地点", entry.location)
                    AppDetailRow("状态", room?.statusText ?: seat?.statusText.orEmpty())
                    seat?.message?.takeIf(String::isNotBlank)?.let { AppDetailRow("说明", it) }
                    agendaState.sourceErrors[if (room != null) AgendaSource.Rooms else AgendaSource.Seats]?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    val tomorrowDate = date.plusDays(1)
    val tomorrowWeek = state.timetable?.let { agendaCourseWeek(it, tomorrowDate) }
    val tomorrowCourses = remember(inAgenda, state.timetable, tomorrowDate, tomorrowWeek) {
        if (!inAgenda) emptyList() else state.timetable?.courses.orEmpty()
            .filter { it.day == tomorrowDate.dayOfWeek.value && (it.weeks.isEmpty() || tomorrowWeek != null && tomorrowWeek in it.weeks) }
            .sortedBy(CampusCourse::startSection)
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
    val agendaListState = rememberLazyListState()
    val todoListState = rememberLazyListState()
    val timetableListState = rememberLazyListState()
    val pageListState = when (workspaceSection) {
        WorkspaceSection.Today -> agendaListState
        WorkspaceSection.Todos -> todoListState
        WorkspaceSection.Timetable -> timetableListState
    }
    val attentionListState = rememberLazyListState()
    LaunchedEffect(searchTarget) {
        if (initialSection == WorkspaceDestination.Timetable &&
            searchTarget?.destination == cn.pxyb.mycontrol.ui.feature.search.SearchDestination.Timetable
        ) {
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
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            listOf(
                WorkspaceSection.Today to "日程",
                WorkspaceSection.Todos to "个人待办",
            ).forEach { (section, label) ->
                AppFilterChip(label = label, selected = workspaceSection == section, onClick = { workspaceSection = section })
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
    val wideTimetable = workspaceSection == WorkspaceSection.Timetable && isTablet

    val todoItems: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        item(key = "todos-title", contentType = "section") {
            AppSectionHeader(
                title = "${activeTodos.size} 项未完成",
                trailing = {
                    AppHeaderIconButton(icon = Icons.Outlined.Add, contentDescription = "添加待办", onClick = { addingTodo = true })
                },
            )
        }
        val todoLoad = state.sectionLoadStates[DataSection.Todos]
        if (visibleTodos.isEmpty() && todoLoad?.refreshing == true && todoLoad.updatedAtMillis == null) {
            item(key = "todos-loading") { AppSkeletonList() }
        } else if (visibleTodos.isEmpty() && todoLoad?.error == null) {
            item(key = "todos-empty", contentType = "empty") {
                AppPanel(onClick = { addingTodo = true }) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIconTile(Icons.Outlined.Add, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
                        Text("添加第一项待办", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        } else {
            appGridItems(visibleTodos, recordColumns, TodoTask::id, "todo", animateRows = true) { task ->
                TodoCard(task, onToggleTodo, { editingTodoId = task.id }, queueTodoDelete)
            }
        }
    }

    val workspaceSubtitle = when (workspaceSection) {
        WorkspaceSection.Timetable -> state.timetable?.currentCalendarText.orEmpty()
        WorkspaceSection.Todos -> ""
        WorkspaceSection.Today -> "${date.monthValue}月${date.dayOfMonth}日 · ${entries.count { it.kind == "课程" }} 节课 · ${entries.count { it.kind == "待办截止" }} 项待办到期"
    }

    val workspaceHeaderContent: LazyListScope.() -> Unit = {
        val hasPendingTodos = workspaceSection != WorkspaceSection.Timetable && state.pendingTodoMutations > 0
        if (cachedAtMillis != null || hasPendingTodos) {
            item(key = "today-offline", contentType = "banner") {
                AppFeedbackBanner(
                    message = if (hasPendingTodos) {
                        "${state.pendingTodoMutations} 项更改已保存在本机，联网后自动同步。"
                    } else {
                        "当前展示缓存，更新于 ${cn.pxyb.mycontrol.util.DateTimeUtils.formatStandardTime(cachedAtMillis)}。${if (refreshing) "正在获取最新数据。" else "联网后将自动更新。"}"
                    },
                    type = AppFeedbackType.Info,
                    showCloseButton = false,
                )
            }
        }
        sectionKeys.forEach { section ->
            val load = state.sectionLoadStates[section] ?: return@forEach
            load.error?.let { message ->
                item(key = "workspace-error-$section", contentType = "banner") {
                    val label = when (section) {
                        DataSection.Campus -> "课表"
                        DataSection.Todos -> "待办"
                        else -> "到期资源"
                    }
                    AppFeedbackBanner(message, title = "${label}刷新失败", type = AppFeedbackType.Error,
                        onRetry = if (load.refreshing) null else ({ onRetrySection(section) }))
                }
            }
        }

        if (workspaceSection != WorkspaceSection.Timetable) {
            item(key = "workspace-sections", contentType = "filter") { workspaceTabs() }
        }
    }

    val agendaContent: LazyListScope.() -> Unit = {
        agendaItems(
            state = agendaState,
            timetable = state.timetable,
            items = entries,
            date = date,
            onDateChange = { selectedDate = it.toString() },
            courseLoad = state.sectionLoadStates[DataSection.Campus],
            todoLoad = state.sectionLoadStates[DataSection.Todos],
            onRetryCourse = { onRetrySection(DataSection.Campus) },
            onRetryAgenda = onRetryAgenda,
            onOpen = { entry ->
                if (entry.id.startsWith("todo:")) editingTodoId = entry.id.removePrefix("todo:")
                else selectedEntryId = entry.id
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
        val previewLabel = if (date == currentDate) "明日" else "次日"
        if (tomorrowCourses.isNotEmpty()) {
            item(key = "tomorrow-courses-title", contentType = "section") {
                AppSectionHeader(
                    title = "${previewLabel}课程预告",
                    subtitle = "${tomorrowDate.monthValue}月${tomorrowDate.dayOfMonth}日 · ${tomorrowCourses.size} 节课",
                )
            }
            items(tomorrowCourses, key = { "tomorrow-${it.id}" }, contentType = { "course-tomorrow" }) { course ->
                CourseCard(
                    course = course,
                    selectedWeek = tomorrowWeek,
                    tag = previewLabel,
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
        title = when (workspaceSection) {
            WorkspaceSection.Today -> "日程"
            WorkspaceSection.Timetable -> "课表"
            WorkspaceSection.Todos -> "个人待办"
        },
        subtitle = workspaceSubtitle,
        listState = pageListState,
        body = if (isTablet && workspaceSection == WorkspaceSection.Today) ({ topPadding ->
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
        refreshing = refreshing || (workspaceSection == WorkspaceSection.Today && agendaState.loading),
        onRefresh = refreshWorkspace,
        actions = {
            if (workspaceSection != WorkspaceSection.Timetable) {
                AppHeaderIconButton(icon = Icons.Outlined.Build, contentDescription = "日程工具", onClick = { showTools = true })
            }
            if (wideTimetable) {
                AppHeaderIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新课表",
                    onClick = onRefresh,
                    loading = refreshing,
                )
            }
            if (workspaceSection == WorkspaceSection.Today || workspaceSection == WorkspaceSection.Timetable) {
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

        when (workspaceSection) {
            WorkspaceSection.Today -> {
                agendaContent()
                attentionContent()
            }
            WorkspaceSection.Todos -> todoItems()
            WorkspaceSection.Timetable -> item(key = "timetable", contentType = "workspace") {
                timetableContent(Modifier, false)
            }
        }
    }
        pendingDeleteTodo?.let { task ->
            AppUndoBanner(
                message = "已删除「${task.title}」",
                onUndo = pendingRemoval::undo,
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
            editorSave = editorSave,
            onDismiss = {
                addingTodo = false
                editingTodoId = null
                onConsumeSharedDraft()
            },
            onSave = onSaveTodo,
        )
    }
}
