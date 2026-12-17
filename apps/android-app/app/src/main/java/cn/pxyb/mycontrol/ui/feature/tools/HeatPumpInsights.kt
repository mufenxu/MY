package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.PumpStatus
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.*
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.util.DateTimeUtils

@Composable
internal fun PumpEnergyPanel(state: HeatPumpState, onLoadWeek: () -> Unit) {
    var analysis by remember { mutableStateOf(false) }
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("主机功率", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AppTextAction("用电分析", { analysis = true }, color = MaterialTheme.colorScheme.primary, showChevron = true)
            }
            PumpTrend(state, water = false)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppMetricCell("估算总功率", state.status?.watts.powerLabel(), Modifier.weight(1f), centered = true)
                AppMetricCell("今日用电", state.today?.kwh.reading(" kWh", 2), Modifier.weight(1.18f), centered = true)
                AppMetricCell("预估电费", state.today?.cost.reading(" 元", 2), Modifier.weight(1f), centered = true)
            }
        }
    }
    if (analysis) {
        var tab by remember { mutableStateOf("主机功率") }
        AppDialog(title = "用电分析", onDismissRequest = { analysis = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppSegmentedControl(
                    listOf("主机功率", "回水温度", "七日用电"), tab,
                    onSelect = {
                        tab = it
                        if (it == "七日用电") onLoadWeek()
                    }, label = { it },
                )
                if (tab == "七日用电") {
                    WeeklyUsage(state, onLoadWeek)
                } else {
                    PumpTrend(state, water = tab == "回水温度", detailed = true)
                    AppDetailRow("今日用电", state.today?.kwh.reading(" kWh", 2))
                    AppDetailRow("今日预估电费", state.today?.cost.reading(" 元", 2))
                    Text("实时总功率包含开机时的循环泵估算用电，历史曲线仅估算主机功率。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PumpTrend(state: HeatPumpState, water: Boolean, detailed: Boolean = false) {
    val samples = remember(state.history, water) {
        state.history.orEmpty().mapNotNull { item ->
            (if (water) item.water else item.watts)?.let { item.time to it }
        }
    }
    if (samples.isEmpty()) {
        val loading = state.history == null && "历史趋势" !in state.failed
        Text(if (loading) "正在读取趋势…" else "近 24 小时暂无采样记录",
            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val values = samples.map { it.second }
    if (detailed) {
        val unit = if (water) "℃" else " W"
        val digits = if (water) 1 else 0
        val low = values.minOrNull().reading(unit, digits)
        val high = values.maxOrNull().reading(unit, digits)
        Text("最低 $low   ·   最高 $high", style = MaterialTheme.typography.labelMedium)
    }
    TelemetrySmoothAreaChart(values, if (water) ColorTokens.Cyan.foreground else ColorTokens.Blue.foreground)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(samples.first().first, "近 24 小时", samples.last().first).forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WeeklyUsage(state: HeatPumpState, onLoadWeek: () -> Unit) {
    val days = state.week
    when {
        "七日能耗" in state.failed -> AppFeedbackBanner("无法获取七日能耗", error = true, onRetry = onLoadWeek)
        days == null -> AppLoadingState("正在读取能耗")
        days.isEmpty() -> Text("暂无能耗记录")
        else -> {
            val max = days.maxOf { it.kwh }.takeIf { it > 0 } ?: 1.0
            Text("合计 ${days.sumOf { it.kwh }.reading(" kWh", 2)}", style = MaterialTheme.typography.headlineSmall)
            Text("预估电费 ${days.sumOf { it.cost }.reading(" 元", 2)}", style = MaterialTheme.typography.bodyMedium)
            days.forEach { day ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppDetailRow(day.date, "${day.kwh.reading(" kWh", 2)} · ${day.cost.reading(" 元", 2)}")
                    LinearProgressIndicator(progress = { (day.kwh / max).toFloat() }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun PumpShortcuts(state: HeatPumpState, status: PumpStatus, onSettings: () -> Unit) {
    var diagnostics by remember { mutableStateOf(false) }
    val fault = status.fault?.takeIf { it > 0 }
    val protections = listOf("电流过大限频", "排气过高限频", "盘管制冷限频", "模块过热限频", "系统高压限频", "电压保护", "节流后低温限频")
        .filterIndexed { index, _ -> status.protection and (1 shl index) != 0 }
    if (fault != null) Text("E$fault · ${faultDescription(fault)}", color = MaterialTheme.colorScheme.error)
    if (protections.isNotEmpty()) Text(protections.joinToString(" · "), color = ColorTokens.Amber.foreground)
    val schedule = when {
        state.schedule?.timed == true -> "分时温控"
        state.schedule?.smart == true -> "谷电定时"
        state.schedule != null -> "未启用"
        else -> "温控计划"
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PumpShortcut("智能设置", schedule, Icons.Outlined.CalendarMonth, Modifier.weight(1f).fillMaxHeight(),
            enabled = !state.pending && state.access != null, onClick = onSettings)
        PumpShortcut("运行参数", "负荷 ${status.load.reading("%", 0)}", Icons.Outlined.MonitorHeart,
            Modifier.weight(1f).fillMaxHeight(), onClick = { diagnostics = true })
    }
    if (diagnostics) {
        AppDialog(title = "运行参数", onDismissRequest = { diagnostics = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppDetailRow("运行频率", status.frequency.reading(" Hz", 0))
                AppDetailRow("目标频率", status.targetFrequency.reading(" Hz", 0))
                AppDetailRow("运行负荷", status.load.reading("%", 0))
                status.load?.let { LinearProgressIndicator(progress = { it.toFloat() / 100 }, modifier = Modifier.fillMaxWidth()) }
                AppDetailRow("估算制热能效（COP）", status.cop.reading(""))
                AppDivider(paddingStart = 0.dp, paddingEnd = 0.dp)
                AppDetailRow("输入电压", status.voltage.reading(" V", 0))
                AppDetailRow("运行电流", status.current.reading(" A"))
                status.sensors.forEach { (label, value) ->
                    AppDetailRow(label, if (label == "母线电压") value.reading(" V", 0) else value.reading("℃"))
                }
                state.health?.let { health ->
                    AppDetailRow("云端配置", if (health.configured) "已配置" else "未配置")
                    AppDetailRow("消息通道", if (health.connected) "已连接" else "未连接")
                    AppDetailRow("最近云端同步", DateTimeUtils.formatPlatformTime(health.cloudSync))
                }
                val source = when (status.source) {
                    "realtime-push" -> "实时推送"
                    "cache" -> "服务端缓存"
                    "cloud-api" -> "云端同步"
                    else -> "状态更新时间"
                }
                Text("$source · ${DateTimeUtils.formatPlatformTime(status.updated)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PumpShortcut(
    title: String, detail: String, icon: ImageVector, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit,
) {
    AppPanel(modifier, onClick = onClick, enabled = enabled) {
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIconTile(icon, ColorTokens.Blue.foreground, ColorTokens.Blue.container)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun faultDescription(code: Int) = when (code) {
    1, 50 -> "水箱温感故障"
    2 -> "水温传感器故障"
    3 -> "回水温感故障"
    4 -> "室外冷凝器感温故障"
    5 -> "室外环境温感故障"
    6 -> "压缩机排气感温故障"
    7 -> "压缩机回气感温故障"
    8 -> "线控器与主板通信故障"
    9 -> "线控器与室外机通信故障"
    10 -> "泄压保护断开"
    11 -> "电流过大停机"
    12 -> "模块故障"
    13 -> "相序模块异常"
    14 -> "水流保护"
    15 -> "系统压力高保护"
    16 -> "过流保护"
    in 17..19 -> "${"UVW"[code - 17]} 相过流保护"
    20 -> "直流电压过压保护"
    21 -> "直流电压欠压保护"
    in 22..24 -> "${"UVW"[code - 22]} 相相位出错保护"
    in 25..27 -> "${"UVW"[code - 25]} 相相位偏移故障"
    28 -> "压缩机转速异常保护"
    29 -> "压缩机转子卡死故障"
    30 -> "PFC 过流保护"
    31 -> "PFC 过压保护"
    32 -> "PFC 欠压保护"
    33 -> "PFC 故障"
    34 -> "经济器进温感故障"
    35 -> "经济器出温感故障"
    36 -> "PFC 参数加载出错"
    37 -> "驱动参数加载出错"
    38 -> "直流电压反馈过压保护"
    39 -> "驱动通讯断开故障"
    40 -> "驱动执行超载"
    41 -> "制冷节流后温度过低保护"
    42 -> "2 号直流风机故障"
    43 -> "系统高压感温故障"
    44 -> "系统低压感温故障"
    45 -> "系统高压压力过高保护"
    46 -> "系统低压压力过低保护"
    61 -> "防冻保护"
    62 -> "环境温度过低保护"
    63 -> "压缩机启动失败"
    else -> "设备异常，请核对故障代码"
}
