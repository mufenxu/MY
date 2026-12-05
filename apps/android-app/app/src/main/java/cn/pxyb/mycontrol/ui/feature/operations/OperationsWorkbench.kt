package cn.pxyb.mycontrol.ui.feature.operations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.OverviewData
import cn.pxyb.mycontrol.data.ServiceInfo
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.display.statusStyle
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.AccentColors
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.util.DateTimeUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OperationsHealthCard(
    overview: OverviewData?,
    refreshing: Boolean,
    attentionCount: Int,
    attentionSummary: String,
) {
    val monitored = overview?.services.orEmpty().filter { it.state != "unmonitored" }
    val semantic = when {
        attentionCount > 0 -> AppStatusSemantic.Warning
        monitored.isNotEmpty() -> AppStatusSemantic.Success
        refreshing -> AppStatusSemantic.Info
        else -> AppStatusSemantic.Neutral
    }
    val status = when {
        attentionCount > 0 -> "$attentionCount 项需要关注"
        monitored.isNotEmpty() -> "服务运行正常"
        refreshing -> "正在更新"
        overview == null -> "等待数据"
        else -> "暂无监控"
    }
    val summary = when {
        attentionSummary.isNotEmpty() -> attentionSummary
        overview == null -> if (refreshing) "正在获取服务状态" else "下拉刷新获取服务状态"
        monitored.isEmpty() -> "暂无受监控服务"
        else -> "全部受监控服务健康"
    }
    AppPanel(containerColor = ColorTokens.OperationsHealthBackground) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "服务健康",
                    modifier = Modifier.weight(1f).align(Alignment.CenterVertically).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                    color = ColorTokens.TextMutedDark,
                )
                AppStatusBadge(status, semantic)
            }
            val unitStyle = MaterialTheme.typography.titleMedium.toSpanStyle().copy(color = ColorTokens.TextMutedDark)
            Text(
                buildAnnotatedString {
                    append(overview?.healthyCount?.toString() ?: "–")
                    if (overview != null) withStyle(unitStyle) { append(" / ${monitored.size} 项") }
                },
                style = MaterialTheme.typography.displaySmall,
                color = ColorTokens.TextDark,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(summary, style = MaterialTheme.typography.labelMedium, color = ColorTokens.TextMutedDark)
                overview?.refreshedAt?.takeIf(String::isNotBlank)?.let {
                    Text(
                        "更新于 ${DateTimeUtils.formatPlatformTime(it)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ColorTokens.TextMutedDark,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OperationsMetricCard(
    title: String,
    icon: ImageVector,
    accent: AccentColors,
    value: String?,
    unit: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppPanel(modifier = modifier, onClick = onClick) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIconTile(icon, accent.foreground, accent.container, modifier = Modifier.size(28.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            }
            val unitStyle = MaterialTheme.typography.labelLarge.toSpanStyle().copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                buildAnnotatedString {
                    append(value ?: "–")
                    if (value != null) withStyle(unitStyle) { append(" $unit") }
                },
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(detail, style = MaterialTheme.typography.labelMedium, color = accent.foreground)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OperationsCardPair(
    columns: Int,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        maxItemsInEachRow = columns,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val card = Modifier.weight(1f).fillMaxRowHeight()
        first(card)
        second(card)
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
        AppSecondaryButton(text = action, onClick = onClick, compact = true)
    }
}

@Composable
internal fun OperationsServiceTile(service: ServiceInfo, onClick: () -> Unit) {
    val style = statusStyle(service.state)
    val status = operationsServiceStatus(service.state)
    val metric = if (service.state == "healthy") {
        service.latencyMs?.let { "$it ms" } ?: service.httpStatus?.let { "HTTP $it" }
    } else {
        service.httpStatus?.let { "HTTP $it" } ?: service.latencyMs?.let { "$it ms" }
    }
    AppPanel(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
internal fun operationsServiceStatus(state: String): String = when (state) {
    "unmonitored" -> "未监控"
    "unhealthy" -> "异常"
    "unknown" -> "待更新"
    else -> statusStyle(state).label
}
