package cn.pxyb.mycontrol.ui.components.filter

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.MotionTokens

/**
 * 页内单选采用独立胶囊，宽屏保持紧凑，文字和数量可按可用宽度换行。
 *
 * 只用于「同一层级、原地切换内容」的视图切换（Role.Tab / selectableGroup 语义）。
 * 不要拿它当页面跳转入口：已选中项的点按会被下方 `if (!active)` 静默忽略，
 * 一旦串联到导航，第一项就会变成点了没有任何反应的死按钮。
 */
@Composable
fun <T> AppSegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLineLabels: Boolean = false,
    count: (T) -> Int? = { null },
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(50)
    val density = LocalDensity.current
    val spacing = with(density) { (if (singleLineLabels) 4.dp else 8.dp).roundToPx().toDp() }
    val horizontalPadding = if (singleLineLabels) 4.dp else 8.dp
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
    val optionCount = options.size.coerceAtLeast(1)
    val selectedIndex = options.indexOf(selected)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val totalSpacing = spacing * (optionCount - 1)
        val minimumItemWidths = if (singleLineLabels) {
            val textMeasurer = rememberTextMeasurer()
            with(density) {
                val paddingPx = horizontalPadding.roundToPx() * 2
                options.map { option ->
                    val textWidth = textMeasurer.measure(
                        text = label(option),
                        style = labelStyle,
                        softWrap = false,
                        maxLines = 1,
                    ).size.width
                    (textWidth + paddingPx).toDp().coerceAtLeast(48.dp)
                }
            }
        } else {
            emptyList()
        }
        val minimumRowWidth = minimumItemWidths.fold(totalSpacing) { total, width -> total + width }
        val preferredRowWidth = maxWidth.coerceAtMost(132.dp * optionCount)
        val rowWidth = if (singleLineLabels) preferredRowWidth.coerceAtLeast(minimumRowWidth) else preferredRowWidth
        val extraItemWidth = (rowWidth - minimumRowWidth) / optionCount
        val itemWidths = options.indices.map { (minimumItemWidths.getOrNull(it) ?: 0.dp) + extraItemWidth }
        val selectedPosition = selectedIndex.coerceAtLeast(0)
        val selectedOffset = itemWidths.take(selectedPosition)
            .fold(spacing * selectedPosition) { offset, width -> offset + width }
        val scrollModifier = if (rowWidth > maxWidth) Modifier.horizontalScroll(rememberScrollState()) else Modifier

        Box(modifier = scrollModifier.width(rowWidth)) {
            val indicatorOffset = animateDpAsState(
                targetValue = selectedOffset,
                animationSpec = MotionTokens.navigationTween(),
                label = "segment-indicator",
            )
            // 高亮独立于选项存续，移动时保持实色，避免新旧背景交替淡化造成闪烁。
            if (selectedIndex >= 0) {
                Box(Modifier.matchParentSize()) {
                    Surface(
                        modifier = Modifier
                            .offset { IntOffset(indicatorOffset.value.roundToPx(), 0) }
                            .width(itemWidths[selectedIndex])
                            .fillMaxHeight(),
                        shape = shape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {}
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, option ->
                    key(option) {
                        val active = selected == option
                        val interactionSource = remember { MutableInteractionSource() }
                        val contentColor by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = MotionTokens.navigationTween(),
                            label = "segment-content",
                        )
                        Box(
                            modifier = Modifier
                                .weight(if (singleLineLabels) itemWidths[index].value else 1f)
                                .fillMaxHeight()
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .selectable(
                                    selected = active,
                                    enabled = enabled,
                                    role = Role.Tab,
                                    interactionSource = interactionSource,
                                    indication = null,
                                    onClick = {
                                        if (!active) {
                                            AppHaptics.tick(haptics)
                                            onSelect(option)
                                        }
                                    },
                                )
                                .padding(horizontal = horizontalPadding, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = label(option),
                                    style = labelStyle,
                                    color = contentColor,
                                    textAlign = TextAlign.Center,
                                    softWrap = !singleLineLabels,
                                    maxLines = if (singleLineLabels) 1 else Int.MAX_VALUE,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                count(option)?.takeIf { it > 0 }?.let {
                                    Surface(
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                        shape = shape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = it.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = contentColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
