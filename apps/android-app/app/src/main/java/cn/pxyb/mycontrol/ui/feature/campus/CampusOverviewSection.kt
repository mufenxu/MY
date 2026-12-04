package cn.pxyb.mycontrol.ui.feature.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.assistant.buildPersonalAssistantSnapshot
import cn.pxyb.mycontrol.data.CampusTimetable
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSectionColumns
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.feature.workspace.TodayUiState
import kotlinx.coroutines.delay

@Composable
internal fun CampusServiceScreen(
    state: TodayUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenTimetable: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenChaoxing: () -> Unit,
    onOpenFreeClassrooms: () -> Unit,
    onOpenReservation: () -> Unit,
    onOpenLibrarySeats: () -> Unit,
    onOpenEnergy: () -> Unit,
    onOpenWaterValve: () -> Unit,
    onOpenSchoolAccountLogin: () -> Unit,
    onOpenSchoolPortal: (String, String) -> Unit,
) {
    val sections = listOf(
        DataSection.Campus,
        DataSection.CampusGpa,
        DataSection.CampusLife,
        DataSection.CampusEnergy,
        DataSection.CampusFreeClassrooms,
    ).mapNotNull { state.sectionLoadStates[it] }
    val refreshing = sections.any { it.refreshing }
    val error = sections.firstNotNullOfOrNull { it.error }
    val overview = state.campusOverview
    val gpa = overview?.gpa
    val gradeSummary = listOfNotNull(
        gpa?.overall?.takeIf(String::isNotBlank)?.let { "总绩点 $it" },
        gpa?.core?.takeIf(String::isNotBlank)?.let { "核心 $it" },
        gpa?.required?.takeIf(String::isNotBlank)?.let { "必修 $it" },
    ).joinToString(" · ").takeIf(String::isNotEmpty)

    AppSubPage(
        title = "校园服务",
        onBack = onBack,
        contentPadding = contentPadding,
        refreshing = refreshing,
        onRefresh = onRefresh,
    ) {
        if (overview == null && !refreshing) {
            item(key = "school-account") {
                AppGroupedCard {
                    AppActionRow("连接学校账号", icon = Icons.Outlined.Person, onClick = onOpenSchoolAccountLogin)
                }
            }
        }
        if (sections.any { it.cacheFallback }) {
            item(key = "campus-cache") {
                AppFeedbackBanner("正在显示上次同步的校园数据。", type = AppFeedbackType.Info, showCloseButton = false)
            }
        }
        error?.let {
            item(key = "campus-error") {
                AppFeedbackBanner(it, error = true, onRetry = onRefresh)
            }
        }
        item(key = "campus-services") {
            AppSectionColumns(
                leading = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppSectionHeader("学习教务")
                        CampusTimetableCard(state.timetable, onOpenTimetable)
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CampusAcademicTile(
                                title = "成绩与学分",
                                icon = Icons.Outlined.School,
                                detail = gradeSummary,
                                onClick = onOpenGrades,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            CampusAcademicTile(
                                title = "学习通签到",
                                icon = Icons.Outlined.CalendarMonth,
                                onClick = onOpenChaoxing,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                },
                trailing = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppSectionHeader("自习与预约")
                        AppGroupedCard {
                            AppActionRow("空闲教室", icon = Icons.Outlined.MeetingRoom, onClick = onOpenFreeClassrooms)
                            AppDivider()
                            AppActionRow("研讨间预约", icon = Icons.Outlined.CalendarMonth, onClick = onOpenReservation)
                            AppDivider()
                            AppActionRow("图书馆座位预约", icon = Icons.Outlined.Chair, onClick = onOpenLibrarySeats)
                        }
                        AppSectionHeader("校园生活")
                        AppGroupedCard {
                            AppActionRow(
                                title = "校园一卡通",
                                subtitle = overview?.cardBalance?.takeIf(String::isNotBlank)?.let { "余额 ${formatCampusAmount(it)}" }
                                    ?: "余额待同步",
                                icon = Icons.Outlined.CreditCard,
                                trailingContent = null,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "宿舍电费",
                                subtitle = listOfNotNull(
                                    (overview?.energyRoom ?: overview?.dormitory)?.takeIf(String::isNotBlank),
                                    overview?.energyBalance?.takeIf(String::isNotBlank)?.let { "余额 ${formatCampusAmount(it)}" },
                                ).joinToString(" · "),
                                icon = Icons.Outlined.Bolt,
                                onClick = onOpenEnergy,
                            )
                            AppDivider()
                            AppActionRow(
                                title = "饮水机",
                                subtitle = overview?.waterCode?.takeIf(String::isNotBlank)?.let { "快捷用水码 $it" },
                                icon = Icons.Outlined.WaterDrop,
                                onClick = onOpenWaterValve,
                            )
                        }
                    }
                },
            )
        }
        item(key = "school-portal") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppSectionHeader("学校门户")
                AppGroupedCard {
                    AppActionRow("官方待办", icon = Icons.Outlined.EditNote, onClick = { onOpenSchoolPortal("myBusiness.html", "官方待办") })
                    AppDivider()
                    AppActionRow("校内公告", icon = Icons.Outlined.CalendarMonth, onClick = { onOpenSchoolPortal("myMessage.html", "校内公告") })
                    AppDivider()
                    AppActionRow("服务目录", icon = Icons.Outlined.School, onClick = { onOpenSchoolPortal("serviceLists.html", "服务目录") })
                }
            }
        }
    }
}

@Composable
private fun CampusTimetableCard(timetable: CampusTimetable?, onClick: () -> Unit) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            nowMillis = System.currentTimeMillis()
        }
    }
    val course = remember(timetable, nowMillis) {
        timetable?.let { buildPersonalAssistantSnapshot(nowMillis = nowMillis, timetable = it).nextAction }
            ?.takeIf { it.id.startsWith("course:") }
    }
    val colors = MaterialTheme.colorScheme
    AppPanel(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        containerColor = colors.primaryContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.CalendarMonth, null, tint = colors.onPrimaryContainer, modifier = Modifier.size(20.dp))
                Text("课表", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = colors.onPrimaryContainer)
            }
            if (course != null) {
                Text(course.title, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer)
                if (course.detail.isNotBlank()) {
                    Text(course.detail, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                }
            } else {
                timetable?.currentCalendarText?.takeIf(String::isNotBlank)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun CampusAcademicTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    AppPanel(modifier = modifier, onClick = onClick) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIconTile(icon, colors.primary, colors.primaryContainer, modifier = Modifier.size(32.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
    }
}

private fun formatCampusAmount(value: String): String {
    val amount = value.trim()
    return if (amount.startsWith("¥") || amount.startsWith("￥")) amount else "¥$amount"
}
