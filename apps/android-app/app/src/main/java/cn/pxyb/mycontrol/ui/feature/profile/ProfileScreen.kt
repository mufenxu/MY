package cn.pxyb.mycontrol.ui.feature.profile

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import cn.pxyb.mycontrol.ui.components.layout.useTwoPaneLayout
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.BuildConfig
import cn.pxyb.mycontrol.data.AppThemePreference
import cn.pxyb.mycontrol.data.CrashReporter
import cn.pxyb.mycontrol.data.PersonalDataBackup
import cn.pxyb.mycontrol.data.TimetableIcs
import cn.pxyb.mycontrol.ui.DataSection
import cn.pxyb.mycontrol.ui.formatBytes
import cn.pxyb.mycontrol.ui.components.button.AppDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppNotificationButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppAvatar
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.display.AppExpandArrow
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.display.AppStatusSemantic
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppScanButton
import cn.pxyb.mycontrol.ui.components.layout.AppSecondaryHeader
import cn.pxyb.mycontrol.ui.components.layout.AppSectionColumns
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.legal.PrivacyPolicyDialog
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.update.AppUpdatePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalDate

@Composable
internal fun ProfileScreen(
    state: ProfileUiState,
    contentPadding: PaddingValues,
    onOpenQrLogin: () -> Unit,
    onLogout: () -> Unit,
    onRefresh: () -> Unit,
    onClearCache: () -> Unit,
    onOpenAccountManagement: () -> Unit,
    onOpenGoogleAccountDesk: () -> Unit,
    onOpenUnicom: () -> Unit,
    onOpenAuthenticator: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onCloseUpdateDialog: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadAndInstallUpdate: () -> Unit,
    onInstallDownloadedUpdate: () -> Unit,
    onOpenReleases: (String?) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenSettings: (SettingsSection) -> Unit,
    onImportPersonalData: (String, (String?) -> Unit) -> Unit,
    onExportTimetableIcs: () -> String?,
    onImportTimetableIcs: (String, (String) -> Unit) -> Unit,
    themePreference: AppThemePreference,
    onAssistantButtonVisibleChange: (Boolean) -> Unit,
) {
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }
    var personalBusy by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PersonalDataBackup.Document?>(null) }
    var pendingImportRaw by remember { mutableStateOf<String?>(null) }
    var pendingTimetableImport by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val feedback = LocalAppFeedback.current
    val user = state.user ?: return
    val listState = rememberLazyListState()
    val exportScope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val exportDataLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportScope.launch {
            personalBusy = true
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val text = PersonalDataBackup.export(context, user.username)
                    val stream = context.contentResolver.openOutputStream(uri) ?: error("无法写入所选文件")
                    stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
            }
            personalBusy = false
            if (result.isSuccess) {
                feedback.show("个人数据已导出", false)
            } else {
                feedback.show(result.exceptionOrNull()?.message ?: "导出失败，请重试", true)
            }
        }
    }
    val importDataLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportScope.launch {
            personalBusy = true
            val text = withContext(Dispatchers.IO) {
                runCatching { readLimitedText(context, uri, PersonalDataBackup.MAX_BYTES) }.getOrNull()
            }
            personalBusy = false
            if (text == null) {
                feedback.show("无法读取所选备份文件", true)
                return@launch
            }
            val document = runCatching { PersonalDataBackup.parse(text) }.getOrNull()
            if (document == null) {
                feedback.show("备份文件无法识别或已损坏", true)
                return@launch
            }
            pendingImport = document
            pendingImportRaw = text
        }
    }
    val exportTimetableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ics = onExportTimetableIcs()
        if (ics == null) {
            feedback.show("暂无可导出的课表，请先同步校园课表", true)
            return@rememberLauncherForActivityResult
        }
        exportScope.launch {
            personalBusy = true
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri) ?: error("无法写入所选文件")
                    stream.use { it.write(ics.toByteArray(Charsets.UTF_8)) }
                }
            }
            personalBusy = false
            if (result.isSuccess) {
                feedback.show("课表已导出", false)
            } else {
                feedback.show(result.exceptionOrNull()?.message ?: "导出失败，请重试", true)
            }
        }
    }
    val importTimetableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exportScope.launch {
            personalBusy = true
            val text = withContext(Dispatchers.IO) {
                runCatching { readLimitedText(context, uri, TimetableIcs.MAX_CHARS) }.getOrNull()
            }
            personalBusy = false
            if (text == null) {
                feedback.show("无法读取所选课表文件", true)
                return@launch
            }
            pendingTimetableImport = text
        }
    }
    var crashReportCount by remember { mutableStateOf<Int?>(null) }
    var crashReportTime by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val (count, time) = withContext(Dispatchers.IO) {
            CrashReporter.reportCount(context) to CrashReporter.latestReportTime(context)
        }
        crashReportCount = count
        crashReportTime = time
    }
    val accountSections: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileCard(user.username, user.role)
            ProfileSecurity(state, onOpenAccountManagement, onRefresh)
            AppSectionHeader("账号工具")
            AppGroupedCard {
                AppActionRow("Google 邮箱台账", icon = Icons.Outlined.Email, onClick = onOpenGoogleAccountDesk)
                AppDivider()
                AppActionRow("联通账户", icon = Icons.Outlined.Phone, onClick = onOpenUnicom)
                AppDivider()
                AppActionRow("本地验证器", icon = Icons.Outlined.LockClock, onClick = onOpenAuthenticator)
            }
        }
    }
    var showTransfer by rememberSaveable { mutableStateOf(false) }
    var showMaintenance by rememberSaveable { mutableStateOf(false) }
    val preferences: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSectionHeader("应用偏好")
            AppGroupedCard {
                AppActionRow(
                    title = "通知设置",
                    value = if (state.alertPreferences.quietHoursEnabled) "安静时段已开启" else "安静时段已关闭",
                    icon = Icons.Outlined.NotificationsActive,
                    onClick = onOpenNotificationSettings,
                )
                AppDivider()
                AppActionRow(
                    title = "外观与设置",
                    value = themePreference.displayName,
                    icon = Icons.Outlined.Settings,
                    onClick = { onOpenSettings(SettingsSection.Appearance) },
                )
                AppDivider()
                AppSwitchRow(
                    title = "显示 AI 小助手",
                    icon = Icons.Outlined.AutoAwesome,
                    checked = state.assistantButtonVisible,
                    onCheckedChange = onAssistantButtonVisibleChange,
                )
            }
        }
    }
    val maintenance: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSectionHeader("数据与维护")
            AppGroupedCard {
                AppActionRow(
                    title = "数据同步",
                    value = state.syncLabel,
                    icon = Icons.Outlined.CloudSync,
                    onClick = { onOpenSettings(SettingsSection.Sync) },
                )
                AppDivider()
                AppActionRow(
                    title = "导入与导出",
                    trailingContent = { AppExpandArrow(showTransfer, "导入与导出") },
                    icon = Icons.Outlined.FileDownload,
                    onClick = { showTransfer = !showTransfer },
                )
                if (showTransfer) {
                    AppDivider()
                    AppActionRow(
                        title = "导出个人数据",
                        value = if (personalBusy) "处理中" else "待办、提醒偏好与快捷场景",
                        icon = Icons.Outlined.FileDownload,
                        enabled = !personalBusy && state.busyAction != "logout",
                        onClick = { exportDataLauncher.launch("mycontrol-backup-${LocalDate.now()}.json") },
                    )
                    AppDivider()
                    AppActionRow(
                        title = "导入个人数据",
                        subtitle = "从备份文件恢复待办、提醒偏好与快捷场景",
                        icon = Icons.Outlined.FileUpload,
                        enabled = !personalBusy && state.busyAction != "logout",
                        onClick = { importDataLauncher.launch(arrayOf("application/json", "text/plain")) },
                    )
                    AppDivider()
                    AppActionRow(
                        title = "导出课表（ICS）",
                        value = if (personalBusy) "处理中" else "日历文件 · 可导入其他日历",
                        icon = Icons.Outlined.FileDownload,
                        enabled = !personalBusy && state.busyAction != "logout",
                        onClick = { exportTimetableLauncher.launch("mycontrol-timetable-${LocalDate.now()}.ics") },
                    )
                    AppDivider()
                    AppActionRow(
                        title = "导入课表到系统日历",
                        subtitle = "从 .ics 文件导入到系统日历的“课表导入”日历",
                        icon = Icons.Outlined.FileUpload,
                        enabled = !personalBusy && state.busyAction != "logout",
                        onClick = { importTimetableLauncher.launch(arrayOf("*/*")) },
                    )
                }
                AppDivider()
                AppActionRow(
                    title = "缓存与诊断",
                    trailingContent = { AppExpandArrow(showMaintenance, "缓存与诊断") },
                    icon = Icons.Outlined.CleaningServices,
                    onClick = { showMaintenance = !showMaintenance },
                )
                if (showMaintenance) {
                    AppDivider()
                    AppActionRow(
                        title = "清理缓存",
                        value = state.cacheLabel,
                        icon = Icons.Outlined.CleaningServices,
                        enabled = !state.clearingCache && state.busyAction != "logout",
                        onClick = { confirmClearCache = true },
                    )
                    AppDivider()
                    AppActionRow(
                        title = "导出诊断日志",
                        value = when {
                            exporting -> "正在导出"
                            crashReportCount == null -> "正在读取"
                            crashReportCount == 0 -> "暂无异常记录"
                            else -> "$crashReportCount 条记录"
                        },
                        subtitle = crashReportTime?.takeIf { (crashReportCount ?: 0) > 0 }?.let { "最近一次异常 $it" },
                        icon = Icons.Outlined.BugReport,
                        enabled = !exporting && (crashReportCount ?: 0) > 0,
                        onClick = {
                            exportScope.launch {
                                exporting = true
                                try {
                                    val text = withContext(Dispatchers.IO) { CrashReporter.exportText(context) }
                                    if (text.isNullOrBlank()) {
                                        feedback.show("暂无可导出的诊断日志", false)
                                    } else {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "MY Control 诊断日志")
                                            putExtra(Intent.EXTRA_TEXT, text)
                                        }
                                        context.startActivity(Intent.createChooser(share, "导出诊断日志"))
                                    }
                                } catch (_: ActivityNotFoundException) {
                                    feedback.show("没有可分享诊断日志的应用", false)
                                } finally {
                                    exporting = false
                                }
                            }
                        },
                    )
                }
            }
        }
    }
    val about: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSectionHeader("关于")
            AppGroupedCard {
                AppActionRow(
                    title = "关于与更新",
                    value = "v${BuildConfig.VERSION_NAME}",
                    icon = Icons.Outlined.Info,
                    onClick = {
                        onOpenUpdateDialog()
                        onCheckUpdates()
                    },
                )
                AppDivider()
                AppActionRow("隐私政策", icon = Icons.Outlined.PrivacyTip, onClick = { showPrivacyPolicy = true })
            }
        }
    }
    val twoPane = useTwoPaneLayout()
    AppSubPage(
        title = "我的", onBack = {}, showBack = false,
        contentPadding = contentPadding, listState = listState,
        refreshing = state.refreshing, onRefresh = onRefresh,
        header = {
            AppSecondaryHeader(
                title = "我的", subtitle = "账号、工具与个人偏好", showBack = false, onBack = {},
                actions = {
                    AppNotificationButton(unreadCount = state.unreadAlerts, onClick = onOpenNotifications, shape = CircleShape)
                    AppScanButton(contentDescription = "扫码登录", onClick = onOpenQrLogin)
                },
            )
        },
    ) {
        if (twoPane) {
            item(key = "profile-groups", contentType = "groups") {
                AppSectionColumns(leading = accountSections, trailing = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        preferences()
                        maintenance()
                        about()
                    }
                })
            }
        } else {
            item(key = "profile-account", contentType = "account") { accountSections() }
            item(key = "profile-preferences", contentType = "settings") { preferences() }
            item(key = "profile-maintenance", contentType = "settings") { maintenance() }
            item(key = "profile-about", contentType = "settings") { about() }
        }
        item(key = "profile-logout") {
            AppDangerButton(
                text = "退出当前账号",
                icon = Icons.AutoMirrored.Outlined.Logout,
                loading = state.busyAction == "logout",
                enabled = state.busyAction == null && !state.clearingCache,
                onClick = { confirmLogout = true },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
        }
    }

    if (state.appUpdate.aboutDialogVisible) {
        AppDialog(
            onDismissRequest = onCloseUpdateDialog,
            title = "关于 MY Control",
            subtitle = "当前本地版本：v${BuildConfig.VERSION_NAME}",
            icon = Icons.Outlined.SystemUpdate,
            footer = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (state.appUpdate.phase) {
                        AppUpdatePhase.Available -> AppDialogPrimaryButton(
                            text = "下载并安装",
                            onClick = onDownloadAndInstallUpdate,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        AppUpdatePhase.ReadyToInstall,
                        AppUpdatePhase.InstallPermissionRequired,
                        -> AppDialogPrimaryButton(
                            text = if (state.appUpdate.phase == AppUpdatePhase.InstallPermissionRequired) "继续安装" else "打开系统安装器",
                            onClick = onInstallDownloadedUpdate,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        AppUpdatePhase.Error -> {
                            AppDialogPrimaryButton(
                                text = "重新检查",
                                onClick = onCheckUpdates,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            AppTextAction(
                                text = "打开 GitHub Releases",
                                onClick = { onOpenReleases(state.appUpdate.info?.releaseUrl) },
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        else -> AppTextAction(
                            text = "关闭",
                            onClick = onCloseUpdateDialog,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
        ) {
            val availableInfo = state.appUpdate.info
            val availableMeta = buildString {
                val size = availableInfo?.apkSize ?: 0L
                if (size > 0L) append(formatBytes(size))
                val date = availableInfo?.publishedAt?.take(10).orEmpty()
                if (date.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(date)
                }
            }
            when (state.appUpdate.phase) {
                AppUpdatePhase.Idle,
                AppUpdatePhase.Checking,
                -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = ColorTokens.Blue.foreground,
                    background = ColorTokens.Blue.container,
                    title = "正在检查更新",
                    detail = "正在读取最新稳定版信息...",
                    loading = true,
                )

                AppUpdatePhase.Current -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.CheckCircle,
                    tint = ColorTokens.Green.foreground,
                    background = ColorTokens.Green.container,
                    title = "当前已是最新稳定版",
                    detail = "本机 v${BuildConfig.VERSION_NAME} · GitHub v${availableInfo?.versionName ?: BuildConfig.VERSION_NAME}",
                )

                AppUpdatePhase.Available -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = ColorTokens.Blue.foreground,
                    background = ColorTokens.Blue.container,
                    title = "发现新版本",
                    detail = availableMeta.ifBlank { "可下载安装" },
                    versionName = availableInfo?.versionName,
                    notes = availableInfo?.notes,
                )

                AppUpdatePhase.Downloading -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.FileDownload,
                    tint = ColorTokens.Blue.foreground,
                    background = ColorTokens.Blue.container,
                    title = "正在下载并校验安装包",
                    detail = "${state.appUpdate.progress}% · 完成后将打开系统安装器",
                    progress = state.appUpdate.progress,
                )

                AppUpdatePhase.ReadyToInstall -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.CheckCircle,
                    tint = ColorTokens.Green.foreground,
                    background = ColorTokens.Green.container,
                    title = "安装包校验通过",
                    detail = "可以继续交给 Android 系统安装器安装。",
                )

                AppUpdatePhase.InstallPermissionRequired -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = ColorTokens.Amber.foreground,
                    background = ColorTokens.Amber.container,
                    title = "需要允许此来源安装应用",
                    detail = "在系统设置中开启权限，返回后点击继续安装。",
                )

                AppUpdatePhase.Installing -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = ColorTokens.Green.foreground,
                    background = ColorTokens.Green.container,
                    title = "系统安装器已打开",
                    detail = "请按系统提示完成更新安装。",
                )

                AppUpdatePhase.Error -> AppUpdateStatusPanel(
                    icon = Icons.Outlined.SystemUpdate,
                    tint = ColorTokens.Red.foreground,
                    background = ColorTokens.Red.container,
                    title = "更新检查或安装未完成",
                    detail = state.appUpdate.error ?: "请稍后重试，或前往 GitHub Releases 手动下载。",
                )
            }
        }
    }

    if (confirmLogout) {
        AppConfirmDialog(
            title = "退出当前账号？",
            detail = "当前设备的中央控制会话将立即撤销，下一次使用需要重新登录认证。",
            confirmLabel = "退出登录",
            onDismiss = { confirmLogout = false },
            onConfirm = { confirmLogout = false; onLogout() },
            icon = Icons.AutoMirrored.Outlined.Logout,
            danger = true,
        )
    }

    if (confirmClearCache) {
        AppConfirmDialog(
            title = "清理本地缓存？",
            detail = "将清理当前账号的离线快照和应用缓存目录。个人工作区、登录凭据和设置会保留。",
            confirmLabel = "确认清理",
            onDismiss = { confirmClearCache = false },
            onConfirm = {
                confirmClearCache = false
                onClearCache()
            },
            icon = Icons.Outlined.CleaningServices,
        )
    }

    if (showPrivacyPolicy) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicy = false })
    }

    pendingTimetableImport?.let { raw ->
        AppConfirmDialog(
            title = "导入课表到系统日历？",
            detail = "将把 .ics 文件中的日程写入系统日历的“课表导入”日历，不会修改教务课表或智控中心自动同步的日历。",
            confirmLabel = "确认导入",
            onDismiss = { pendingTimetableImport = null },
            onConfirm = {
                pendingTimetableImport = null
                personalBusy = true
                onImportTimetableIcs(raw) { message ->
                    personalBusy = false
                    feedback.show(message, false)
                }
            },
            icon = Icons.Outlined.FileUpload,
        )
    }

    pendingImport?.let { document ->
        AppConfirmDialog(
            title = "导入个人数据？",
            detail = "将导入 ${document.todoTasks.size} 条待办、提醒偏好与快捷场景，并覆盖当前设备上的同账号数据。备份中的待办会在联网后同步到云端。",
            confirmLabel = "确认导入",
            onDismiss = {
                pendingImport = null
                pendingImportRaw = null
            },
            onConfirm = {
                val raw = pendingImportRaw
                pendingImport = null
                pendingImportRaw = null
                if (raw != null) {
                    personalBusy = true
                    onImportPersonalData(raw) { error ->
                        personalBusy = false
                        feedback.show(error ?: "个人数据已导入", error != null)
                    }
                }
            },
            icon = Icons.Outlined.FileUpload,
        )
    }
}

private fun readLimitedText(context: android.content.Context, uri: Uri, limit: Int): String {
    val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
    input.use { stream ->
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = stream.read(buffer)
            if (count == -1) break
            if (output.size() + count > limit) error("备份文件过大，无法导入")
            output.write(buffer, 0, count)
        }
        return output.toByteArray().toString(Charsets.UTF_8)
    }
}

@Composable
private fun AppUpdateStatusPanel(
    icon: ImageVector,
    tint: Color,
    background: Color,
    title: String,
    detail: String,
    loading: Boolean = false,
    progress: Int? = null,
    versionName: String? = null,
    notes: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(background),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                AppCircularProgressIndicator(modifier = Modifier.size(26.dp), color = tint)
            } else {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        versionName?.takeIf { it.isNotBlank() }?.let { version ->
            Spacer(Modifier.height(2.dp))
            Text(
                "v$version",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = tint,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        notes?.trim()?.takeIf { it.isNotEmpty() }?.let { rawNotes ->
            Spacer(Modifier.height(16.dp))
            AppInsetPanel {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    rawNotes.lineSequence().map(String::trim).filter(String::isNotEmpty).forEach { line ->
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
        }
        progress?.let {
            Spacer(Modifier.height(14.dp))
            AppLinearProgressIndicator(
                progress = { it.coerceIn(0, 100) / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = tint,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(username: String, role: String) {
    AppPanel {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppAvatar(name = username, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = username,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = roleLabel(role),
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppStatusBadge("已登录", AppStatusSemantic.Success, Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }
}

@Composable
private fun ProfileSecurity(state: ProfileUiState, onOpen: () -> Unit, onRetry: () -> Unit) {
    val security = state.security
    val cached = state.sectionLoadStates[DataSection.Security]?.fromCache == true
    val missing = buildList {
        if (security != null) {
            if (!security.totpEnabled) add("二次验证")
            if (security.passkeyCount <= 0) add("通行密钥")
            if (security.recoveryCodesRemaining <= 0) add("恢复码")
        }
    }
    AppSectionHeader(
        title = "账号与安全",
        trailing = {
            when {
                state.refreshing -> AppStatusBadge("同步中", AppStatusSemantic.Info)
                state.sectionError != null -> AppStatusBadge("同步失败", AppStatusSemantic.Error)
                security == null -> AppStatusBadge("待同步", AppStatusSemantic.Neutral)
                cached -> AppStatusBadge("离线数据", AppStatusSemantic.Neutral)
                missing.isNotEmpty() -> AppStatusBadge("待完善", AppStatusSemantic.Warning)
                else -> AppStatusBadge("已保护", AppStatusSemantic.Success)
            }
        },
    )
    state.sectionError?.let { message ->
        AppFeedbackBanner(message, error = true, onRetry = onRetry)
    }
    AppGroupedCard {
        AppActionRow(
            title = "登录与设备",
            subtitle = when {
                security == null -> "管理密码、验证方式和登录设备"
                state.sectionError != null || cached -> "上次记录 · ${security.sessions.size} 个登录会话"
                missing.isNotEmpty() -> "待设置 ${missing.joinToString("、")}"
                else -> "二次验证、通行密钥和恢复码均已配置"
            },
            icon = Icons.Outlined.Security,
            onClick = onOpen,
        )
    }
}

private fun roleLabel(role: String): String = when (role) {
    "super_admin" -> "超级管理员"
    "operator" -> "运维人员"
    "viewer" -> "只读账号"
    else -> role
}
