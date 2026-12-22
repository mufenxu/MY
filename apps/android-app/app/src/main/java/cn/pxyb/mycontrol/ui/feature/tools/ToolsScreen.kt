package cn.pxyb.mycontrol.ui.feature.tools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.DeviceInfo
import cn.pxyb.mycontrol.data.DeviceTelemetryInsight
import cn.pxyb.mycontrol.data.IotScene
import cn.pxyb.mycontrol.data.PumpCommand
import cn.pxyb.mycontrol.data.TelemetryMetricSummary
import cn.pxyb.mycontrol.data.TelemetrySeriesPoint
import cn.pxyb.mycontrol.ui.components.button.AppNotificationButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSecondaryHeader
import cn.pxyb.mycontrol.ui.components.layout.AppSectionColumns
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.glassCardColor
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.navigation.MainTab
import cn.pxyb.mycontrol.ui.state.blocksAction
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.util.DateTimeUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolsScreen(
    state: ToolsUiState,
    pump: HeatPumpState,
    onPumpControl: (PumpCommand) -> Unit,
    onOpenPump: () -> Unit,
    contentPadding: PaddingValues,
    currentTab: MainTab,
    onRunScene: (String) -> Unit,
    onControlRelay: (String, String, Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenScenes: () -> Unit,
    focusedId: String? = null,
    onFocusConsumed: () -> Unit = {},
) {
    var confirmation by remember { mutableStateOf<IotScene?>(null) }
    var showConnectionDetails by rememberSaveable { mutableStateOf(false) }
    var selectedMetricTab by rememberSaveable { mutableStateOf(EnvironmentMetricTab.Temperature) }
    LaunchedEffect(currentTab) { confirmation = null }

    val targets = relayTargets()
    val canOperate = state.user?.role in setOf("operator", "super_admin")
    val iot = state.iot
    val sensorDevices = remember(iot?.devices) {
        iot?.devices.orEmpty().filter { it.temperature != null || it.humidity != null }
    }
    var selectedSensorId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(focusedId) {
        if (focusedId != null) selectedSensorId = focusedId
    }

    iot?.devices?.firstOrNull { it.id == focusedId }?.let { device ->
        AppDialog(
            title = device.name,
            subtitle = "搜索定位 · 设备状态",
            onDismissRequest = onFocusConsumed,
            footer = { AppSecondaryButton(text = "关闭", onClick = onFocusConsumed) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (device.online) "设备在线" else "设备离线", style = MaterialTheme.typography.bodyMedium)
                device.temperature?.let { Text("温度：$it ℃", style = MaterialTheme.typography.bodyMedium) }
                device.humidity?.let { Text("湿度：$it %", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    val sensorDevice = sensorDevices.firstOrNull { it.id == selectedSensorId } ?: sensorDevices.firstOrNull()
    val telemetryInsight = iot?.insights?.firstOrNull { it.deviceId == sensorDevice?.id }
    val isTablet = useTwoPaneLayout()
    val listState = rememberLazyListState()
    val activeRelayCount = targets.count { target ->
        iot?.devices?.firstOrNull { it.id == target.deviceId }?.relays?.get(target.relayId)?.equals("ON", ignoreCase = true) == true
    }
    val enabledRuleCount = iot?.rules?.count { it.enabled } ?: 0
    val pumpKnown = pump.status != null && pump.error == null
    val pumpOnline = pumpKnown && pump.status?.online == true
    val activeCount = activeRelayCount + if (pumpOnline && pump.status?.power == true) 1 else 0

    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSectionHeader(
                title = "常用设备",
                subtitle = if (activeCount > 0) "$activeCount 台已开启" else "暂无设备开启",
                accent = ColorTokens.Amber.foreground,
            )
            HeatPumpTile(pump, onOpenPump, onPumpControl)
            targets.chunked(2).forEach { rowTargets ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowTargets.forEach { target ->
                        val action = "relay:${target.deviceId}:${target.relayId}"
                        RelayControlTile(
                            target = target,
                            device = iot?.devices?.firstOrNull { it.id == target.deviceId },
                            mqttConnected = iot?.mqttConnected == true,
                            canOperate = canOperate,
                            busy = action in state.busyActions,
                            feedback = state.relayFeedback[action],
                            enabled = !state.busyActions.blocksAction(action),
                            onControlRelay = onControlRelay,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                    if (rowTargets.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            AppSectionHeader(
                title = "快捷场景",
                accent = ColorTokens.Purple.foreground,
                trailing = {
                    AppTextAction(
                        text = if (enabledRuleCount > 0) "全部 ($enabledRuleCount)" else "全部",
                        onClick = onOpenScenes,
                        showChevron = true,
                    )
                },
            )
            QuickScenesStrip(
                scenes = iot?.scenes.orEmpty(),
                canOperate = canOperate,
                busy = "scene" in state.busyActions,
                enabled = !state.busyActions.blocksAction("scene"),
                onRunScene = { confirmation = it },
                onOpenScenes = onOpenScenes,
            )
        }
    }

    val environment: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSectionHeader(
                title = "环境感知",
                subtitle = when {
                    sensorDevice == null -> "等待传感器接入"
                    sensorDevice.online -> "实时连线"
                    else -> "传感器离线"
                },
                accent = ColorTokens.Green.foreground,
            )
            if (sensorDevices.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sensorDevices.forEach { device ->
                        AppFilterChip(
                            label = device.name,
                            selected = sensorDevice?.id == device.id,
                            onClick = { selectedSensorId = device.id },
                        )
                    }
                }
            }
            UnifiedEnvironmentCard(
                device = sensorDevice,
                insight = telemetryInsight,
                refreshing = state.refreshing,
                selectedMetric = selectedMetricTab,
                onSelectMetric = { selectedMetricTab = it },
            )
        }
    }

    AppSubPage(
        title = "设备",
        onBack = {},
        showBack = false,
        contentPadding = contentPadding,
        listState = listState,
        refreshing = state.refreshing,
        onRefresh = onRefresh,
        header = { LightweightHeaderBanner(state.unreadAlerts, onOpenNotifications) },
    ) {
        state.cachedAtMillis?.let { cachedAt ->
            item(key = "tools-cache") {
                AppFeedbackBanner(
                    message = "设备数据更新于 ${DateTimeUtils.formatStandardTime(cachedAt)}，当前显示缓存。",
                    type = AppFeedbackType.Info,
                    showCloseButton = false,
                )
            }
        }
        item(key = "connection-summary") {
            DeviceConnectionSummaryCard(
                onlineCount = (iot?.devices?.count { it.online } ?: 0) + if (pumpOnline) 1 else 0,
                totalCount = (iot?.devices?.size ?: 0) + if (pumpKnown) 1 else 0,
                loaded = iot != null || pumpKnown,
                mqttConnected = iot?.mqttConnected == true,
                messagesReceived = iot?.messagesReceived ?: 0L,
                enabledRuleCount = enabledRuleCount,
                expanded = showConnectionDetails,
                onToggleExpanded = { showConnectionDetails = !showConnectionDetails },
            )
        }
        state.sectionError?.let { message ->
            item(key = "tools-error") {
                AppFeedbackBanner("设备数据暂不可用：$message", error = true, onRetry = onRefresh)
            }
        }
        item(key = "device-columns") {
            AppSectionColumns(
                leadingWeight = if (isTablet) 1.15f else 1f,
                leading = controls,
                trailing = environment,
            )
        }
    }

    confirmation?.let { scene ->
        ToolConfirmDialog(
            title = "运行“${scene.name}”？",
            detail = "场景包含 ${scene.actionCount} 个设备动作，执行结果将写入记录。",
            confirmLabel = "确认运行",
            onDismiss = { confirmation = null },
            onConfirm = {
                confirmation = null
                onRunScene(scene.id)
            },
        )
    }
}
