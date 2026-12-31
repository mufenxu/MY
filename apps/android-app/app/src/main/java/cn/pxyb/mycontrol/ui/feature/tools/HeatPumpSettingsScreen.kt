package cn.pxyb.mycontrol.ui.feature.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.PumpAccess
import cn.pxyb.mycontrol.data.PumpPeriod
import cn.pxyb.mycontrol.data.PumpSchedule
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.*
import cn.pxyb.mycontrol.ui.components.feedback.*
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.layout.*
import cn.pxyb.mycontrol.ui.components.picker.AppTimePickerModal
import java.util.UUID

@Composable
internal fun HeatPumpSettingsScreen(
    state: HeatPumpState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onEdit: (PumpSchedule) -> Unit,
    onSave: () -> Unit,
) {
    var discard by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var removing by remember { mutableStateOf<Int?>(null) }
    val config = state.draft
    val enabled = state.access == PumpAccess.Manage && !state.saving && !state.refreshing && state.error == null
    val back = {
        if (!state.saving) {
            if (state.dirty) discard = true else onBack()
        }
    }
    BackHandler(enabled = state.dirty || state.saving, onBack = back)
    AppSubPage(
        title = "智能设置", onBack = back, contentPadding = contentPadding,
        refreshing = state.refreshing, onRefresh = if (state.dirty || state.saving) null else onRefresh,
    ) {
        if (state.error != null) {
            item { AppFeedbackBanner(state.error, error = true, onRetry = onRefresh, showCloseButton = false) }
            return@AppSubPage
        }
        if (config == null) {
            item { AppLoadingState("正在读取温控设置") }
            return@AppSubPage
        }
        if (state.access == PumpAccess.View) item {
            AppFeedbackBanner("当前账号只能查看智能设置。", type = AppFeedbackType.Info, showCloseButton = false)
        }
        item {
            AppPanel {
                Column {
                    AppSwitchRow("智能谷电定时", config.smart, { onEdit(config.copy(smart = it)) },
                        icon = Icons.Outlined.Bolt, enabled = enabled, subtitle = "谷电时段为 13:00–17:00 和 20:00–次日 08:00")
                    if (config.smart) {
                        AppDivider()
                        ScheduleTemperature("谷电储能温度", config.valley, enabled) { onEdit(config.copy(valley = it)) }
                        ScheduleTemperature("峰电保温温度", config.peak, enabled) { onEdit(config.copy(peak = it)) }
                    }
                }
            }
        }
        item {
            AppPanel {
                Column {
                    AppSwitchRow("分时温控", config.timed, { onEdit(config.copy(timed = it)) },
                        icon = Icons.Outlined.Schedule, enabled = enabled, subtitle = "自定义每天的温控时段，优先于谷电定时")
                    if (config.timed) {
                        AppDivider()
                        ScheduleTemperature("非时段默认温度", config.baseline, enabled) { onEdit(config.copy(baseline = it)) }
                    }
                }
            }
        }
        if (config.timed) {
            item {
                AppSectionHeader("温控时段", subtitle = "${config.periods.size} / 12", trailing = {
                    if (state.access == PumpAccess.Manage) AppTextAction("添加时段", { editing = config.periods.size },
                        enabled = enabled && config.periods.size < 12)
                })
            }
            if (config.periods.isEmpty()) item {
                Text("未添加时段，全天使用默认温度。", style = MaterialTheme.typography.bodyMedium)
            }
            // 有 UUID 的时段按 id 重组（删除中间项不再错位）；legacy 数据无 id 时退化为
            // 索引 key，保持与旧行为一致且不会撞 key。
            itemsIndexed(config.periods, key = { index, period -> period.id.ifBlank { "#$index" } }) { index, period ->
                AppPanel {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                        AppActionRow(
                            title = period.rangeLabel, subtitle = "目标水温 ${period.target}℃",
                            modifier = Modifier.weight(1f), onClick = if (enabled) ({ editing = index }) else null,
                            trailingContent = null,
                        )
                        if (state.access == PumpAccess.Manage) {
                            AppHeaderIconButton(Icons.Outlined.Edit, "编辑时段", { editing = index }, enabled = enabled)
                            AppHeaderIconButton(Icons.Outlined.DeleteOutline, "删除时段", { removing = index },
                                enabled = enabled, iconTint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            Text("按服务器时间执行。两项同时开启时，仅执行分时温控，包括非时段默认温度。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state.access == PumpAccess.Manage) item {
            val error = config.validationError()
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            AppButton("保存设置", { confirm = true }, Modifier.fillMaxWidth(), loading = state.saving,
                enabled = enabled && state.dirty && error == null)
        }
    }

    if (discard) AppConfirmDialog(
        title = "放弃未保存的修改？", detail = "服务器上的温控设置将保持不变。", confirmLabel = "放弃修改",
        onDismiss = { discard = false }, onConfirm = {
            discard = false
            state.schedule?.let(onEdit)
            onBack()
        }, icon = Icons.AutoMirrored.Outlined.Undo, danger = true,
    )
    if (config == null || !enabled) return
    if (confirm) AppConfirmDialog(
        title = "保存智能设置？", detail = "服务器将立即检查当前时段，可能马上改变设备目标温度。",
        confirmLabel = "确认保存", onDismiss = { confirm = false }, onConfirm = { confirm = false; onSave() },
        icon = Icons.Outlined.Schedule,
    )
    removing?.let { index ->
        val period = config.periods.getOrNull(index) ?: return@let
        AppConfirmDialog(
            title = "删除温控时段？", detail = "${period.rangeLabel} · ${period.target}℃，保存设置后生效。",
            confirmLabel = "删除", danger = true, icon = Icons.Outlined.DeleteOutline, onDismiss = { removing = null },
            onConfirm = {
                onEdit(config.copy(periods = config.periods.filterIndexed { i, _ -> i != index }))
                removing = null
            },
        )
    }
    editing?.let { index ->
        PeriodEditor(config, index, onDismiss = { editing = null }, onApply = { onEdit(it); editing = null })
    }
}

private val PumpPeriod.rangeLabel get() = "$start – ${if (end < start) "次日 " else ""}$end"

@Composable
private fun ScheduleTemperature(title: String, value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.widthIn(max = 176.dp)) {
            TemperatureStepper(title, value, enabled = enabled, onChange = onChange)
        }
    }
}

@Composable
private fun PeriodEditor(config: PumpSchedule, index: Int, onDismiss: () -> Unit, onApply: (PumpSchedule) -> Unit) {
    val existing = config.periods.getOrNull(index)
    var period by remember(index) {
        mutableStateOf(existing ?: PumpPeriod(UUID.randomUUID().toString(), "08:00", "22:00", 45))
    }
    var pickStart by remember { mutableStateOf<Boolean?>(null) }
    val candidate = config.copy(periods = config.periods.toMutableList().apply {
        if (existing == null) add(period) else set(index, period)
    }.sortedBy { it.start })
    val error = candidate.validationError()
    AppDialog(
        title = if (existing == null) "添加温控时段" else "编辑温控时段",
        subtitle = "结束早于开始时，时段延续到次日。", onDismissRequest = onDismiss,
        footer = { AppButton("完成", { onApply(candidate) }, Modifier.fillMaxWidth(), enabled = error == null) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppPickerField("开始时间", period.start, { pickStart = true }, Modifier.weight(1f))
                AppPickerField(if (period.end < period.start) "次日结束" else "结束时间", period.end,
                    { pickStart = false }, Modifier.weight(1f))
            }
            Text("目标水温", style = MaterialTheme.typography.titleSmall)
            TemperatureStepper("目标水温", period.target) { period = period.copy(target = it) }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
    pickStart?.let { start ->
        AppTimePickerModal(
            title = if (start) "开始时间" else "结束时间", currentTime = if (start) period.start else period.end,
            onDismiss = { pickStart = null },
            onConfirm = { period = if (start) period.copy(start = it) else period.copy(end = it); pickStart = null },
        )
    }
}
