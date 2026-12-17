package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.alpha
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
import cn.pxyb.mycontrol.ui.theme.Ink
import cn.pxyb.mycontrol.ui.theme.Surface
import cn.pxyb.mycontrol.ui.theme.InkMuted
import cn.pxyb.mycontrol.ui.theme.Border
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
    val blue = ColorTokens.Blue
    val dot = when {
        state.error != null || (status.fault ?: 0) > 0 -> MaterialTheme.colorScheme.error
        !status.online -> MaterialTheme.colorScheme.onSurfaceVariant
        state.pending || status.defrost -> blue.foreground
        else -> ColorTokens.Green.foreground
    }
    AppPanel(containerColor = blue.container) {
        Row(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(blue.container, blue.border)))
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1.12f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(dot, CircleShape))
                    Text(state.label, style = MaterialTheme.typography.labelLarge)
                }
                Text(status.water.reading("℃"), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text("回水温度", style = MaterialTheme.typography.bodyMedium)
                Text("出水 ${status.outlet.reading("℃")}  ·  室外 ${status.outdoor.reading("℃")}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                PumpPower(state, onControl, compact = false)
                HeatPumpIllustration(status.online && status.power == true)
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

@Composable
private fun HeatPumpIllustration(running: Boolean) {
    Canvas(Modifier.widthIn(max = 174.dp).fillMaxWidth().aspectRatio(1.58f).alpha(if (running) 1f else .66f)) {
        // 固定透视坐标，机身和风扇随可用宽度等比缩放。
        scale(size.width / 190f, pivot = Offset.Zero) {
            drawOval(Ink.copy(alpha = .12f), Offset(7f, 98f), androidx.compose.ui.geometry.Size(176f, 21f))
            drawLine(InkMuted, Offset(20f, 99f), Offset(42f, 101f), 11f)
            drawLine(InkMuted, Offset(116f, 106f), Offset(137f, 108f), 11f)
            val top = Path().apply {
                moveTo(5f, 17f); lineTo(48f, 4f); lineTo(184f, 13f); lineTo(143f, 27f); close()
            }
            drawPath(top, lerp(Surface, Border, .45f))
            val side = Path().apply {
                moveTo(143f, 27f); lineTo(184f, 13f); lineTo(184f, 94f); lineTo(143f, 111f); close()
            }
            drawPath(side, Brush.horizontalGradient(listOf(lerp(Border, InkMuted, .25f), InkMuted), 143f, 200f))
            repeat(12) { i ->
                drawLine(Ink.copy(alpha = .5f), Offset(150f, 31f + i * 6), Offset(178f, 21f + i * 6), 1.8f)
            }
            val front = Path().apply {
                moveTo(5f, 17f); lineTo(143f, 27f); lineTo(143f, 111f); lineTo(5f, 101f); close()
            }
            drawPath(front, Brush.verticalGradient(listOf(Surface, lerp(Border, InkMuted, .12f)), 20f, 110f))
            drawLine(Border, Offset(98f, 25f), Offset(98f, 107f))
            drawLine(Ink, Offset(105f, 40f), Offset(136f, 42f), 8f)
            drawCircle(if (running) ColorTokens.GreenDark.foreground else InkMuted, 1.8f, Offset(130f, 41f))
            repeat(5) { i ->
                drawLine(InkMuted.copy(alpha = .7f), Offset(110f, 77f + i * 4), Offset(133f, 79f + i * 4), 1.5f)
            }
            val hub = Offset(51f, 62f)
            drawCircle(InkMuted, 39f, hub)
            drawCircle(Ink, 37f, hub)
            val blade = Path().apply {
                moveTo(51f, 62f)
                cubicTo(20f, 60f, 12f, 38f, 46f, 28f)
                quadraticTo(38f, 45f, 51f, 62f)
            }
            repeat(5) { rotate(it * 72f, hub) { drawPath(blade, InkMuted) } }
            val grille = Border.copy(alpha = .62f)
            repeat(10) { drawCircle(grille, 8f + 3.2f * it, hub, style = Stroke(.7f)) }
            repeat(12) { rotate(it * 30f, hub) { drawLine(grille, hub, Offset(51f, 25f), .8f) } }
            drawCircle(Ink, 8f, hub)
            drawCircle(InkMuted, 4f, hub)
        }
    }
}
