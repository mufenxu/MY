package cn.pxyb.mycontrol.ui.feature.assistant

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.components.layout.NavigationGlass
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import com.kyant.backdrop.Backdrop

@Composable
internal fun AssistantDockButton(
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    backdrop: Backdrop? = null,
    onOpen: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val dark = isAppInDarkTheme()
    Surface(
        onClick = { AppHaptics.tick(haptics); onOpen() },
        // 与紧凑底栏同高（54dp），并排停靠时不比导航胶囊高一截。
        modifier = modifier.heightIn(min = 54.dp).widthIn(min = if (expanded) 96.dp else 54.dp).pressFeedback(interaction, pressedScale = 0.97f),
        interactionSource = interaction,
        shape = CircleShape,
        color = if (backdrop != null) Color.Transparent else colors.primary,
        contentColor = if (backdrop != null) colors.onSurface else colors.onPrimary,
        shadowElevation = if (backdrop != null && !dark) 6.dp else 1.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (backdrop != null) {
                NavigationGlass(backdrop, CircleShape, colors.surface, dark, Modifier.matchParentSize())
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = if (expanded) null else "打开 AI 助手",
                    modifier = Modifier.size(22.dp),
                    tint = if (backdrop != null) colors.primary else colors.onPrimary,
                )
                if (expanded) Text("助手", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
