package cn.pxyb.mycontrol.ui.components.display

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled

@Composable
private fun Modifier.expandArrow(expanded: Boolean): Modifier {
    val target = if (expanded) 180f else 0f
    if (isReduceMotionEnabled()) return graphicsLayer { rotationZ = target }
    val angle by animateFloatAsState(target, MotionTokens.standardTween(), label = "expand-arrow")
    return graphicsLayer { rotationZ = angle }
}

@Composable
internal fun AppExpandArrow(expanded: Boolean, label: String, modifier: Modifier = Modifier) {
    Icon(
        Icons.Outlined.ExpandMore,
        contentDescription = if (expanded) "收起$label" else "展开$label",
        modifier = modifier.expandArrow(expanded),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun AppExpandButton(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    expandText: String = label,
) {
    AppSecondaryButton(
        text = if (expanded) "收起$label" else expandText,
        onClick = onToggle,
        modifier = modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" },
        icon = Icons.Outlined.ExpandMore,
        iconModifier = Modifier.expandArrow(expanded),
        height = 36.dp,
        compact = true,
    )
}

@Composable
internal fun AppExpandableSection(expanded: Boolean, content: @Composable () -> Unit) {
    if (isReduceMotionEnabled()) {
        if (expanded) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        return
    }
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(MotionTokens.standardTween()) + expandVertically(MotionTokens.standardTween()),
        exit = fadeOut(MotionTokens.exitTween()) + shrinkVertically(MotionTokens.exitTween()),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}
