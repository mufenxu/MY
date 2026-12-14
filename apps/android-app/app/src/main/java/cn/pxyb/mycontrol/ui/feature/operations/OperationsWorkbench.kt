package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.DiagnosticData
import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.ServiceInfo
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.display.statusStyle
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.glassCardColor
import cn.pxyb.mycontrol.ui.theme.AccentColors
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import cn.pxyb.mycontrol.util.DateTimeUtils
import kotlin.math.roundToInt

/**
 * 方案 A 精致指挥台主卡：
 * 左侧环形健康率仪表，右侧健康概览与状态徽章，中部受监控服务分段条，
 * 底部内嵌「一键巡检」与可选「立即备份」快捷操作，以及最新巡检结果摘要。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OperationsHealthCard(
    overview: OverviewData?,
    refreshing: Boolean,
    attentionCount: Int,
    attentionSummary: String,
    diagnostics: DiagnosticData?,
    diagnosticsBusy: Boolean,
    diagnosticsEnabled: Boolean,
    onRunDiagnostics: () -> Unit,
    showBackupAction: Boolean,
    backupBusy: Boolean,
    backupEnabled: Boolean,
    onTriggerBackup: () -> Unit,
) {
    val monitored = overview?.services.orEmpty().filter { it.state != "unmonitored" }
    val healthRate = computeOperationsHealthRate(overview)
    val semantic = when {
        attentionCount > 0 -> AppStatusSemantic.Warning
        monitored.isNotEmpty() -> AppStatusSemantic.Success
        refreshing -> AppStatusSemantic.Info
        else -> AppStatusSemantic.Neutral
    }
    val status = when {
        attentionCount > 0 -> "$attentionCount 项待关注"
        monitored.isNotEmpty() -> "运行平稳"
        refreshing -> "正在更新"
        overview == null -> "等待数据"
        else -> "暂无监控"
    }
    val summary = when {
        attentionSummary.isNotEmpty() -> attentionSummary
        overview == null -> if (refreshing) "正在同步平台运行指标" else "下拉刷新获取服务状态"
        monitored.isEmpty() -> "暂无受监控服务"
        else -> "全部受监控服务运行正常"
    }
    val ringColor = when {
        monitored.isEmpty() -> ColorTokens.BlueDark.foreground
        attentionCount > 0 -> ColorTokens.AmberDark.foreground
        else -> ColorTokens.GreenDark.foreground
    }
    val ringValueText = if (monitored.isNotEmpty()) "${(healthRate * 100f).roundToInt()}%" else "–"
    val stackedHero = LocalDensity.current.fontScale >= 1.3f

    AppPanel(containerColor = ColorTokens.OperationsHealthBackground) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (stackedHero) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OperationsHealthRing(
                            progress = healthRate,
                            valueText = ringValueText,
                            accentColor = ringColor,
                        )
                        OperationsHealthHeroMeta(
                            overview = overview,
                            monitoredCount = monitored.size,
                            status = status,
                            semantic = semantic,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OperationsHealthSummaryRow(summary = summary, refreshedAt = overview?.refreshedAt)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    OperationsHealthRing(
                        progress = healthRate,
                        valueText = ringValueText,
                        accentColor = ringColor,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OperationsHealthHeroMeta(
                            overview = overview,
                            monitoredCount = monitored.size,
                            status = status,
                            semantic = semantic,
                        )
                        OperationsHealthSummaryRow(summary = summary, refreshedAt = overview?.refreshedAt)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val states = monitored.map { it.state }.ifEmpty { listOf("unknown") }
                states.forEach { state ->
                    val color = when (state) {
                        "healthy" -> ColorTokens.GreenDark.foreground
                        "unknown" -> ColorTokens.IndigoDark.border
                        else -> ColorTokens.OrangeDark.foreground
                    }
                    Box(Modifier.weight(1f).height(4.dp).background(color, CircleShape))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppButton(
                    text = if (diagnosticsBusy) "巡检中..." else "一键巡检",
                    onClick = onRunDiagnostics,
                    icon = Icons.Outlined.CheckCircle,
                    enabled = diagnosticsEnabled,
                    compact = true,
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
                if (showBackupAction) {
                    OperationsHeroSecondaryButton(
                        text = if (backupBusy) "备份中..." else "立即备份",
                        icon = Icons.Outlined.Backup,
                        enabled = backupEnabled,
                        onClick = onTriggerBackup,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val checks = diagnostics?.checks.orEmpty().take(4)
            if (checks.isNotEmpty()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    checks.forEach { check ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = check.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = ColorTokens.TextDark,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            AppStatusBadge(check.status)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OperationsHealthHeroMeta(
    overview: OverviewData?,
    monitoredCount: Int,
    status: String,
    semantic: AppStatusSemantic,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "系统运行总览",
                modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
                color = ColorTokens.TextMutedDark,
            )
            AppStatusBadge(status, semantic)
        }
        val unitStyle = MaterialTheme.typography.titleSmall.toSpanStyle().copy(color = ColorTokens.TextMutedDark)
        Text(
            text = buildAnnotatedString {
                append(overview?.healthyCount?.toString() ?: "–")
                if (overview != null) {
                    withStyle(unitStyle) { append(" / $monitoredCount 项健康") }
                }
            },
            style = MaterialTheme.typography.headlineMedium,
            color = ColorTokens.TextDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OperationsHealthSummaryRow(
    summary: String,
    refreshedAt: String?,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.labelMedium,
            color = ColorTokens.TextMutedDark,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        refreshedAt?.takeIf(String::isNotBlank)?.let {
            Text(
                text = "· 更新于 ${DateTimeUtils.formatPlatformTime(it)}",
                style = MaterialTheme.typography.labelMedium,
                color = ColorTokens.TextMutedDark,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OperationsHealthRing(
    progress: Float,
    valueText: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = isReduceMotionEnabled()
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
        label = "operations-health-ring",
    )
    val trackColor = ColorTokens.IndigoDark.border.copy(alpha = 0.5f)
    Box(
        modifier = modifier.size(68.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 6.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (animatedProgress > 0f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = ColorTokens.TextDark,
                maxLines = 1,
            )
            Text(
                text = "健康率",
                style = MaterialTheme.typography.labelSmall,
                color = ColorTokens.TextMutedDark,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OperationsHeroSecondaryButton(
    text: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = {
            AppHaptics.tick(haptics)
            onClick()
        },
        enabled = enabled,
        modifier = modifier.heightIn(min = 40.dp),
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = if (enabled) 0.12f else 0.06f),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = if (enabled) 0.22f else 0.1f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ColorTokens.TextDark.copy(alpha = if (enabled) 1f else 0.5f),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = ColorTokens.TextDark.copy(alpha = if (enabled) 1f else 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal data class OperationsCompactMetric(
    val id: String,
    val title: String,
    val value: String,
    val unit: String?,
    val detail: String,
    val icon: ImageVector,
    val accent: AccentColors,
    val onClick: () -> Unit,
)

/**
 * 3 列紧凑指标条：常规手机一排展示网络、设备、备份三项核心状态；大字号/极窄屏自动折行。
 */
@Composable
internal fun OperationsCompactMetricStrip(
    metrics: List<OperationsCompactMetric>,
    columns: Int,
) {
    val safeColumns = columns.coerceIn(1, metrics.size.coerceAtLeast(1))
    val rows = metrics.chunked(safeColumns)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { metric ->
                    OperationsCompactMetricTile(
                        metric = metric,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                repeat(safeColumns - rowItems.size) {
                    Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun OperationsCompactMetricTile(
    metric: OperationsCompactMetric,
    modifier: Modifier = Modifier,
) {
    AppPanel(onClick = metric.onClick, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .heightIn(min = 88.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(metric.accent.container, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = metric.icon,
                        contentDescription = null,
                        tint = metric.accent.foreground,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = metric.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val unitStyle = MaterialTheme.typography.labelSmall.toSpanStyle()
                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = buildAnnotatedString {
                    append(metric.value)
                    if (!metric.unit.isNullOrBlank()) {
                        withStyle(unitStyle) { append(" ${metric.unit}") }
                    }
                },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = metric.detail,
                style = MaterialTheme.typography.labelSmall,
                color = metric.accent.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal data class OperationsQuickEntry(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val accent: AccentColors,
    val onClick: () -> Unit,
)

/**
 * 工程与运维 1 步直达宫格：拍平原来需要 3~4 次点击才能进入的发布/仓库/镜像/环境变量子页。
 */
@Composable
internal fun OperationsQuickEntryGrid(
    entries: List<OperationsQuickEntry>,
    columns: Int,
) {
    val safeColumns = if (columns >= 4) 4 else 2
    val rows = entries.chunked(safeColumns)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { entry ->
                    AppPanel(
                        onClick = entry.onClick,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .heightIn(min = 78.dp)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                        ) {
                            AppIconTile(
                                icon = entry.icon,
                                tint = entry.accent.foreground,
                                background = entry.accent.container,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(safeColumns - rowItems.size) {
                    Box(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 总览页紧凑资源续期提醒条：有临期资源时突出最近项与剩余天数，无临期资源时低打扰展示。
 */
@Composable
internal fun OperationsResourceStrip(
    headline: String,
    detail: String,
    urgentCount: Int,
    hasCritical: Boolean,
    onClick: () -> Unit,
) {
    val accent = when {
        hasCritical -> ColorTokens.Red
        urgentCount > 0 -> ColorTokens.Amber
        else -> ColorTokens.Indigo
    }
    AppPanel(
        onClick = onClick,
        containerColor = if (urgentCount > 0) accent.container.copy(alpha = 0.4f) else glassCardColor(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIconTile(
                icon = Icons.Outlined.CalendarMonth,
                tint = accent.foreground,
                background = accent.container,
                modifier = Modifier.size(36.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (urgentCount > 0) {
                AppStatusBadge(
                    status = if (hasCritical) "error" else "warning",
                    label = "$urgentCount 项待续",
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun OperationsWorkbenchHeading(title: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        AppTextAction(
            text = action,
            onClick = onClick,
            showChevron = true,
        )
    }
}

@Composable
internal fun OperationsServiceTile(service: ServiceInfo, onClick: () -> Unit) {
    val style = statusStyle(service.state)
    val isIssue = service.state != "healthy" && service.state != "unmonitored"
    val status = operationsServiceStatus(service.state)
    val metric = if (service.state == "healthy") {
        service.latencyMs?.let { "$it ms" } ?: service.httpStatus?.let { "HTTP $it" }
    } else {
        service.httpStatus?.let { "HTTP $it" } ?: service.latencyMs?.let { "$it ms" }
    }
    AppPanel(
        onClick = onClick,
        containerColor = if (isIssue) style.background.copy(alpha = 0.45f) else glassCardColor(),
        border = if (isIssue) BorderStroke(1.dp, style.foreground.copy(alpha = 0.35f)) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).background(style.foreground, CircleShape))
            Column(Modifier.weight(1f)) {
                Text(
                    service.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(status, metric).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isIssue) style.foreground else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.ArrowForwardIos,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun OperationsServiceDialog(
    service: ServiceInfo,
    openEnabled: Boolean,
    onDismiss: () -> Unit,
    onOpenService: () -> Unit,
) {
    val hasManagementLink = !service.adminUrl.isNullOrBlank()
    AppDialog(
        title = service.name,
        subtitle = service.category.takeIf(String::isNotBlank),
        onDismissRequest = onDismiss,
        centerOnPhone = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogSecondaryButton("关闭", onDismiss, modifier = Modifier.weight(1f))
                if (hasManagementLink) {
                    AppDialogPrimaryButton("打开服务", onOpenService, modifier = Modifier.weight(1f), enabled = openEnabled)
                }
            }
        },
    ) {
        AppInsetPanel {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "运行状态",
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    AppStatusBadge(service.state, label = operationsServiceStatus(service.state))
                }
                AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
                AppDetailRow("响应耗时", service.latencyMs?.let { "$it ms" } ?: "暂无数据")
                AppDetailRow("HTTP 状态", service.httpStatus?.toString() ?: "暂无数据")
            }
        }
    }
}

@Composable
internal fun OperationsDevicesDialog(
    onlineDevices: Int?,
    totalDevices: Int,
    onDismiss: () -> Unit,
) {
    AppDialog(
        title = "设备状态",
        icon = Icons.Outlined.Hub,
        onDismissRequest = onDismiss,
        centerOnPhone = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        footer = { AppDialogSecondaryButton("关闭", onDismiss, modifier = Modifier.fillMaxWidth()) },
    ) {
        AppInsetPanel {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                if (onlineDevices == null || totalDevices == 0) {
                    Text(
                        if (onlineDevices == null) "等待设备数据" else "暂无接入设备",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    val offlineDevices = totalDevices - onlineDevices
                    AppDetailRow("在线设备", "$onlineDevices 台", valueColor = ColorTokens.Green.foreground)
                    AppDetailRow(
                        "离线设备",
                        "$offlineDevices 台",
                        valueColor = if (offlineDevices > 0) ColorTokens.Amber.foreground else MaterialTheme.colorScheme.onSurface,
                    )
                    AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
                    AppDetailRow("设备总数", "$totalDevices 台")
                }
            }
        }
    }
}

@Composable
internal fun operationsServiceStatus(state: String): String = when (state) {
    "unmonitored" -> "未监控"
    "unhealthy" -> "异常"
    "unknown" -> "待更新"
    else -> statusStyle(state).label
}
