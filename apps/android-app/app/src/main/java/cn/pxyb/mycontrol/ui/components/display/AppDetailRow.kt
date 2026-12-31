package cn.pxyb.mycontrol.ui.components.display

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.clipboard.rememberAppClipboard
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import kotlinx.coroutines.delay

/**
 * 统一信息详情键值对展示行
 */
@Composable
fun AppDetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    canCopy: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    labelWidth: Dp? = null,
    valueWeight: FontWeight = FontWeight.Medium,
    compact: Boolean = false,
    alignTop: Boolean = false,
) {
    val clipboard = rememberAppClipboard()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val accessibilityManager = LocalAccessibilityManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
    val valueStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = valueWeight)
    val gap = if (compact) 8.dp else 16.dp
    val iconSize = if (compact) 16.dp else 18.dp
    val hintStyle = MaterialTheme.typography.labelSmall
    val displayedValue = value.ifBlank { "--" }
    val copyable = canCopy && value.isNotBlank()
    var copied by remember(label, value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(accessibilityManager?.calculateRecommendedTimeoutMillis(
                originalTimeoutMillis = 2000L,
                containsText = true,
                containsIcons = false,
                containsControls = false,
            ) ?: 2000L)
            copied = false
        }
    }
    val copyValue = {
        clipboard.copy(value, label = label)
        AppHaptics.tick(haptics)
        copied = true
    }

    val rowModifier = if (copyable) {
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "复制$label",
                onLongClickLabel = "复制$label",
                onClick = copyValue,
                onLongClick = copyValue,
            )
            .semantics { if (copied) stateDescription = "已复制" }
            .padding(vertical = 5.dp)
    } else {
        modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 40.dp else 0.dp)
            .wrapContentHeight()
            .padding(vertical = if (compact && alignTop) 10.dp else 5.dp)
    }

    BoxWithConstraints(modifier = rowModifier) {
        val measuredLabel = textMeasurer.measure(label, labelStyle).size.width
        val labelPx = with(density) { labelWidth?.roundToPx() ?: measuredLabel }
        val iconPx = with(density) { if (icon != null) (iconSize + 8.dp).roundToPx() else 0 }
        val hintPx = if (copyable) textMeasurer.measure("已复制", hintStyle).size.width +
            with(density) { gap.roundToPx() } else 0
        val available = constraints.maxWidth - labelPx - iconPx - hintPx - with(density) { gap.roundToPx() }
        // 固定标签列允许值在右侧折行，空间过窄或放大字号后改成上下排布。
        val stacked = if (labelWidth == null) {
            textMeasurer.measure(displayedValue, valueStyle).size.width > available
        } else {
            measuredLabel > labelPx || available < labelPx
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = if (alignTop) Alignment.Top else Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                Row(
                    modifier = if (stacked) Modifier.weight(1f) else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(iconSize))
                    }
                    Text(
                        label, style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (!stacked && labelWidth != null) Modifier.width(labelWidth) else Modifier,
                    )
                }
                if (!stacked) {
                    Text(displayedValue, style = valueStyle, color = valueColor, textAlign = if (labelWidth == null) TextAlign.End else TextAlign.Start,
                        maxLines = maxLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                }
                if (copyable) {
                    Text(if (copied) "已复制" else "复制", style = hintStyle, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            if (stacked) {
                Text(displayedValue, style = valueStyle, color = valueColor, textAlign = TextAlign.Start,
                    maxLines = maxLines.coerceAtLeast(1), overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
