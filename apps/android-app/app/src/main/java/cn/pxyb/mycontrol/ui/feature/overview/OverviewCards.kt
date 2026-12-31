package cn.pxyb.mycontrol.ui.feature.overview

import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.pxyb.mycontrol.assistant.todayCourses
import cn.pxyb.mycontrol.assistant.parseCourseRange
import cn.pxyb.mycontrol.ui.components.feedback.GlassShimmerList
import java.time.Instant
import java.time.ZoneId
import cn.pxyb.mycontrol.data.TodoTask
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.navigation.WorkspaceDestination
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import java.util.Date
import kotlinx.coroutines.delay
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.AppUndoBanner
import cn.pxyb.mycontrol.ui.DataSection

@Composable
internal fun HomeScheduleCard(
    state: OverviewUiState,
    onOpenWorkspace: (WorkspaceDestination) -> Unit,
    onOpenTodo: (TodoTask) -> Unit,
    onSetTodoCompleted: (String, Boolean, () -> Unit) -> Unit,
    onRetrySection: (DataSection) -> Unit,
) {
    var completedTodo by remember { mutableStateOf<Pair<TodoTask, Long>?>(null) }
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowMillis = System.currentTimeMillis()
                delay(60_000L - nowMillis % 60_000L)
            }
        }
    }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val schedule = remember(state.timetable, today, zone) {
        todayCourses(state.timetable, today).mapNotNull { course ->
            parseCourseRange(today, course.timeRange, zone)?.let { course to it }
        }
    }
    val next = schedule.firstOrNull { nowMillis < it.second.second }
    val course = next?.first
    val campusLoad = state.sectionLoadStates[DataSection.Campus]
    val completedTodoId = completedTodo?.first?.id
    val pendingTodos = remember(state.todoSnapshot.tasks, completedTodoId) {
        state.todoSnapshot.tasks.filterNot { it.completed || it.id == completedTodoId }.sortedBy { it.dueAt ?: Long.MAX_VALUE }
    }
    val colors = MaterialTheme.colorScheme
    val accent = if (isAppInDarkTheme()) colors.primary else cn.pxyb.mycontrol.ui.theme.HomeFocusBlue
    val onAccent = if (isAppInDarkTheme()) colors.onPrimary else colors.surface
    val cardShape = RoundedCornerShape(24.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.timetable == null && campusLoad?.refreshing == true) {
            GlassShimmerList(itemCount = 1, itemHeight = 132.dp)
        } else Surface(
            onClick = { onOpenWorkspace(WorkspaceDestination.Today) },
            shape = cardShape, color = accent, contentColor = onAccent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(if (course == null) 16.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (course == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (state.timetable == null) "查看今日日程" else "今天暂无后续课程 · 查看日程",
                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(20.dp))
                    }
                    return@Column
                }
                val startsIn = (next.second.first - nowMillis + 59_999L) / 60_000L
                Text(
                    if (startsIn <= 0) "正在上课" else "下一节课 · 还有 $startsIn 分钟",
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(onAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(course.courseName,
                    style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                listOf(course.location, course.teacher).filter(String::isNotBlank).joinToString(" · ")
                    .takeIf(String::isNotBlank)?.let { detail ->
                        Text(detail, color = onAccent.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                    }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(course.timeRange,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge
                            .copy(fontFeatureSettings = "tnum"))
                    Box(Modifier.size(36.dp).clip(CircleShape).background(onAccent), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        state.sectionLoadStates[DataSection.Campus]?.error?.let { message ->
            AppFeedbackBanner(message, type = AppFeedbackType.Error, title = "课表刷新失败",
                onRetry = { onRetrySection(DataSection.Campus) })
        }
        OverviewSectionTitle(if (pendingTodos.isEmpty()) "待办" else "待办 · ${pendingTodos.size} 项", icon = Icons.Outlined.Checklist, trailing = {
            HomeTextAction("查看全部", onClick = { onOpenWorkspace(WorkspaceDestination.Todos) })
        })
        val todoLoad = state.sectionLoadStates[DataSection.Todos]
        val todosError = todoLoad?.error
        todosError?.let { message ->
            AppFeedbackBanner(message, type = AppFeedbackType.Error, title = "待办刷新失败",
                onRetry = { onRetrySection(DataSection.Todos) })
        }
        if (pendingTodos.isEmpty() && todoLoad?.refreshing == true && todoLoad.updatedAtMillis == null) {
            GlassShimmerList(itemCount = 1, itemHeight = 64.dp)
        } else if (todosError == null || pendingTodos.isNotEmpty()) AppPanel {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                if (pendingTodos.isEmpty()) {
                    Text("暂无待办，记录下一件要完成的事", Modifier.padding(vertical = 16.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                } else pendingTodos.take(2).forEachIndexed { index, todo ->
                    if (index > 0) AppDivider()
                    val overdue = todo.dueAt?.let { it < nowMillis } == true
                    val dueToday = todo.dueAt?.takeIf { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button) { onOpenTodo(todo) }
                                .padding(vertical = 12.dp),
                        ) {
                            Text(todo.title, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            when {
                                overdue -> Text("已逾期", color = colors.error, style = MaterialTheme.typography.labelSmall)
                                dueToday != null -> Text("今天 ${cn.pxyb.mycontrol.ui.feature.agenda.agendaTime(dueToday)} 到期", color = cn.pxyb.mycontrol.ui.theme.ColorTokens.Amber.foreground,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        AppHeaderIconButton(
                            icon = Icons.Outlined.Check,
                            contentDescription = "完成「${todo.title}」",
                            onClick = {
                                onSetTodoCompleted(todo.id, true) {
                                    completedTodo = todo to System.currentTimeMillis()
                                }
                            },
                        )
                    }
                }
            }
        }
        completedTodo?.let { (todo, completedAt) ->
            AppUndoBanner(
                message = "已完成「${todo.title}」",
                onUndo = {
                    onSetTodoCompleted(todo.id, false) {}
                    completedTodo = null
                },
                shownAtMillis = completedAt,
                onDismiss = { completedTodo = null },
            )
        }
    }
}

@Composable
internal fun <T> OverviewTwoColumnGrid(
    items: List<T>,
    itemContent: @Composable (T) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { item ->
                    Box(modifier = Modifier.weight(1f)) {
                        itemContent(item)
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun OverviewServiceCardShell(
    title: String,
    icon: ImageVector,
    accent: Color,
    accentPale: Color,
    enabled: Boolean,
    opening: Boolean,
    onClick: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = isAppInDarkTheme()
    val iconBackground = if (isDark) {
        accent.copy(alpha = 0.18f)
    } else {
        accentPale.copy(alpha = 0.78f)
    }

    AppPanel(
        onClick = if (enabled) onClick else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 9.dp)
                .alpha(if (enabled) 1f else 0.58f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(iconBackground),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.2).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                content()
            }

            if (opening) {
                AppCircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                )
            }
        }
    }
}

@Composable
internal fun OfflineSnapshotNotice(cachedAtMillis: Long?) {
    val context = LocalContext.current
    val updatedAt = remember(context, cachedAtMillis) {
        cachedAtMillis?.let { android.text.format.DateFormat.getTimeFormat(context).format(Date(it)) }
    }
    AppFeedbackBanner(
        title = "部分内容使用缓存，请留意更新时间",
        message = updatedAt?.let { "缓存更新时间 $it" } ?: "联网后将自动恢复同步",
        type = AppFeedbackType.Info,
        showCloseButton = false,
        icon = Icons.Outlined.CloudOff,
        modifier = Modifier.fillMaxWidth(),
    )
}
