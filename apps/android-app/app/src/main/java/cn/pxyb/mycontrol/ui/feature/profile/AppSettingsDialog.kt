package cn.pxyb.mycontrol.ui.feature.profile

import android.os.Build
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDetailRow
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.layout.AppAdaptivePanes
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppListDetailMinWidth
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.util.DateTimeUtils.formatRelativeSyncTime

internal enum class SettingsSection(val title: String, val icon: ImageVector) {
    Appearance("外观", Icons.Outlined.DarkMode),
    Notifications("通知", Icons.Outlined.NotificationsActive),
    Sync("数据同步", Icons.Outlined.CloudSync),
    Keyboard("键盘操作", Icons.Outlined.Keyboard),
}

@Composable
internal fun AppSettingsDialog(
    profile: ProfileUiState,
    notificationsEnabled: Boolean,
    themePreference: AppThemePreference,
    initialSetup: Boolean,
    initialSection: SettingsSection,
    onRequestNotifications: () -> Unit,
    onForceFullSync: () -> Unit,
    onThemePreferenceChange: (AppThemePreference) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedSection by rememberSaveable(initialSection) { mutableStateOf(initialSection) }
    val themeOptions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AppThemePreference.entries
        } else {
            AppThemePreference.entries.filter { it != AppThemePreference.Dynamic }
        }
    }
    val sections = if (initialSetup) {
        listOf(SettingsSection.Appearance, SettingsSection.Notifications, SettingsSection.Sync)
    } else {
        listOf(SettingsSection.Appearance, SettingsSection.Sync, SettingsSection.Keyboard)
    }
    val sectionContent: @Composable (SettingsSection) -> Unit = { section ->
        AppSectionHeader(title = section.title, icon = section.icon)
        when (section) {
            SettingsSection.Appearance -> AppSegmentedControl(
                options = themeOptions,
                selected = themePreference,
                onSelect = onThemePreferenceChange,
                label = { it.displayName },
                singleLineLabels = true,
            )
            SettingsSection.Notifications -> SettingsStatusRow(
                title = "系统通知权限",
                detail = if (notificationsEnabled) "已开启" else "未开启",
                healthy = notificationsEnabled,
                actionLabel = if (notificationsEnabled) null else "去开启",
                onAction = onRequestNotifications,
            )
            SettingsSection.Sync -> SettingsStatusRow(
                title = profile.syncLabel,
                detail = listOfNotNull(
                    profile.latestSync?.let(::formatRelativeSyncTime),
                    if (profile.offlineMode) "部分数据来自本地缓存" else null,
                    profile.pendingTodoMutations.takeIf { it > 0 && (profile.offlineMode || profile.failedCount > 0 || profile.syncingCount > 0) }
                        ?.let { "$it 项待办尚未上传" },
                ).joinToString(" · "),
                healthy = when {
                    profile.syncingCount > 0 -> null
                    profile.failedCount > 0 || profile.offlineMode -> false
                    profile.latestSync == null || profile.pendingTodoMutations > 0 -> null
                    else -> true
                },
                actionLabel = if (profile.syncingCount == 0) "立即同步" else null,
                onAction = onForceFullSync,
            )
            SettingsSection.Keyboard -> {
                AppDetailRow(label = "全局搜索", value = "Ctrl + K")
                AppDetailRow(label = "切换主页面", value = "Ctrl + 1 / 2 / 3 / 4")
                AppDetailRow(label = "应用设置", value = "Ctrl + ,")
                AppDetailRow(label = "助手发送消息", value = "Ctrl + Enter")
                AppDetailRow(label = "切换操作焦点", value = "Tab / Shift + Tab")
                AppDetailRow(label = "返回或收起键盘", value = "Esc")
                Text(
                    "使用带 ⌘ 键的键盘时，也可以用 ⌘ 代替 Ctrl。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    AppDialog(
        onDismissRequest = onDismiss,
        icon = if (initialSetup) Icons.Outlined.CheckCircle else Icons.Outlined.Settings,
        title = if (initialSetup) "完成初始配置" else "应用设置",
        subtitle = if (initialSetup) "确认外观、通知与数据同步状态" else "外观、数据同步与键盘操作",
        size = if (initialSetup) AppDialogSize.Form else AppDialogSize.Workspace,
        footer = {
            AppDialogPrimaryButton(
                text = if (initialSetup) "完成配置" else "完成",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        if (!initialSetup && useTwoPaneLayout(AppListDetailMinWidth)) {
            AppAdaptivePanes(
                showDetail = true,
                twoPane = true,
                modifier = Modifier.heightIn(max = 560.dp),
                listPane = {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        sections.forEach { section ->
                            AppPanel(selected = selectedSection == section) {
                                AppActionRow(
                                    title = section.title,
                                    icon = section.icon,
                                    modifier = Modifier.semantics { role = Role.Tab },
                                    onClick = { selectedSection = section },
                                    trailingContent = {
                                        if (selectedSection == section) Icon(Icons.Outlined.CheckCircle, contentDescription = "已选中")
                                    },
                                )
                            }
                        }
                    }
                },
                detailPane = {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { sectionContent(selectedSection) }
                },
            )
        } else {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val ordered = if (initialSetup) sections else listOf(initialSection) + (sections - initialSection)
                ordered.forEach { sectionContent(it) }
            }
        }
    }
}

@Composable
private fun SettingsStatusRow(
    title: String,
    detail: String,
    healthy: Boolean?,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    AppInsetPanel(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                when (healthy) {
                    true -> Icons.Outlined.CheckCircle
                    false -> Icons.Outlined.Cancel
                    null -> Icons.Outlined.CloudSync
                },
                contentDescription = null,
                tint = when (healthy) {
                    true -> MaterialTheme.colorScheme.secondary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            actionLabel?.let { label ->
                AppSecondaryButton(text = label, onClick = onAction, compact = true, height = 36.dp)
            }
        }
    }
}
