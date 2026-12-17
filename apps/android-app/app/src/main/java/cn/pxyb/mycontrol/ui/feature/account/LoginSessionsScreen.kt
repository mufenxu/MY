package cn.pxyb.mycontrol.ui.feature.account

import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.SecuritySession
import cn.pxyb.mycontrol.ui.components.button.AppDialogPrimaryButton
import cn.pxyb.mycontrol.ui.components.button.AppDialogSecondaryButton
import cn.pxyb.mycontrol.ui.components.button.AppInlineDangerButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.clipboard.rememberAppClipboard
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.display.AppStatusBadge
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.GlassShimmerList
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.feature.profile.ProfileUiState
import cn.pxyb.mycontrol.ui.sectionError
import cn.pxyb.mycontrol.util.DateTimeUtils.formatPlatformTime
import cn.pxyb.mycontrol.ui.components.feedback.appListState

@Composable
fun LoginSessionsScreen(
    state: ProfileUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRevokeSession: (String) -> Unit,
    onRevokeOtherSessions: () -> Unit,
    onCreateDesktopMagicLink: ((String?, String?) -> Unit) -> Unit,
) {
    val feedback = LocalAppFeedback.current
    val clipboard = rememberAppClipboard()
    val security = state.security
    var revokeTarget by remember { mutableStateOf<SecuritySession?>(null) }
    var loginUrl by remember { mutableStateOf<String?>(null) }
    var confirmRevokeOthers by remember { mutableStateOf(false) }
    var confirmMagicLink by remember { mutableStateOf(false) }
    val rawVisibleSessions = security?.sessions?.filterNot { it.sessionKind == "embedded_web" }
    val identifiedNativeFallbackKeys = rawVisibleSessions
        ?.filter { it.sessionKind == "native_app" && !it.deviceId.isNullOrBlank() }
        ?.mapTo(mutableSetOf()) { "${it.subject}|${it.userAgent}|${it.ip}" }
        .orEmpty()
    val visibleSessions = rawVisibleSessions
        ?.filterNot {
            it.sessionKind == "native_app"
                && it.deviceId.isNullOrBlank()
                && "${it.subject}|${it.userAgent}|${it.ip}" in identifiedNativeFallbackKeys
        }
        ?.groupBy { session ->
            when {
                session.sessionKind != "native_app" -> session.nonce
                !session.deviceId.isNullOrBlank() -> "${session.subject}|${session.deviceId}"
                else -> "${session.subject}|${session.userAgent}|${session.ip}"
            }
        }
        ?.values
        ?.map { group -> group.firstOrNull { it.current } ?: group.first() }
    val otherSessions = visibleSessions.orEmpty().count { !it.current }
    AppSubPage(
        title = "登录设备与会话",
        subtitle = "管理已登录的设备和浏览器",
        contentPadding = contentPadding,
        onBack = onBack,
        refreshing = state.refreshing,
        onRefresh = onRefresh,
    ) {
        item(key = "desktop-login") {
            AppPanel {
                AppActionRow(
                    title = "电脑端快捷免密登录",
                    icon = Icons.Outlined.Laptop,
                    enabled = state.busyAction != "desktop-magic-link",
                    onClick = { confirmMagicLink = true },
                )
            }
        }
        item(key = "sessions-title") { AppSectionHeader(title = "已登录设备", subtitle = "${visibleSessions.orEmpty().size} 个登录会话") }
        appListState(
            key = "sessions",
            error = state.sectionError,
            onRetry = onRefresh,
            initialLoading = security == null && state.refreshing,
            empty = visibleSessions.isNullOrEmpty(),
            loadingContent = { GlassShimmerList(itemCount = 2, itemHeight = 76.dp) },
            emptyContent = { AppEmptyState("暂无活动会话", detail = "下拉刷新可重新获取登录设备。") },
        ) {
            val sessions = visibleSessions.orEmpty()
            items(sessions, key = SecuritySession::nonce) { session ->
                AppPanel {
                    SessionRow(session, state.busyAction == "session") { revokeTarget = session }
                    val linked = security?.sessions.orEmpty().count { it.parentSessionNonce == session.nonce }
                    val details = listOfNotNull(
                        session.loginMethod.takeIf { it.isNotBlank() },
                        session.expiresAt?.let { "预计到期 " + formatPlatformTime(it) },
                        if (linked > 0) "关联 $linked 个网页会话" else null,
                    )
                    if (details.isNotEmpty()) Text(
                        details.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (otherSessions > 0) {
            item(key = "revoke-other-sessions") {
                AppSecondaryButton("退出我的其他设备", { confirmRevokeOthers = true }, enabled = state.busyAction != "session", modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (confirmRevokeOthers) {
        AppConfirmDialog(
            title = "退出所有其他设备？",
            detail = "其他设备和浏览器的登录会话将被撤销，它们需要重新登录后才能继续访问账号。",
            confirmLabel = "确认退出",
            icon = Icons.Outlined.Devices,
            danger = true,
            busy = state.busyAction == "session",
            onDismiss = { confirmRevokeOthers = false },
            onConfirm = { confirmRevokeOthers = false; onRevokeOtherSessions() },
        )
    }
    if (confirmMagicLink) {
        AppConfirmDialog(
            title = "生成免密登录链接？",
            detail = "持有此链接的人可在 5 分钟内免密登录你的账号。链接仅能使用一次，请只在自己的设备上使用。",
            confirmLabel = "确认生成",
            icon = Icons.Outlined.Laptop,
            danger = true,
            busy = state.busyAction == "desktop-magic-link",
            onDismiss = { confirmMagicLink = false },
            onConfirm = {
                confirmMagicLink = false
                onCreateDesktopMagicLink { url, error ->
                    if (url != null) loginUrl = url
                    else if (error != null) feedback.show(error, true)
                }
            },
        )
    }
    revokeTarget?.let { session ->
        AppConfirmDialog(
            title = if (session.current) "退出当前设备？" else "撤销登录会话？",
            detail = "${sessionTitle(session)} · ${session.ip}\n该设备将需要重新登录。",
            confirmLabel = if (session.current) "退出登录" else "确认撤销",
            onDismiss = { revokeTarget = null },
            onConfirm = { revokeTarget = null; onRevokeSession(session.nonce) },
            icon = Icons.Outlined.Devices,
            danger = true,
        )
    }
    loginUrl?.let { url ->
        AppDialog(
            title = "电脑端快捷免密登录",
            subtitle = "单次使用 · 5 分钟内有效",
            icon = Icons.Outlined.Laptop,
            onDismissRequest = { loginUrl = null },
            footer = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppDialogSecondaryButton("关闭", { loginUrl = null }, Modifier.weight(1f))
                    AppDialogPrimaryButton("复制链接", {
                        // 免密登录链接等同于一次性凭据，标记为敏感，避免进入剪贴板历史预览。
                        clipboard.copy(url, label = "登录链接", sensitive = true)
                        feedback.show("已复制登录链接", false)
                        loginUrl = null
                    }, Modifier.weight(1f))
                }
            },
        ) {
            Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SessionRow(session: SecuritySession, busy: Boolean, onRevoke: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = if (session.current) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Icon(
                Icons.Outlined.Devices,
                contentDescription = null,
                tint = if (session.current) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(9.dp).size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    sessionTitle(session),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (session.current) AppStatusBadge("healthy", "当前设备")
            }
            Text(
                "${session.ip} · ${formatPlatformTime(session.lastSeenAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AppInlineDangerButton(
            text = if (session.current) "退出" else "撤销",
            onClick = onRevoke,
            enabled = !busy,
        )
    }
}

private fun deviceLabel(userAgent: String): String = when {
    userAgent.contains("MY-Control-Android", ignoreCase = true) -> "MY Control Android"
    userAgent.contains("Android", ignoreCase = true) -> "Android 设备"
    userAgent.contains("iPhone", ignoreCase = true) -> "iPhone"
    userAgent.contains("Chrome", ignoreCase = true) -> "Chrome 浏览器"
    userAgent.contains("Edge", ignoreCase = true) -> "Edge 浏览器"
    else -> userAgent.take(32).ifBlank { "未知设备" }
}

private fun sessionTitle(session: SecuritySession): String =
    session.deviceName.trim().ifBlank { deviceLabel(session.userAgent) }
