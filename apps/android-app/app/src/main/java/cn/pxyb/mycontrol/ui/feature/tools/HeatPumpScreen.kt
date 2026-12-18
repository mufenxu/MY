package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.PumpAccess
import cn.pxyb.mycontrol.data.PumpCommand
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.*
import cn.pxyb.mycontrol.ui.components.feedback.*
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.layout.*
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.util.Locale
import kotlin.math.roundToInt

internal fun Double?.reading(unit: String, decimals: Int = 1): String =
    this?.let { String.format(Locale.ROOT, "%.${decimals}f", it) + unit } ?: "—"

internal fun Double?.powerLabel() = if (this != null && this >= 1000) (this / 1000).reading(" kW", 2) else reading(" W", 0)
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
    status.frequency == 0.0 -> "在线 · 待机"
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
private fun PumpPower(state: HeatPumpState, onControl: (PumpCommand) -> Unit, compact: Boolean = true) {
    val on = state.status?.power
    var confirm by remember(on, state.status?.online, state.access, state.error) { mutableStateOf(false) }
    if (on == null || !state.status.online || state.error != null || state.access != PumpAccess.Manage) {
        if (state.access == PumpAccess.View) AppStatusBadge("只读", AppStatusSemantic.Neutral)
        return
    }
    if (compact) {
        AppSwitch(
            checked = on, onCheckedChange = { confirm = true }, enabled = state.canControl,
            modifier = Modifier.semantics { contentDescription = "空气能电源" },
        )
    } else {
        val colors = MaterialTheme.colorScheme
        AppHeaderIconButton(
            Icons.Outlined.PowerSettingsNew, if (on) "关闭空气能" else "开启空气能", { confirm = true },
            size = 44.dp, enabled = state.canControl, loading = state.pending,
            iconTint = if (on) colors.onPrimary else colors.primary,
            containerColor = if (on) colors.primary else colors.surface,
        )
    }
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
                        PumpOverview(state, status, onControl)
                        PumpControls(state, status, onControl)
                    }
                },
                trailing = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PumpEnergyPanel(state, onLoadWeek)
                        PumpShortcuts(state, status, onSettings)
                    }
                },
            )
        }
    }
}

@Composable
private fun PumpOverview(state: HeatPumpState, status: PumpStatus, onControl: (PumpCommand) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var xray by rememberSaveable { mutableStateOf(false) }
    val toggleExpanded = {
        expanded = !expanded
        if (!expanded) xray = false
    }
    val powered = state.error == null && status.online && status.power == true && (status.fault ?: 0) == 0
    val accent = when {
        !powered || status.defrost -> ColorTokens.Blue
        status.mode == "heating" -> ColorTokens.Orange
        status.mode == "cold" -> ColorTokens.Cyan
        else -> ColorTokens.Blue
    }
    val dot = when {
        state.error != null || (status.fault ?: 0) > 0 -> MaterialTheme.colorScheme.error
        !status.online -> MaterialTheme.colorScheme.onSurfaceVariant
        state.pending || status.defrost -> accent.foreground
        else -> ColorTokens.Green.foreground
    }
    AppPanel(containerColor = accent.container) {
        Column(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(accent.container, accent.border)))
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                Text(state.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                if (expanded) {
                    val colors = MaterialTheme.colorScheme
                    AppHeaderIconButton(
                        Icons.Outlined.Layers,
                        if (xray) "关闭内部透视" else "开启内部透视",
                        { xray = !xray },
                        iconTint = if (xray) colors.onPrimary else colors.onSurface,
                        containerColor = if (xray) colors.primary else null,
                    )
                }
                AppHeaderIconButton(
                    if (expanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    if (expanded) "收起热泵模型" else "放大热泵模型", toggleExpanded,
                )
                PumpPower(state, onControl, compact = false)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!expanded) {
                    Column(Modifier.weight(1.12f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(status.water.reading("℃"), style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold)
                        Text("回水温度", style = MaterialTheme.typography.bodyMedium)
                        Text("出水 ${status.outlet.reading("℃")}  ·  室外 ${status.outdoor.reading("℃")}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HeatPumpModel(status, powered, expanded, xray, toggleExpanded, Modifier.weight(1f))
            }
            if (expanded) {
                AppSegmentedControl(
                    options = listOf(false, true),
                    selected = xray,
                    onSelect = { xray = it },
                    label = { if (it) "内部透视" else "整机外观" },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                )
                FlowRow(
                    Modifier.fillMaxWidth(), maxItemsInEachRow = 3,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppMetricCell("回水温度", status.water.reading("℃"), Modifier.weight(1f))
                    AppMetricCell("出水温度", status.outlet.reading("℃"), Modifier.weight(1f))
                    AppMetricCell("室外温度", status.outdoor.reading("℃"), Modifier.weight(1f))
                    AppMetricCell("目标水温", status.target.degrees(), Modifier.weight(1f))
                    AppMetricCell("水箱温度", status.sensors["水箱温度"].reading("℃"), Modifier.weight(1f))
                    AppMetricCell("水箱设温", status.tankTarget.degrees(), Modifier.weight(1f))
                }
                Text("拖动可 360° 旋转查看，轻点收起。风扇动画按主机运行频率示意。",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (!status.online || state.error != null) {
        Text("当前显示上次同步的读数，恢复连接后可操作。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PumpControls(state: HeatPumpState, status: PumpStatus, onControl: (PumpCommand) -> Unit) {
    val active = state.canControl && status.power == true
    var mode by remember(status.mode, active) { mutableStateOf<String?>(null) }
    // 只在设备设定值或可控状态改变时清除草稿，常规遥测刷新不打断调温。
    var water by remember(status.target, status.mode, status.online, status.power, state.access, state.error) {
        mutableStateOf<Int?>(null)
    }
    var tank by remember(status.tankTarget, status.mode, status.online, status.power, state.access, state.error) {
        mutableStateOf<Int?>(null)
    }
    val dirty = water != null || tank != null
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("温度控制", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AppSegmentedControl(
                    options = listOf("heating", "cold"), selected = status.mode, onSelect = { mode = it },
                    label = { if (it == "heating") "制热" else "制冷" }, enabled = active && !dirty,
                    modifier = Modifier.width(144.dp),
                )
            }
            TemperatureSlider("目标水温", water ?: status.target, 15, active) { water = it.takeUnless { it == status.target } }
            TemperatureSlider("水箱温度", tank ?: status.tankTarget, 20, active) { tank = it.takeUnless { it == status.tankTarget } }
            if (dirty) {
                if (state.schedule?.let { it.smart || it.timed } == true) {
                    Text("自动调温已开启，下次定时任务可能调整水温。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppSecondaryButton("撤销", { water = null; tank = null }, compact = true)
                    val summary = listOfNotNull(water?.let { "水温 $it°" }, tank?.let { "水箱 $it°" }).joinToString(" · ")
                    AppButton("确认$summary", {
                        onControl(PumpCommand.Targets(water, tank))
                        water = null
                        tank = null
                    }, Modifier.weight(1f), enabled = active, compact = true)
                }
            }
        }
    }
    mode?.let { selected ->
        val label = if (selected == "heating") "制热" else "制冷"
        AppConfirmDialog(
            title = "切换至${label}模式？", detail = "设备确认后将更新运行模式和目标水温。",
            confirmLabel = "切换模式", icon = Icons.Outlined.HeatPump, onDismiss = { mode = null },
            onConfirm = { mode = null; onControl(PumpCommand.Mode(selected == "heating")) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemperatureSlider(label: String, value: Int?, min: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = if (enabled) colors.primary else colors.outline
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        if (value == null) {
            Spacer(Modifier.weight(1f))
            Text("未同步", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            return@Row
        }
        val fraction = ((value - min).toFloat() / (60 - min)).coerceIn(0f, 1f)
        Slider(
            value = value.toFloat(), onValueChange = { onChange(it.roundToInt()) },
            valueRange = min.toFloat()..60f, steps = 60 - min - 1, enabled = enabled,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = label
                stateDescription = "$value 摄氏度"
            },
            thumb = {
                Box(Modifier.size(20.dp).background(colors.surface, CircleShape).border(4.dp, accent, CircleShape))
            },
            track = {
                Box(Modifier.fillMaxWidth().height(7.dp).background(colors.surfaceContainerHigh, CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent, CircleShape))
                }
            },
        )
        Text(value.degrees(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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
