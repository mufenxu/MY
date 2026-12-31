package cn.pxyb.mycontrol.ui.feature.campus.reservation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.CampusAutoReservationTask
import cn.pxyb.mycontrol.data.CampusReservationSpace
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.components.display.AppExpandButton
import cn.pxyb.mycontrol.ui.components.display.AppExpandableSection
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.util.DateTimeUtils.formatPlatformTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppDivider

private val reservationAttemptTime = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    .withZone(ZoneId.of("Asia/Shanghai"))

private fun String.toReservationAttemptTime(): String? =
    runCatching { reservationAttemptTime.format(Instant.parse(this)) }.getOrNull()

@Composable
internal fun AutoTaskCard(
    task: CampusAutoReservationTask,
    spaces: List<CampusReservationSpace>,
    isDeleting: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val spaceMap = remember(spaces) { spaces.associateBy({ it.id }, { it.name }) }
    val semantic = when (task.status) {
        "waiting", "ready", "running" -> AppStatusSemantic.Info
        "succeeded" -> AppStatusSemantic.Success
        "failed", "auth_required", "expired", "invalid", "unconfirmed" -> AppStatusSemantic.Warning
        else -> AppStatusSemantic.Neutral
    }
    val accent = when (semantic) {
        AppStatusSemantic.Info -> ColorTokens.Blue
        AppStatusSemantic.Success -> ColorTokens.Green
        AppStatusSemantic.Warning -> ColorTokens.Amber
        else -> null
    }
    val accentForeground = accent?.foreground ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accentContainer = accent?.container ?: MaterialTheme.colorScheme.surfaceVariant
    val statusIcon = when (task.status) {
        "waiting", "ready", "running" -> Icons.Outlined.AutoAwesome
        "succeeded" -> Icons.Outlined.CheckCircle
        "auth_required" -> Icons.Outlined.Lock
        "expired" -> Icons.Outlined.EventBusy
        "invalid", "failed", "unconfirmed" -> Icons.Outlined.WarningAmber
        else -> Icons.Outlined.Info
    }
    val terminalStatus = task.status in setOf("succeeded", "failed", "auth_required", "expired", "invalid", "disabled", "unconfirmed", "stopped")
    var confirmEnable by remember { mutableStateOf(false) }
    var attemptsExpanded by rememberSaveable(task.id, task.lastRunAt) { mutableStateOf(false) }

    AppPanel {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIconTile(icon = statusIcon, tint = accentForeground, background = accentContainer)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = task.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AppStatusBadge(label = task.statusText, semantic = semantic)
                }

                if (!task.isLocalDraft) {
                    AppSwitch(
                        checked = task.enabled,
                        onCheckedChange = { checked: Boolean ->
                            if (checked) confirmEnable = true else onToggle()
                        }.takeIf { !terminalStatus },
                    )
                }
            }

            if (task.isLocalDraft) {
                Text(
                    text = "仅保存在本机，不会自动预约。请补选房间后创建正式任务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 目标 / 运行 / 下次运行
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val taskWk = remember(task.reservationDate) {
                    try {
                        val d = LocalDate.parse(task.reservationDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
                        " ${weekdayName(d)}"
                    } catch (_: Throwable) {
                        ""
                    }
                }
                AppDetailRow(
                    label = "目标日期",
                    value = task.reservationDate.ifBlank { "--" } + taskWk,
                    icon = Icons.Outlined.CalendarMonth,
                    valueColor = MaterialTheme.colorScheme.onSurface,
                )

                val executeWk = remember(task.executeDate) {
                    try {
                        val d = LocalDate.parse(task.executeDate.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
                        " ${weekdayName(d)}"
                    } catch (_: Throwable) {
                        ""
                    }
                }
                val executeText = if (task.executeDate.isNotBlank()) {
                    "${task.executeDate}$executeWk ${task.executeTime}"
                } else {
                    "进入 3 天窗口后 ${task.executeTime}"
                }
                AppDetailRow(
                    label = "运行时间",
                    value = executeText,
                    icon = Icons.Outlined.AccessTime,
                )

                if (task.nextRunAt != null) {
                    AppDetailRow(
                        label = "下次运行",
                        value = formatPlatformTime(task.nextRunAt),
                        icon = Icons.Outlined.EventAvailable,
                        valueColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // 候选空间与时段：按优先级编号展示
            if (task.candidates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Outlined.MeetingRoom,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "候选空间与时段",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                        )
                        AppStatusBadge(label = "${task.candidates.size} 个", semantic = AppStatusSemantic.Neutral)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        task.candidates.forEachIndexed { index, candidate ->
                            val sName = if (candidate.areaId <= 0) "待选研讨间" else spaceMap[candidate.areaId] ?: "空间${candidate.areaId}"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (index == 0) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = if (index == 0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                Text(
                                    text = sName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                AppStatusBadge(
                                    label = "${candidate.startTime} - ${candidate.endTime}",
                                    semantic = AppStatusSemantic.Neutral,
                                )
                            }
                        }
                    }
                }
            }

            // 最近执行结果
            val resultText = when {
                task.lastStatus == null -> "尚未执行"
                task.lastStatus == "succeeded" -> "最近执行成功（命中了第 ${(task.lastCandidateIndex ?: 0) + 1} 个候选）"
                task.lastStatus == "expired" -> "任务已过期：${task.lastMessage ?: "预约目标日期已结束"}"
                task.lastStatus == "invalid" -> "任务配置无效：${task.lastMessage ?: "请重新编辑任务"}"
                task.lastStatus == "auth_required" -> "需重新登录学校账号：${task.lastMessage ?: "请重新登录后再试"}"
                task.lastStatus == "unconfirmed" -> "结果待确认：${task.lastMessage ?: "请查看学校预约记录"}"
                task.lastStatus == "stopped" -> task.lastMessage ?: "任务已停止"
                else -> "最近执行未成功：${task.lastMessage ?: "未返回原因"}"
            }
            val firstRequest = task.lastFirstRequestAt?.toReservationAttemptTime()
            val firstRequestText = when {
                firstRequest != null -> "首次提交（北京时间）$firstRequest" +
                    (task.lastFirstRequestDelayMs?.let { " · 较计划延迟 ${it} 毫秒" } ?: "")
                task.lastAttempts.any { it.startedAt != null } && task.lastAttempts.none { it.requestedAt != null } ->
                    "首次提交未发出"
                else -> null
            }
            val resultAccent = when {
                task.lastStatus == "succeeded" -> ColorTokens.Green
                task.lastStatus == null -> null
                else -> ColorTokens.Amber
            }
            val resultForeground = resultAccent?.foreground ?: MaterialTheme.colorScheme.onSurfaceVariant
            AppInsetPanel(
                containerColor = resultAccent?.container ?: MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = when {
                            task.lastStatus == "succeeded" -> Icons.Outlined.CheckCircle
                            task.lastStatus == null -> Icons.Outlined.Info
                            else -> Icons.Outlined.WarningAmber
                        },
                        contentDescription = null,
                        tint = resultForeground,
                        modifier = Modifier.size(15.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "最近执行结果",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = resultForeground,
                        )
                        Text(
                            text = resultText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        firstRequestText?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (task.lastAttempts.isNotEmpty()) {
                AppExpandButton(
                    label = "执行明细",
                    expanded = attemptsExpanded,
                    onToggle = { attemptsExpanded = !attemptsExpanded },
                    expandText = "查看执行明细（${task.lastAttempts.size} 次）",
                )
                AppExpandableSection(attemptsExpanded) {
                    AppInsetPanel {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            task.lastAttempts.forEach { attempt ->
                                val attemptResult = when {
                                    attempt.status == "succeeded" -> "成功"
                                    attempt.uncertain -> "结果待确认"
                                    attempt.conflict -> "已占用"
                                    attempt.code == "LIBROOM_NOT_OPEN" -> "学校尚未开放"
                                    attempt.code == "LIBROOM_BUSY" -> "学校繁忙"
                                    attempt.code == "LIBROOM_RATE_LIMITED" || attempt.errorStatus == 429 -> "请求受限"
                                    attempt.code == "UPSTREAM_CAPACITY_EXCEEDED" -> "平台请求额度已满"
                                    attempt.code == "LIBROOM_TASK_STOPPED" -> "任务已停止"
                                    attempt.errorStatus == 401 || attempt.errorStatus == 403 -> "学校会话失效"
                                    attempt.transient -> "暂时无法受理"
                                    else -> "失败"
                                }
                                val requestInfo = buildList {
                                    attempt.requestedAt?.toReservationAttemptTime()?.let { add("提交 $it") }
                                    if (attempt.requestedAt == null && attempt.startedAt != null) add("本次未发出预约提交")
                                    attempt.requestDurationMs?.let { add("响应耗时 ${it} 毫秒") }
                                    attempt.retryDelayMs?.let { add("安排等待 ${it} 毫秒") }
                                }.joinToString(" · ")
                                val attemptDot = when {
                                    attempt.status == "succeeded" -> ColorTokens.Green.foreground
                                    attempt.conflict || attempt.uncertain -> ColorTokens.Amber.foreground
                                    attempt.transient -> ColorTokens.Blue.foreground
                                    else -> ColorTokens.Red.foreground
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(attemptDot),
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "候选 ${attempt.candidateIndex + 1} · 第 ${attempt.attempt} 次 · $attemptResult",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                        listOfNotNull(attempt.message, requestInfo.ifBlank { null }).forEach { detail ->
                                            Text(
                                                text = detail,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)

            // 操作栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppButton(
                    text = if (task.isLocalDraft) "继续填写" else "编辑",
                    onClick = onEdit,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
                AppSecondaryButton(
                    text = if (task.isLocalDraft) "复制草稿" else "再次预约",
                    onClick = onCopy,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                    compact = true,
                )
                AppDangerButton(
                    text = "删除",
                    onClick = onDelete,
                    enabled = !isDeleting,
                    loading = isDeleting,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                    compact = true,
                )
            }
        }
    }
    if (confirmEnable) {
        AppConfirmDialog(
            title = "启用自动任务",
            detail = "“${task.name}”启用后，服务端会在目标日期按候选时段自动尝试预约，成功后自动结束任务。",
            confirmLabel = "启用",
            icon = Icons.Outlined.PlayArrow,
            onDismiss = { confirmEnable = false },
            onConfirm = {
                confirmEnable = false
                onToggle()
            },
        )
    }
}
