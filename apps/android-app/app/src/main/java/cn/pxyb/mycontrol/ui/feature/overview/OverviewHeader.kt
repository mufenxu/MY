package cn.pxyb.mycontrol.ui.feature.overview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.pxyb.mycontrol.ui.components.button.AppNotificationButton
import cn.pxyb.mycontrol.ui.components.button.AppTextAction
import cn.pxyb.mycontrol.ui.components.display.AppSectionHeader
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.components.layout.AppScanButton
import cn.pxyb.mycontrol.ui.components.layout.ModernHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.glassPanel
import cn.pxyb.mycontrol.ui.components.layout.rememberGlassPalette
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme

@Composable
internal fun ModernOverviewHeader(
    onOpenQrLogin: () -> Unit,
    onOpenSearch: () -> Unit,
    unreadCount: Int,
    onOpenNotifications: () -> Unit,
    calendarText: String? = null,
) {
    cn.pxyb.mycontrol.ui.components.layout.AppSecondaryHeader(
        title = "今日", subtitle = "", showBack = false, onBack = {},
        actions = {
            cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton(
                icon = Icons.Outlined.Search, contentDescription = "全局搜索", onClick = onOpenSearch)
            AppNotificationButton(unreadCount = unreadCount, onClick = onOpenNotifications, shape = CircleShape)
            AppScanButton(contentDescription = "扫码登录", onClick = onOpenQrLogin)
        },
    )
}

@Composable
internal fun OverviewSectionTitle(
    title: String,
    subtitle: String = "",
    dotColor: Color = MaterialTheme.colorScheme.primary,
    tag: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    AppSectionHeader(
        title = title,
        subtitle = subtitle,
        accent = dotColor,
        tag = tag,
        icon = icon,
        trailing = trailing,
    )
}

/** 「展开 / 编辑 / 查看全部」这类标题栏文字操作，统一走 `AppTextAction`（2026-12-12 起不再本地实现）。 */
@Composable
internal fun HomeTextAction(text: String, onClick: () -> Unit) {
    AppTextAction(text = text, onClick = onClick)
}
