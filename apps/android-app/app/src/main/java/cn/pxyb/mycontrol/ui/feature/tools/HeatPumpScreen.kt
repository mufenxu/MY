package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.PumpAccess
import cn.pxyb.mycontrol.data.PumpCommand
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.*
import cn.pxyb.mycontrol.ui.components.feedback.*
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.layout.*
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

internal fun Double?.reading(unit: String, decimals: Int = 1): String =
    this?.let { String.format(Locale.ROOT, "%.${decimals}f", it) + unit } ?: "—"

private fun Double?.powerLabel() = if (this != null && this >= 1000) (this / 1000).reading(" kW", 2) else reading(" W", 0)
private fun Int?.degrees() = this?.let { "$it℃" } ?: "—"

private val HeatPumpState.label: String get() = when {
    pending -> "等待设备确认"
    error != null -> "同步失败"
    status == null -> "正在同步"
    !status.online -> "设备离线"
    (status.fault ?: 0) > 0 -> "故障 E${status.fault}"
    status.power == null -> "电源未同步"
    !status.power -> "在线 · 已关机"
    status.defrost -> "正在除霜"
    status.mode == "heating" -> "在线 · 制热"
    status.mode == "cold" -> "在线 · 制冷"
    else -> "在线 · 已开机"
}

@Composable
internal fun HeatPumpTile(state: HeatPumpState, onOpen: () -> Unit, onControl: (PumpCommand) -> Unit) {
    if (state.access == PumpAccess.Hidden || state.access == null && state.error == null) return
    val status = state.status
    val accent = if (status?.mode == "cold") ColorTokens.Cyan else ColorTokens.Orange
    AppPanel(onClick = onOpen, enabled = !state.pending) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIconTile(Icons.Outlined.HeatPump, accent.foreground, accent.container)
                Column(Modifier.weight(1f)) {
                    Text("空气能热泵", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        state.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.error != null || (status?.fault ?: 0) > 0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PumpPower(state, onControl)
            }
            if (status != null && status.online && state.error == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppMetricCell("回水温度", status.water.reading("℃"), Modifier.weight(1f), accent.foreground)
                    AppMetricCell("目标水温", status.target.degrees(), Modifier.weight(1f))
                    AppMetricCell("估算功率", status.watts.powerLabel(), Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PumpPower(state: HeatPumpState, onControl: (PumpCommand) -> Unit) {
    val on = state.status?.power
    var confirm by remember(on, state.status?.online, state.access, state.error) { mutableStateOf(false) }
    if (on == null || !state.status.online || state.error != null || state.access != PumpAccess.Manage) {
        if (state.access == PumpAccess.View) AppStatusBadge("只读", AppStatusSemantic.Neutral)
        return
    }
    AppSwitch(
        checked = on, onCheckedChange = { confirm = true }, enabled = state.canControl,
        modifier = Modifier.semantics { contentDescription = "空气能电源" },
    )
    if (confirm && state.canControl) {
        val action = if (on) "关闭" else "开启"
        AppConfirmDialog(
            title = "${action}空气能？", detail = "确认后将立即${action}热泵，请确认现场安全。",
            confirmLabel = "确认$action", icon = Icons.Outlined.PowerSettingsNew,
            onDismiss = { confirm = false },
            onConfirm = {
                confirm = false
                onControl(PumpCommand.Power(!on))
            },
        )
    }
}

@Composable
internal fun HeatPumpScreen(
    state: HeatPumpState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onControl: (PumpCommand) -> Unit,
    onLoadWeek: () -> Unit,
) {
    AppSubPage(
        title = "空气能热泵", onBack = onBack, contentPadding = contentPadding,
        refreshing = state.refreshing, onRefresh = onRefresh,
        actions = {
            AppHeaderIconButton(Icons.Outlined.Tune, "智能设置", onSettings,
                enabled = !state.pending && state.access in listOf(PumpAccess.Manage, PumpAccess.View))
        },
    ) {
        state.error?.let { item { AppFeedbackBanner(it, error = true, onRetry = onRefresh, showCloseButton = false) } }
        val status = state.status
        if (status == null) {
            if (state.error == null) item { AppLoadingState("正在同步热泵状态") }
            return@AppSubPage
        }
        val failed = state.failed - "七日能耗"
        if (failed.isNotEmpty()) item {
            AppFeedbackBanner("${failed.joinToString("、")}更新失败", error = true, onRetry = onRefresh)
        }
        item {
            AppSectionColumns(
                leading = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PumpControls(state, status, onControl)
                        AppPanel {
                            AppActionRow(
                                title = "智能设置", icon = Icons.Outlined.Schedule,
                                subtitle = when {
                                    state.schedule?.timed == true -> "分时温控 · 默认 ${state.schedule.baseline}℃"
                                    state.schedule?.smart == true -> "谷电 ${state.schedule.valley}℃ · 峰电 ${state.schedule.peak}℃"
                                    state.schedule != null -> "谷电定时与分时温控均已关闭"
                                    else -> "谷电定时与分时温控"
                                },
                                onClick = onSettings, enabled = !state.pending && state.access != null,
                            )
                        }
                    }
                },
                trailing = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PumpEnergyPanel(state, onLoadWeek)
                        PumpDiagnostics(state, status)
                    }
                },
            )
        }
    }
}

@Composable
private fun PumpControls(state: HeatPumpState, status: PumpStatus, onControl: (PumpCommand) -> Unit) {
    val active = state.canControl && status.power == true
    var editingTank by remember(status.mode, status.power, status.online) { mutableStateOf<Boolean?>(null) }
    var mode by remember(status.mode, status.power) { mutableStateOf<String?>(null) }
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                val semantic = when {
                    state.error != null || (status.fault ?: 0) > 0 -> AppStatusSemantic.Error
                    !status.online -> AppStatusSemantic.Neutral
                    state.pending || status.defrost -> AppStatusSemantic.Info
                    else -> AppStatusSemantic.Success
                }
                AppStatusBadge(state.label, semantic)
                PumpPower(state, onControl)
            }
            TemperatureDial(status)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppMetricCell("室外温度", status.outdoor.reading("℃"), Modifier.weight(1f), centered = true)
                AppMetricCell("出水温度", status.outlet.reading("℃"), Modifier.weight(1f), centered = true)
                AppMetricCell("估算功率", status.watts.powerLabel(), Modifier.weight(1f), centered = true)
            }
            if (!status.online || state.error != null) {
                Text("以上为上次同步的读数，设备状态恢复后可操作。", style = MaterialTheme.typography.bodySmall)
            }
            AppSegmentedControl(
                options = listOf("heating", "cold"), selected = status.mode, onSelect = { mode = it },
                label = { if (it == "heating") "制热" else "制冷" }, enabled = active, modifier = Modifier.fillMaxWidth(),
            )
            AppInsetPanel {
                Column {
                    listOf(false, true).forEach { tank ->
                        val degrees = if (tank) status.tankTarget else status.target
                        AppActionRow(
                            title = if (tank) "水箱设温" else "目标水温",
                            subtitle = if (tank) "20–60℃" else "15–60℃",
                            enabled = active && degrees != null, onClick = { editingTank = tank },
                            trailingContent = {
                                Text(degrees?.let { "$it℃  ›" } ?: "未同步", style = MaterialTheme.typography.titleMedium,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                        )
                    }
                }
            }
            if (state.schedule?.let { it.smart || it.timed } == true) {
                Text("自动调温已开启，手动设温可能被下一次定时任务调整。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (!active) return
    mode?.let { selected ->
        val label = if (selected == "heating") "制热" else "制冷"
        AppConfirmDialog(
            title = "切换至${label}模式？", detail = "设备确认后将更新运行模式和目标水温。",
            confirmLabel = "切换模式", icon = Icons.Outlined.HeatPump, onDismiss = { mode = null },
            onConfirm = { mode = null; onControl(PumpCommand.Mode(selected == "heating")) },
        )
    }
    editingTank?.let { tank ->
        val initial = (if (tank) status.tankTarget else status.target) ?: return@let
        val min = if (tank) 20 else 15
        val title = if (tank) "水箱设温" else "目标水温"
        var selected by remember(initial) { mutableIntStateOf(initial.coerceIn(min, 60)) }
        AppDialog(
            title = title, subtitle = "当前设定 $initial℃ · 可调 $min–60℃", onDismissRequest = { editingTank = null },
            footer = {
                AppButton("设为 $selected℃", {
                    editingTank = null
                    onControl(PumpCommand.Target(selected, tank))
                }, Modifier.fillMaxWidth(), enabled = selected != initial)
            },
        ) {
            TemperatureStepper(title, selected, min, onChange = { selected = it })
        }
    }
}

@Composable
internal fun TemperatureStepper(label: String, value: Int, min: Int = 15, enabled: Boolean = true, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        AppHeaderIconButton(Icons.Outlined.Remove, "降低$label", { onChange(value - 1) },
            enabled = enabled && value > min, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        Text("$value℃", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        AppHeaderIconButton(Icons.Outlined.Add, "升高$label", { onChange(value + 1) },
            enabled = enabled && value < 60, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    }
}

@Composable
private fun TemperatureDial(status: PumpStatus) {
    val color = when {
        !status.online || status.power != true -> MaterialTheme.colorScheme.onSurfaceVariant
        status.mode == "cold" -> ColorTokens.Cyan.foreground
        else -> ColorTokens.Orange.foreground
    }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val marker = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1.24f)) {
            val radius = size.width * .45f
            val origin = Offset(center.x, radius + 6.dp.toPx())
            fun point(index: Float, distance: Float): Offset {
                val angle = Math.toRadians(144.0 + index * 252.0 / 60)
                return origin + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * distance
            }
            for (i in 0..60) {
                val length = if (i % 5 == 0) 14.dp.toPx() else 8.dp.toPx()
                drawLine(if (i <= (status.water ?: -1.0)) color else track,
                    point(i.toFloat(), radius - length), point(i.toFloat(), radius), 3.dp.toPx(), StrokeCap.Round)
            }
            status.target?.let { drawCircle(marker, 5.dp.toPx(), point(it.toFloat(), radius - 5.dp.toPx())) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 24.dp)) {
            Text("回水温度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(status.water.reading("℃"), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text("目标 ${status.target.degrees()}", color = marker, style = MaterialTheme.typography.labelLarge)
        }
    }
}
