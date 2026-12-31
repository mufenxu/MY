package cn.pxyb.mycontrol.ui.feature.agenda

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.ui.SectionLoadState
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.filter.AppFilterBar
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppSkeletonList
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSectionColumns
import cn.pxyb.mycontrol.ui.components.layout.appGridItems
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val agendaTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

internal fun agendaTime(value: Long): String = Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).format(agendaTimeFormat)

internal fun LazyListScope.agendaItems(
    state: AgendaUiState,
    timetable: CampusTimetable?,
    items: List<AgendaItem>,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    courseLoad: SectionLoadState?,
    todoLoad: SectionLoadState?,
    onRetryCourse: () -> Unit,
    onRetryAgenda: (AgendaSource) -> Unit,
    onOpen: (AgendaItem) -> Unit,
    /** 大屏：日期控件与可安排时段并排，日程条目两列。 */
    wide: Boolean = false,
) {
    val courseWarning = agendaCourseWarning(timetable, date)
    val waiting = state.loading || courseLoad?.refreshing == true || todoLoad?.refreshing == true
    val incomplete = courseWarning != null || courseLoad?.error != null || !state.loaded || state.sourceErrors.isNotEmpty()
    val dateControls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppSecondaryButton(text = "前一天", onClick = { onDateChange(date.minusDays(1)) }, modifier = Modifier.weight(1f), height = 36.dp, compact = true)
                AppSecondaryButton(text = "今天", onClick = { onDateChange(LocalDate.now()) }, modifier = Modifier.weight(1f), height = 36.dp, compact = true)
                AppSecondaryButton(text = "后一天", onClick = { onDateChange(date.plusDays(1)) }, modifier = Modifier.weight(1f), height = 36.dp, compact = true)
            }
            AppSectionHeader(
                title = "${date.monthValue}月${date.dayOfMonth}日 · ${listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[date.dayOfWeek.value - 1]}",
                subtitle = "${items.size} 项已加载安排",
            )
            val weekStart = date.minusDays((date.dayOfWeek.value - 1).toLong())
            AppFilterBar(
                items = (0L..6L).map(weekStart::plusDays),
                selectedItem = date,
                onItemSelected = onDateChange,
                labelProvider = { "${listOf("一", "二", "三", "四", "五", "六", "日")[it.dayOfWeek.value - 1]} · ${it.dayOfMonth}" },
                contentPadding = PaddingValues(0.dp),
            )
        }
    }
    val freeWindows: @Composable () -> Unit = {
        AppPanel {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("可安排时段（08:00—22:00）", style = MaterialTheme.typography.titleMedium)
                val windows = if (incomplete || state.loading || courseLoad?.refreshing == true) {
                    "数据尚未完整，暂不推算空闲时间。"
                } else remember(items, date) {
                    agendaFreeWindows(items, date).joinToString("\n") { "${agendaTime(it.first)}—${agendaTime(it.second)}" }
                        .ifBlank { "没有连续 30 分钟以上的空闲时段。" }
                }
                Text(windows)
                Text("仅按已加载的课程和预约推算；待办截止时间不占用整段时间。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    item(key = "agenda-date", contentType = "date") {
        // 窄于双栏阈值时 AppSectionColumns 自行回落为单列，这里只在大屏把时段卡片提到顶部。
        if (wide) AppSectionColumns(leadingWeight = 1.4f, leading = dateControls, trailing = freeWindows)
        else dateControls()
    }
    if (courseWarning != null && courseLoad?.error == null && courseLoad?.refreshing != true) item(key = "agenda-course-warning", contentType = "banner") {
        AppFeedbackBanner(courseWarning, error = true, onRetry = onRetryCourse, autoDismissDurationMillis = null)
    }
    state.sourceErrors.forEach { (source, message) ->
        item(key = "agenda-error-$source", contentType = "banner") {
            AppFeedbackBanner(message, error = true, autoDismissDurationMillis = null,
                onRetry = if (state.loading) null else ({ onRetryAgenda(source) }))
        }
    }
    if (waiting && items.isEmpty() && (!state.loaded || timetable == null || todoLoad?.updatedAtMillis == null)) item(key = "agenda-loading") { AppSkeletonList() }
    if (wide) {
        appGridItems(items, columns = 2, itemKey = { it.id }, contentType = "agenda") { item ->
            AgendaEntry(item, items, onOpen)
        }
    } else {
        items(items, key = { it.id }, contentType = { "agenda" }) { item ->
            AgendaEntry(item, items, onOpen)
        }
    }
    if (items.isEmpty() && !incomplete && !waiting && todoLoad?.error == null) item(key = "agenda-empty") {
        AppEmptyState("这一天暂无已加载的日程", detail = "切换日期查看其他安排，或添加一项待办。")
    }
    if (!wide) item(key = "agenda-windows") { freeWindows() }
}

@Composable
private fun AgendaEntry(item: AgendaItem, items: List<AgendaItem>, onOpen: (AgendaItem) -> Unit) {
    val conflicts = remember(items, item) { agendaConflicts(items, item.start, item.end, item.id) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.widthIn(min = 56.dp).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(agendaTime(item.start), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface)
            Text(if (item.blocksTime) agendaTime(item.end) else "截止",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppPanel(modifier = Modifier.weight(1f), onClick = { onOpen(item) }) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (item.location.isNotBlank()) Text(item.location, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(item.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (conflicts.isNotEmpty()) Text("时间重叠：${conflicts.joinToString("、") { it.title }}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
