package cn.pxyb.mycontrol.ui.feature.authenticator

import androidx.compose.ui.platform.LocalDensity
import cn.pxyb.mycontrol.ui.components.clipboard.copyEphemeralText
import cn.pxyb.mycontrol.ui.components.layout.AppPageHorizontalPadding
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount
import cn.pxyb.mycontrol.ui.components.layout.appContentWidth
import cn.pxyb.mycontrol.ui.components.layout.appGridItems

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.pxyb.mycontrol.data.Authenticator
import cn.pxyb.mycontrol.data.AuthenticatorEntry
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogForm
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.rememberFeedbackShownAt
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppScanIcon
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import kotlinx.coroutines.delay
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator

@Composable
fun AuthenticatorScreen(
    state: AuthenticatorUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    pendingQrUri: String?,
    onOpenScanner: () -> Unit,
    onAddFromUri: (String) -> Unit,
    onAddManual: (String, String, String) -> Unit,
    onDelete: (String) -> Unit,
    onUnlock: () -> Unit,
    onLock: () -> Unit,
    onLeave: () -> Unit,
    onPendingQrUriConsumed: () -> Unit,
    onRestoreCloud: () -> Unit,
    onDismissCloudRecovery: () -> Unit,
    onRestoreCloudWithKey: (String) -> Unit,
    onRestoreFile: (Uri, String) -> Unit,
    cloudPanel: @Composable () -> Unit,
) {
    val screenContext = LocalContext.current
    DisposableEffect(screenContext) {
        var context: Context = screenContext
        while (context is android.content.ContextWrapper && context !is cn.pxyb.mycontrol.MainActivity) context = context.baseContext
        val activity = context as? cn.pxyb.mycontrol.MainActivity
        activity?.protectAuthenticatorScreen(true)
        onDispose { activity?.protectAuthenticatorScreen(false) }
    }
    var manualOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AuthenticatorEntry?>(null) }
    var backupFile by remember { mutableStateOf<Uri?>(null) }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { backupFile = it }
    // 提示挂在列表项上，页面级记住出现时间，滚动回收重建后按同一时间点继续倒计时。
    val messageShownAt = rememberFeedbackShownAt(state.message)
    val columns = adaptiveGridColumnCount(
        appContentWidth() - AppPageHorizontalPadding * 2,
        LocalDensity.current.fontScale,
        minCellWidth = 320.dp,
        maxColumns = 3,
    )
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { onUnlock() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                onLock()
                manualOpen = false
                pendingDelete = null
                backupFile = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            onLeave()
        }
    }
    val currentMillis by produceState(initialValue = System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                value = now
                delay(1000L - now % 1000L)
            }
        }
    }

    LaunchedEffect(pendingQrUri, state.busy, state.locked) {
        if (pendingQrUri != null && !state.busy && !state.locked) {
            onAddFromUri(pendingQrUri)
            onPendingQrUriConsumed()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AppSubPage(
            title = "验证器",
            onBack = onBack,
            contentPadding = contentPadding,
            actions = {
                AppHeaderIconButton(
                    icon = AppScanIcon,
                    contentDescription = "扫码添加验证器",
                    onClick = { if (state.locked) onUnlock() else onOpenScanner() },
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.Key,
                    contentDescription = "手动添加验证器",
                    onClick = { if (state.locked) onUnlock() else manualOpen = true },
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.CloudDownload,
                    contentDescription = "从云端恢复",
                    enabled = !state.busy,
                    onClick = onRestoreCloud,
                )
                AppHeaderIconButton(
                    icon = Icons.Outlined.FolderOpen,
                    contentDescription = "文件恢复",
                    enabled = !state.locked && !state.busy,
                    onClick = {
                        backupPicker.launch(arrayOf("application/json", "application/octet-stream"))
                    },
                )
            },
        ) {
            item(key = "security-notice", contentType = "notice") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.loading || state.locked) "本地加密保护" else "${state.entries.size} 个账号 · 离线可用",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (state.locked) "等待身份验证" else if (state.loading) "正在读取" else "设备已验证",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (state.error != null) {
                item(key = "authenticator-error", contentType = "banner") {
                    AppFeedbackBanner(state.error, error = true)
                }
            }
            if (state.message != null) {
                item(key = "authenticator-message", contentType = "banner") {
                    AppFeedbackBanner(state.message, error = false, shownAtMillis = messageShownAt)
                }
            }

            if (state.loading) {
                item(key = "authenticator-loading", contentType = "loading") {
                    AppPanel {
                        Text(
                            text = "正在读取本地加密数据……",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else if (state.locked) {
                item(key = "authenticator-locked", contentType = "empty") {
                    AppEmptyState(title = "验证器已锁定", detail = "验证设备身份后查看或修改动态验证码。",
                        icon = Icons.Outlined.Security, actionText = "验证身份", onAction = onUnlock)
                }
            } else if (state.entries.isEmpty()) {
                item(key = "authenticator-empty", contentType = "empty") {
                    AppEmptyState(
                        title = "还没有验证器条目",
                        detail = "扫描第三方网站提供的 otpauth 二维码，或手动输入 Base32 密钥。",
                        icon = Icons.Outlined.LockClock,
                        actionText = "扫码添加",
                        onAction = onOpenScanner,
                        secondaryActionText = "手动添加",
                        onSecondaryAction = { manualOpen = true },
                    )
                }
            } else {
                appGridItems(state.entries, columns, { it.id }, contentType = "authenticator-entry") { entry ->
                    AuthenticatorEntryCard(
                        entry = entry,
                        currentMillis = currentMillis,
                        onDelete = { pendingDelete = entry },
                    )
                }
            }
            item(key = "cloud-backup", contentType = "cloud") { cloudPanel() }
        }

        val file = backupFile
        if (file != null) {
            AuthenticatorRecoveryDialog(
                title = "恢复加密文件",
                subtitle = "请输入该文件对应的恢复密钥。",
                busy = state.busy,
                onDismiss = { backupFile = null },
                onRestore = { code ->
                    backupFile = null
                    onRestoreFile(file, code)
                },
            )
        } else if (state.cloudRecoveryRequired && !state.locked) {
            AuthenticatorRecoveryDialog(
                title = "恢复加密云端备份",
                subtitle = "此设备缺少对应的解密密钥。请输入恢复密钥以授权本机。",
                busy = state.busy,
                onDismiss = onDismissCloudRecovery,
                onRestore = { code ->
                    onDismissCloudRecovery()
                    onRestoreCloudWithKey(code)
                },
            )
        }
    }

    if (manualOpen) {
        AuthenticatorManualDialog(
            busy = state.busy,
            onDismiss = { manualOpen = false },
            onAdd = { issuer, account, secret ->
                onAddManual(issuer, account, secret)
                manualOpen = false
            },
        )
    }

    pendingDelete?.let { entry ->
        AppConfirmDialog(
            title = "删除验证器",
            detail = "将删除 ${entry.issuer}（${entry.account}）的密钥。启用云端备份后，删除会同步到其他设备；可在保留期内从历史备份补回。",
            confirmLabel = "删除",
            dismissLabel = "取消",
            icon = Icons.Outlined.Delete,
            danger = true,
            busy = state.busy,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                onDelete(entry.id)
                pendingDelete = null
            },
        )
    }
}

@Composable
private fun AuthenticatorEntryCard(
    entry: AuthenticatorEntry,
    currentMillis: Long,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember(entry.id) { mutableStateOf(false) }
    val timeStep = currentMillis / (entry.periodSeconds * 1000L)
    val code = remember(entry, timeStep) { Authenticator.generate(entry, currentMillis) }
    val remainingSeconds = Authenticator.remainingSeconds(entry, currentMillis)
    val progress by animateFloatAsState(
        targetValue = remainingSeconds.toFloat() / entry.periodSeconds,
        animationSpec = tween(durationMillis = 1000, easing = LinearEasing),
        label = "totp-progress",
    )

    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }

    val copyCode = {
        val now = System.currentTimeMillis()
        copyEphemeralText(
            context,
            Authenticator.generate(entry, now),
            label = "动态验证码",
            clearAfterMillis = Authenticator.remainingSeconds(entry, now) * 1000L,
        )
        copied = true
    }
    val largeFont = LocalDensity.current.fontScale > 1.3f
    AppPanel(onClick = copyCode) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.issuer.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = entry.issuer,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = entry.account,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AppHeaderIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = "删除 ${entry.issuer} 验证器",
                    onClick = onDelete,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = formatTotpCode(code),
                    style = (if (code.length == 6 && !largeFont) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall).copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (!largeFont) AppHeaderIconButton(
                    icon = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (copied) "已复制验证码" else "复制 ${entry.issuer} 验证码",
                    onClick = copyCode,
                    iconTint = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (largeFont) AppHeaderIconButton(
                    icon = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = "复制 ${entry.issuer} 验证码",
                    onClick = copyCode,
                    iconTint = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                )
                Text(
                    text = if (copied) "已复制验证码" else "轻点复制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "$remainingSeconds 秒后刷新",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppLinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.width(72.dp),
                        height = 4.dp,
                        animateProgress = false,
                    )
                }
            }
        }
    }
}

private fun formatTotpCode(code: String): String = when (code.length) {
    6 -> code.chunked(3).joinToString(" ")
    7 -> "${code.take(3)} ${code.drop(3)}"
    8 -> code.chunked(4).joinToString(" ")
    else -> code
}


@Composable
private fun AuthenticatorManualDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onAdd: (String, String, String) -> Unit,
) {
    var issuer by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    fun submit() {
        localError = when {
            issuer.isBlank() -> "请输入服务名称。"
            account.isBlank() -> "请输入账号名称。"
            else -> runCatching { Authenticator.decodeBase32(secret) }
                .exceptionOrNull()?.message
        }
        if (localError == null) onAdd(issuer, account, secret)
    }

    AppDialogForm(
        onDismissRequest = onDismiss,
        icon = Icons.Outlined.Password,
        title = "手动添加验证器",
        subtitle = "请从服务提供商的二次验证页面复制 Base32 密钥",
        confirmText = "添加",
        onConfirm = ::submit,
        loading = busy,
        enabled = !busy,
        errorMessage = localError,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTextField(
                    value = issuer,
                    onValueChange = { issuer = it },
                    label = "服务名称",
                    placeholder = "例如 GitHub",
                    leadingIcon = Icons.Outlined.Security,
                )
                AppTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = "账号名称",
                    placeholder = "例如 user@example.com",
                    leadingIcon = Icons.Outlined.Person,
                )
                AppTextField(
                    value = secret,
                    onValueChange = {
                        secret = it
                        localError = null
                    },
                    label = "Base32 密钥",
                    placeholder = "粘贴网站提供的密钥",
                    leadingIcon = Icons.Outlined.Key,
                    isPassword = true,
                )

            }
        },
    )
}


@Composable
private fun AuthenticatorRecoveryDialog(
    title: String,
    subtitle: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRestore: (String) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    AppDialogForm(
        title = title,
        subtitle = subtitle,
        onDismissRequest = onDismiss,
        confirmText = "恢复",
        enabled = code.isNotBlank(),
        loading = busy,
        onConfirm = { onRestore(code) },
    ) {
        AppTextField(value = code, onValueChange = { code = it.take(100) }, label = "恢复密钥", isPassword = true)
    }
}
