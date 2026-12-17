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

private data class RelayTarget(
    val deviceId: String,
    val relayId: String,
    val name: String,
    val description: String,
    val icon: ImageVector,
    val activeAccent: Color,
    val activeContainer: Color,
    val activeBorder: Color,
)

private enum class EnvironmentMetricTab(val label: String) {
    Temperature("温度"),
    Humidity("湿度"),
}

@Composable
private fun relayTargets() = listOf(
    RelayTarget(
        deviceId = "esp8266_living",
        relayId = "relay1",
        name = "客厅主灯",
        description = "客厅节点 · 通道 1",
        icon = Icons.Outlined.Lightbulb,
        activeAccent = ColorTokens.Amber.foreground,
        activeContainer = ColorTokens.Amber.container,
        activeBorder = ColorTokens.Amber.border,
    ),
    RelayTarget(
        deviceId = "relay_balcony",
        relayId = "relay2",
        name = "阳台智能插座",
        description = "阳台继电器 · 通道 2",
        icon = Icons.Outlined.PowerSettingsNew,
        activeAccent = ColorTokens.Green.foreground,
        activeContainer = ColorTokens.Green.container,
        activeBorder = ColorTokens.Green.border,
    ),
)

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

@Composable
private fun LightweightHeaderBanner(
    unreadCount: Int,
    onOpenNotifications: () -> Unit,
) {
    AppSecondaryHeader(
        title = "设备",
        subtitle = "设备控制 · 环境监测 · 场景联动",
        showBack = false,
        onBack = {},
        actions = {
            AppNotificationButton(unreadCount = unreadCount, onClick = onOpenNotifications, shape = CircleShape)
        },
    )
}

/** 顶部紧凑状态条：收拢在线设备、MQTT 状态与遥测统计，点击展开详情 */
@Composable
private fun DeviceConnectionSummaryCard(
    onlineCount: Int,
    totalCount: Int,
    loaded: Boolean,
    mqttConnected: Boolean,
    messagesReceived: Long,
    enabledRuleCount: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val dotColor = when {
        !loaded -> MaterialTheme.colorScheme.onSurfaceVariant
        mqttConnected && onlineCount > 0 -> ColorTokens.Green.foreground
        mqttConnected -> ColorTokens.Amber.foreground
        else -> ColorTokens.Red.foreground
    }
    val summaryTitle = if (!loaded) "正在读取设备状态" else "$onlineCount / $totalCount 台在线"
    val summarySubtitle = if (mqttConnected) "MQTT 已连接" else "MQTT 未连接"
    val compactMessages = formatCompactCount(messagesReceived)

    AppPanel(onClick = onToggleExpanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape),
                )
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = summaryTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "· $summarySubtitle",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AppStatusBadge(
                    label = "$compactMessages 消息",
                    semantic = if (mqttConnected) AppStatusSemantic.Info else AppStatusSemantic.Neutral,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起连接详情" else "展开连接详情",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(MotionTokens.standardTween()) + expandVertically(MotionTokens.softSpring()),
                exit = fadeOut(MotionTokens.exitTween()) + shrinkVertically(MotionTokens.softSpring()),
            ) {
                AppInsetPanel {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SummaryMetricItem(
                            label = "累计消息",
                            value = compactMessages,
                            accent = ColorTokens.Purple.foreground,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricItem(
                            label = "启用规则",
                            value = "$enabledRuleCount 条",
                            accent = ColorTokens.Blue.foreground,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricItem(
                            label = "通道状态",
                            value = if (mqttConnected) "健康" else "断开",
                            accent = if (mqttConnected) ColorTokens.Green.foreground else ColorTokens.Red.foreground,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricItem(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 2 列智能设备控制磁贴 */
@Composable
private fun RelayControlTile(
    target: RelayTarget,
    device: DeviceInfo?,
    mqttConnected: Boolean,
    canOperate: Boolean,
    busy: Boolean,
    feedback: RelayFeedback?,
    enabled: Boolean,
    onControlRelay: (String, String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = device?.relays?.get(target.relayId)?.uppercase()
    val isKnown = status == "ON" || status == "OFF"
    val isOn = status == "ON"
    val available = device?.online == true && mqttConnected
    val switchEnabled = enabled && canOperate && available && isKnown && !busy
    var pendingEnabled by remember(target.deviceId, target.relayId) { mutableStateOf<Boolean?>(null) }

    val animatedBg by animateColorAsState(
        targetValue = if (isOn) target.activeContainer else glassCardColor(),
        animationSpec = MotionTokens.standardTween(),
        label = "relay-tile-bg",
    )
    val animatedBorder by animateColorAsState(
        targetValue = if (isOn) target.activeBorder else Color.Transparent,
        animationSpec = MotionTokens.standardTween(),
        label = "relay-tile-border",
    )
    val iconContainer by animateColorAsState(
        targetValue = if (isOn) target.activeAccent else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = MotionTokens.standardTween(),
        label = "relay-icon-bg",
    )
    val iconTint by animateColorAsState(
        targetValue = if (isOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = MotionTokens.standardTween(),
        label = "relay-icon-tint",
    )

    val statusLabel = when {
        busy -> if (feedback == RelayFeedback.Waiting) "等待上报" else "发送中..."
        feedback == RelayFeedback.Unconfirmed -> "状态未确认"
        !isKnown -> "暂无状态"
        !available -> "设备离线"
        isOn -> "已开启"
        else -> "已关闭"
    }
    val statusColor = when {
        feedback == RelayFeedback.Unconfirmed -> ColorTokens.Amber.foreground
        isOn -> target.activeAccent
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    AppPanel(
        modifier = modifier,
        onClick = { pendingEnabled = !isOn },
        enabled = switchEnabled,
        containerColor = animatedBg,
        border = if (isOn) BorderStroke(1.dp, animatedBorder) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(iconContainer, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = target.icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }
                AppSwitch(
                    checked = isOn,
                    onCheckedChange = if (switchEnabled) {
                        { requested -> pendingEnabled = requested }
                    } else null,
                    enabled = switchEnabled,
                    tint = target.activeAccent,
                )
            }

            Spacer(Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = target.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = target.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (busy) {
                        AppCircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = target.activeAccent,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(statusColor, CircleShape),
                        )
                    }
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    pendingEnabled?.let { requestedEnabled ->
        AppConfirmDialog(
            title = if (requestedEnabled) "开启${target.name}？" else "关闭${target.name}？",
            detail = "设备：${device?.name ?: target.deviceId} · ${target.relayId}\n确认后会立即发送${if (requestedEnabled) "开启" else "关闭"}指令，实际设备状态会改变，请确认现场安全。",
            confirmLabel = if (requestedEnabled) "确认开启" else "确认关闭",
            icon = target.icon,
            danger = true,
            busy = busy,
            onDismiss = { pendingEnabled = null },
            onConfirm = {
                pendingEnabled = null
                if (switchEnabled) onControlRelay(target.deviceId, target.relayId, requestedEnabled)
            },
        )
    }
}

/** 快捷场景横向胶囊条 */
@Composable
private fun QuickScenesStrip(
    scenes: List<IotScene>,
    canOperate: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onRunScene: (IotScene) -> Unit,
    onOpenScenes: () -> Unit,
) {
    if (scenes.isEmpty()) {
        AppPanel {
            AppActionRow(
                title = "配置场景与自动化",
                subtitle = "暂无快捷场景，前往创建一键联动或定时规则",
                icon = Icons.Outlined.AutoMode,
                onClick = onOpenScenes,
            )
        }
        return
    }

    val accents = listOf(
        ColorTokens.Amber,
        ColorTokens.Blue,
        ColorTokens.Purple,
        ColorTokens.Teal,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        scenes.take(6).forEachIndexed { index, scene ->
            val accent = accents[index % accents.size]
            AppPanel(
                modifier = Modifier.widthIn(min = 152.dp, max = 216.dp),
                onClick = { onRunScene(scene) },
                enabled = canOperate && enabled && !busy,
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(accent.container, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) {
                            AppCircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = accent.foreground,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Bolt,
                                contentDescription = null,
                                tint = accent.foreground,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = scene.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${scene.actionCount} 个动作 · 点击触发",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 一体化环境感知 + 24 小时平滑趋势卡片 */
@Composable
private fun UnifiedEnvironmentCard(
    device: DeviceInfo?,
    insight: DeviceTelemetryInsight?,
    refreshing: Boolean,
    selectedMetric: EnvironmentMetricTab,
    onSelectMetric: (EnvironmentMetricTab) -> Unit,
) {
    val online = device?.online == true
    val temp = device?.temperature
    val hum = device?.humidity
    val tempStr = temp?.let { "%.1f".format(it) } ?: "--"
    val humStr = hum?.let { "%.0f".format(it) } ?: "--"

    val comfortLabel = when {
        temp == null -> "温湿度传感器"
        temp in 18.0..26.0 -> "环境宜人 · 舒适度极佳"
        temp < 18.0 -> "环境偏冷 · 注意保暖"
        else -> "环境偏热 · 注意降温"
    }

    val temperatureValues = remember(insight?.series) {
        insight?.series.orEmpty().mapNotNull(TelemetrySeriesPoint::temperature)
    }
    val humidityValues = remember(insight?.series) {
        insight?.series.orEmpty().mapNotNull(TelemetrySeriesPoint::humidity)
    }

    val badgeStatus = when (insight?.state) {
        "healthy" -> "healthy"
        "degraded" -> "warning"
        null -> if (online) "online" else "unknown"
        else -> "offline"
    }
    val badgeLabel = when (insight?.state) {
        "healthy" -> "运行健康"
        "degraded" -> "发现异常"
        null -> if (online) "实时连线" else "未同步"
        else -> "设备离线"
    }

    AppPanel {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIconTile(
                    icon = if (online) Icons.Outlined.Sensors else Icons.Outlined.WifiOff,
                    tint = if (online) ColorTokens.Green.foreground else ColorTokens.Amber.foreground,
                    background = if (online) ColorTokens.Green.container else ColorTokens.Amber.container,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device?.name?.takeIf { it.isNotBlank() } ?: "室内环境监测",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = comfortLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (online) ColorTokens.Green.foreground else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AppStatusBadge(status = badgeStatus, label = badgeLabel)
            }

            // 双列实色 AppInsetPanel 实时读数格（点击可直接联动下方曲线）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SensorMetricInsetCell(
                    label = "室内温度",
                    value = if (tempStr != "--") "$tempStr°C" else "--",
                    icon = Icons.Outlined.Thermostat,
                    accentColor = ColorTokens.Orange.foreground,
                    selected = selectedMetric == EnvironmentMetricTab.Temperature,
                    selectedContainer = ColorTokens.Orange.container,
                    onClick = { onSelectMetric(EnvironmentMetricTab.Temperature) },
                    modifier = Modifier.weight(1f),
                )
                SensorMetricInsetCell(
                    label = "相对湿度",
                    value = if (humStr != "--") "$humStr%" else "--",
                    icon = Icons.Outlined.WaterDrop,
                    accentColor = ColorTokens.Sky.foreground,
                    selected = selectedMetric == EnvironmentMetricTab.Humidity,
                    selectedContainer = ColorTokens.Sky.container,
                    onClick = { onSelectMetric(EnvironmentMetricTab.Humidity) },
                    modifier = Modifier.weight(1f),
                )
            }

            if (insight != null) {
                val isTemp = selectedMetric == EnvironmentMetricTab.Temperature
                val activeSummary: TelemetryMetricSummary = if (isTemp) insight.temperature else insight.humidity
                val activeValues = if (isTemp) temperatureValues else humidityValues
                val activeSuffix = if (isTemp) "°C" else "%"
                val activeColor = if (isTemp) ColorTokens.Orange.foreground else ColorTokens.Sky.foreground

                AppInsetPanel {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "24 小时${selectedMetric.label}趋势",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = activeSummary.average?.let { "均值 %.1f%s".format(it, activeSuffix) } ?: "暂无有效采样",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = activeColor,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Box(modifier = Modifier.widthIn(max = 148.dp)) {
                                AppSegmentedControl(
                                    options = EnvironmentMetricTab.entries,
                                    selected = selectedMetric,
                                    onSelect = onSelectMetric,
                                    label = EnvironmentMetricTab::label,
                                    singleLineLabels = true,
                                )
                            }
                        }

                        if (activeValues.size < 2) {
                            Text(
                                text = "当前时段数据不足，暂时无法生成曲线。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            TelemetrySmoothAreaChart(values = activeValues, color = activeColor)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "最低 %.1f%s · 最高 %.1f%s".format(
                                        activeSummary.minimum ?: activeValues.min(),
                                        activeSuffix,
                                        activeSummary.maximum ?: activeValues.max(),
                                        activeSuffix,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${insight.sampleCount} 次采样",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                )
                            }
                        }

                        if (insight.anomalyCount > 0) {
                            Text(
                                text = "检测到 ${insight.anomalyCount} 个异常采样，请结合设备状态检查。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ColorTokens.Amber.foreground,
                            )
                        }
                    }
                }
            } else if (device != null && !refreshing) {
                AppInsetPanel {
                    Text(
                        text = "24 小时历史趋势暂不可用；实时温湿度与设备控制不受影响。",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SensorMetricInsetCell(
    label: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    selected: Boolean,
    selectedContainer: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = if (selected) selectedContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = MotionTokens.standardTween(),
        label = "sensor-metric-bg",
    )
    AppInsetPanel(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Tab, onClick = onClick),
        containerColor = container,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 平滑贝塞尔曲线 + 渐变面积填充 + 参考虚线 + 极值与当前点标记 */
@Composable
internal fun TelemetrySmoothAreaChart(
    values: List<Double>,
    color: Color,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .drawWithCache {
                val padX = 6.dp.toPx()
                val padY = 10.dp.toPx()
                val usableWidth = (size.width - padX * 2).coerceAtLeast(1f)
                val usableHeight = (size.height - padY * 2).coerceAtLeast(1f)
                val minimum = values.minOrNull() ?: 0.0
                val maximum = values.maxOrNull() ?: minimum
                val span = (maximum - minimum).takeIf { it > 0.0001 } ?: 1.0
                val step = usableWidth / (values.size - 1).coerceAtLeast(1)

                val points = values.mapIndexed { index, sample ->
                    val x = padX + index * step
                    val y = size.height - padY - ((sample - minimum) / span * usableHeight).toFloat()
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 0 until points.lastIndex) {
                        val p0 = points[i]
                        val p1 = points[i + 1]
                        val midX = (p0.x + p1.x) / 2f
                        cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                    }
                }
                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(points.last().x, size.height - padY)
                    lineTo(points.first().x, size.height - padY)
                    close()
                }
                val areaBrush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0f)),
                    startY = padY,
                    endY = size.height - padY,
                )
                val strokeStyle = Stroke(
                    width = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                val gridStroke = 0.8.dp.toPx()
                val maxIndex = values.indexOfFirst { it == maximum }.coerceAtLeast(0)
                val minIndex = values.indexOfFirst { it == minimum }.coerceAtLeast(0)
                val lastPoint = points.last()
                val markerRadius = 3.dp.toPx()
                val markerStroke = 2.dp.toPx()
                val currentRadius = 4.dp.toPx()
                val haloRadius = 8.dp.toPx()

                onDrawBehind {
                    drawLine(
                        color = gridColor,
                        start = Offset(padX, padY),
                        end = Offset(size.width - padX, padY),
                        strokeWidth = gridStroke,
                        pathEffect = dashEffect,
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(padX, size.height / 2f),
                        end = Offset(size.width - padX, size.height / 2f),
                        strokeWidth = gridStroke,
                        pathEffect = dashEffect,
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(padX, size.height - padY),
                        end = Offset(size.width - padX, size.height - padY),
                        strokeWidth = gridStroke,
                    )
                    drawPath(path = areaPath, brush = areaBrush)
                    drawPath(path = linePath, color = color, style = strokeStyle)

                    // 最高 / 最低点空心标记
                    listOf(points[maxIndex], points[minIndex]).forEach { pt ->
                        drawCircle(color = surfaceColor, radius = markerRadius, center = pt)
                        drawCircle(
                            color = color,
                            radius = markerRadius,
                            center = pt,
                            style = Stroke(width = markerStroke),
                        )
                    }
                    // 最新采样点光晕与实心圆
                    drawCircle(color = color.copy(alpha = 0.22f), radius = haloRadius, center = lastPoint)
                    drawCircle(color = color, radius = currentRadius, center = lastPoint)
                }
            },
    )
}

private fun formatCompactCount(count: Long): String = when {
    count >= 10000L -> "%.1fw".format(count / 10000.0)
    count >= 1000L -> "%.1fk".format(count / 1000.0)
    else -> count.toString()
}

@Composable
private fun ToolConfirmDialog(
    title: String,
    detail: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppConfirmDialog(
        title = title,
        detail = detail,
        confirmLabel = confirmLabel,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
        icon = Icons.Outlined.AutoMode,
    )
}
