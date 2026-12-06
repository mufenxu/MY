package cn.pxyb.mycontrol.ui.feature.scenes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.DeviceInfo
import cn.pxyb.mycontrol.data.IotScene
import cn.pxyb.mycontrol.data.IotSceneAction
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogForm
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.DialogInfoText
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.filter.AppFilterChip
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens

@Composable
internal fun SceneCard(
    scene: IotScene,
    busy: Boolean,
    enabled: Boolean,
    onRun: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: (String) -> Unit,
    onWriteNfc: () -> Unit,
    onSetQuickScene: () -> Unit,
    quickScene: Boolean,
) {
    var pendingAction by remember(scene.id) { mutableStateOf<String?>(null) }
    AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIconTile(Icons.Outlined.Tune, ColorTokens.Green.foreground, ColorTokens.Green.container)
                Column(Modifier.weight(1f)) {
                    Text(scene.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${scene.actionCount} 个设备动作", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppHeaderIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = "编辑",
                    onClick = onEdit,
                    enabled = enabled && !busy,
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除",
                    onClick = { pendingAction = "delete" },
                    enabled = enabled && !busy,
                    iconTint = MaterialTheme.colorScheme.error,
                )
            }
            AppButton(
                text = "执行场景",
                icon = Icons.Outlined.PlayArrow,
                onClick = { pendingAction = "run" },
                enabled = enabled && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSecondaryButton(
                    text = "写入 NFC",
                    icon = Icons.Outlined.Nfc,
                    onClick = { pendingAction = "nfc" },
                    enabled = enabled && !busy,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
                AppSecondaryButton(
                    text = if (quickScene) "当前磁贴" else "设为磁贴",
                    icon = Icons.Outlined.DashboardCustomize,
                    onClick = onSetQuickScene,
                    enabled = enabled && !busy,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
            }
        }
    }
    pendingAction?.let { action ->
        AppConfirmDialog(
            title = when (action) {
                "delete" -> "删除智能场景？"
                "nfc" -> "将场景写入 NFC？"
                else -> "执行智能场景？"
            },
            detail = when (action) {
                "delete" -> "将删除“${scene.name}”的场景配置，删除后需要重新创建。已经执行的设备动作不会撤销。"
                "nfc" -> "将“${scene.name}”写入接下来贴近的 NFC 标签，标签上的原有内容会被覆盖。请确认该标签可以改写。"
                else -> "将执行“${scene.name}”中的 ${scene.actionCount} 个设备动作，实际设备状态会改变。请确认现场可以安全执行。"
            },
            confirmLabel = when (action) {
                "delete" -> "确认删除"
                "nfc" -> "确认写入"
                else -> "确认执行"
            },
            icon = when (action) {
                "delete" -> Icons.Outlined.DeleteOutline
                "nfc" -> Icons.Outlined.Nfc
                else -> Icons.Outlined.PlayArrow
            },
            danger = true,
            busy = busy,
            onDismiss = { pendingAction = null },
            onConfirm = {
                pendingAction = null
                when (action) {
                    "delete" -> onDelete(scene.id)
                    "nfc" -> onWriteNfc()
                    else -> onRun(scene.id)
                }
            },
        )
    }
}

@Composable
internal fun SceneEditorDialog(
    scene: IotScene?,
    devices: List<cn.pxyb.mycontrol.data.DeviceInfo>,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String?, String, List<IotSceneAction>) -> Unit,
) {
    var name by rememberSaveable(scene?.id) { mutableStateOf(scene?.name.orEmpty()) }
    var confirmSave by remember(scene?.id) { mutableStateOf(false) }
    val actionsSaver = remember {
        listSaver<List<IotSceneAction>, String>(
            save = { actions -> actions.flatMap { listOf(it.deviceId, it.relayId, it.status) } },
            restore = { values -> values.chunked(3).map { IotSceneAction(it[0], it[1], it[2]) } },
        )
    }
    var actions by rememberSaveable(scene?.id, stateSaver = actionsSaver) { mutableStateOf(scene?.actions.orEmpty()) }
    val endpoints = devices.flatMap { device -> device.relays.keys.sorted().map { relay -> Triple(device.id, device.name, relay) } }
    AppDialogForm(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = Icons.Outlined.Tune,
        title = if (scene == null) "新建智能场景" else "编辑智能场景",
        subtitle = "只显示后端已确认的真实设备与继电器",
        modifier = Modifier.heightIn(max = 760.dp),
        onConfirm = {
            if (scene == null) onSave(null, name.trim(), actions) else confirmSave = true
        },
        enabled = name.isNotBlank() && actions.isNotEmpty(),
        loading = busy,
        errorMessage = error,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppTextField(value = name, onValueChange = { name = it }, label = "场景名称", enabled = !busy)
            if (endpoints.isEmpty()) {
                DialogInfoText("当前没有可配置的继电器设备。")
            } else {
                endpoints.forEach { (deviceId, deviceName, relayId) ->
                    val current = actions.firstOrNull { it.deviceId == deviceId && it.relayId == relayId }
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(deviceName, style = MaterialTheme.typography.titleSmall)
                                    Text(relayId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                AppSwitch(
                                    checked = current != null,
                                    enabled = !busy,
                                    onCheckedChange = { checked ->
                                        actions = if (checked) actions + IotSceneAction(deviceId, relayId, "ON")
                                        else actions.filterNot { it.deviceId == deviceId && it.relayId == relayId }
                                    },
                                )
                            }
                            if (current != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppFilterChip(label = "打开", selected = current.status == "ON", enabled = !busy, onClick = { actions = actions.map { if (it.deviceId == deviceId && it.relayId == relayId) it.copy(status = "ON") else it } })
                                    AppFilterChip(label = "关闭", selected = current.status == "OFF", enabled = !busy, onClick = { actions = actions.map { if (it.deviceId == deviceId && it.relayId == relayId) it.copy(status = "OFF") else it } })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmSave) {
        AppConfirmDialog(
            title = "保存场景修改？",
            detail = "将覆盖“${scene?.name}”的配置，下次执行时会使用修改后的 ${actions.size} 个设备动作。",
            confirmLabel = "确认保存",
            icon = Icons.Outlined.Tune,
            danger = true,
            busy = busy,
            onDismiss = { confirmSave = false },
            onConfirm = { confirmSave = false; onSave(scene?.id, name.trim(), actions) },
        )
    }
}
