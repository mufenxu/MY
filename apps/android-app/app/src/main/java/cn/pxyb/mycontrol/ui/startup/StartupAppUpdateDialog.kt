package cn.pxyb.mycontrol.ui.startup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.formatBytes
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.update.AppUpdatePhase
import cn.pxyb.mycontrol.update.AppUpdateUiState
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator

/**
 * 方案 A · 极简焦点：版本号放大成视觉主角，更新说明收进浅底卡片分条，
 * 主操作占满，次要动作弱化为文字按钮。底部抽屉形态，居中内容布局。
 */
@Composable
internal fun StartupAppUpdateDialog(
    state: AppUpdateUiState,
    onDownloadAndInstall: () -> Unit,
    onInstallDownloaded: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    required: Boolean = false,
) {
    val info = state.info
    val versionName = info?.versionName.orEmpty()
    val notes = info?.notes?.trim().orEmpty().ifBlank { "包含新的功能与稳定性改进。" }
    val noteLines = notes.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
    val metaParts = buildList {
        val size = info?.apkSize ?: 0L
        if (size > 0L) add(formatBytes(size))
        val date = info?.publishedAt?.take(10).orEmpty()
        if (date.isNotBlank()) add(date)
    }

    AppDialog(
        onDismissRequest = if (required) ({}) else onDismiss,
        dismissible = !required,
        footer = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppDialogPrimaryButton(
                    text = when (state.phase) {
                        AppUpdatePhase.Downloading -> "下载中 ${state.progress}%"
                        AppUpdatePhase.ReadyToInstall -> "打开安装器"
                        AppUpdatePhase.InstallPermissionRequired -> "继续安装"
                        AppUpdatePhase.Installing -> "等待安装"
                        AppUpdatePhase.Error -> "重新检查"
                        else -> "立即更新"
                    },
                    onClick = when (state.phase) {
                        AppUpdatePhase.Available -> onDownloadAndInstall
                        AppUpdatePhase.ReadyToInstall -> onInstallDownloaded
                        AppUpdatePhase.InstallPermissionRequired -> onInstallDownloaded
                        AppUpdatePhase.Error -> onRetry
                        else -> if (required) onDownloadAndInstall else onDismiss
                    },
                    modifier = Modifier.fillMaxWidth().testTag("update-primary"),
                    enabled = state.phase !in setOf(AppUpdatePhase.Downloading, AppUpdatePhase.Installing),
                    busy = state.phase == AppUpdatePhase.Downloading,
                )
                if (!required) {
                    AppTextAction(
                        text = if (state.phase in setOf(AppUpdatePhase.Downloading, AppUpdatePhase.Installing)) "后台继续" else "稍后再说",
                        onClick = onDismiss,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.height(16.dp))

            Text(
                text = if (required) "需要更新版本" else "发现新版本",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (versionName.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "v$versionName",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
            if (metaParts.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            if (required) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "当前版本已不再受支持，请更新至最新版本后继续使用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(16.dp))
            AppInsetPanel {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    noteLines.forEach { line ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = ColorTokens.Green.foreground,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            when (state.phase) {
                AppUpdatePhase.Downloading -> {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppCircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "正在下载 ${state.progress}%，完成后将打开系统安装器",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AppUpdatePhase.InstallPermissionRequired -> {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "需要允许此来源安装应用。请在系统设置中开启权限，返回后继续安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppUpdatePhase.Installing -> {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "系统安装器已打开，请按系统提示完成更新安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AppUpdatePhase.Error -> {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        state.error ?: "更新检查或安装未完成，请稍后重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                else -> Unit
            }
        }
    }
}
