package cn.pxyb.mycontrol.ui.components.input

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppIconTile
import cn.pxyb.mycontrol.ui.components.picker.AppWheelPicker
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.MotionTokens

data class AppSelectOption<T>(val value: T, val label: String, val detail: String? = null)

private val AppPickerFieldShape = RoundedCornerShape(16.dp)

/**
 * 统一下拉选择字段。
 *
 * 展开后是底部滚轮弹层：上下滑动把选项转到中间高亮区，点「完成」才写入选中值；
 * 点空白处或返回键关闭表示放弃，不改动当前值。居中项的说明文字显示在滚轮下方。
 */
@Composable
fun <T> AppSelectField(
    label: String,
    value: T?,
    options: List<AppSelectOption<T>>,
    onValueChange: (T) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    enabled: Boolean = true,
    icon: ImageVector? = null,
    externalLabel: Boolean = false,
    compact: Boolean = false,
    singleLineValue: Boolean = false,
    optionLeadingContent: (@Composable (AppSelectOption<T>) -> Unit)? = null,
) {
    val selectedOption = options.firstOrNull { it.value == value }
    val canExpand = enabled && options.isNotEmpty()
    val fieldLeading: (@Composable () -> Unit)? =
        if (optionLeadingContent != null && selectedOption != null) {
            { optionLeadingContent(selectedOption) }
        } else {
            null
        }
    Column(modifier = modifier) {
        if (externalLabel) {
            Text(
                text = label,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canExpand) 1f else 0.38f),
            )
        }
        AppPickerField(
            label = label,
            value = selectedOption?.label.orEmpty(),
            placeholder = placeholder,
            enabled = canExpand,
            icon = icon,
            showLabel = !externalLabel,
            expanded = expanded && canExpand,
            leadingContent = fieldLeading,
            compact = compact,
            singleLineValue = singleLineValue,
            onClick = { onExpandedChange(true) },
        )
        if (expanded && canExpand) {
            AppOptionWheelSheet(
                title = label,
                options = options,
                value = value,
                leadingContent = optionLeadingContent,
                onDismiss = { onExpandedChange(false) },
                onConfirm = { picked ->
                    onExpandedChange(false)
                    if (picked != value) onValueChange(picked)
                },
            )
        }
    }
}

/** 下拉选择的滚轮弹层：标题与「完成」并排，滚轮下方显示居中项的说明文字。 */
@Composable
private fun <T> AppOptionWheelSheet(
    title: String,
    options: List<AppSelectOption<T>>,
    value: T?,
    leadingContent: (@Composable (AppSelectOption<T>) -> Unit)?,
    onDismiss: () -> Unit,
    onConfirm: (T) -> Unit,
) {
    if (options.isEmpty()) return
    var pendingIndex by remember { mutableIntStateOf(options.indexOfFirst { it.value == value }.coerceAtLeast(0)) }
    val pendingOption = options.getOrNull(pendingIndex)
    val detail = pendingOption?.detail.orEmpty()

    AppDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(12.dp))
                AppButton(
                    text = "完成",
                    onClick = { options.getOrNull(pendingIndex)?.let { onConfirm(it.value) } },
                    height = 40.dp,
                )
            }
            Spacer(Modifier.height(12.dp))
            AppWheelPicker(
                items = options,
                selectedIndex = pendingIndex.coerceIn(0, options.lastIndex),
                onSelectedIndexChanged = { pendingIndex = it },
                modifier = Modifier.fillMaxWidth(),
                itemContent = { option, distance ->
                    val active = distance == 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp)
                            .semantics {
                                role = Role.RadioButton
                                selected = active
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (leadingContent != null) {
                            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leadingContent(option) }
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = option.label,
                            style = if (active) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (distance == 1) 0.55f else 0.3f)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            )
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * 日期、时间与选项选择器共用字段表面和按钮语义。
 *
 * 主题字段底色、无边框；右侧箭头装在圆形底衬里，`expanded` 为真时旋转 180° 并切换为主色浅底。
 */
@Composable
fun AppPickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    enabled: Boolean = true,
    icon: ImageVector? = null,
    showLabel: Boolean = true,
    leadingContent: (@Composable () -> Unit)? = null,
    expanded: Boolean = false,
    compact: Boolean = false,
    singleLineValue: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(MotionTokens.DurationMedium, easing = MotionTokens.SmoothEasing),
        label = "picker-chevron-rotation",
    )
    val containerColor by animateColorAsState(
        targetValue = if (expanded) scheme.surfaceContainerHigh else scheme.surfaceContainerLow,
        animationSpec = MotionTokens.navigationTween(),
        label = "picker-container",
    )
    val chevronBackground by animateColorAsState(
        targetValue = if (expanded) scheme.primaryContainer else scheme.surfaceContainerHigh,
        animationSpec = MotionTokens.navigationTween(),
        label = "picker-chevron-background",
    )
    val chevronTint by animateColorAsState(
        targetValue = if (expanded) scheme.primary else scheme.onSurfaceVariant,
        animationSpec = MotionTokens.navigationTween(),
        label = "picker-chevron-tint",
    )
    val showLeading = !compact && (leadingContent != null || icon != null)
    val chevronInLabel = compact && showLabel
    val chevron: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(if (compact) 20.dp else 28.dp)
                .background(chevronBackground, CircleShape)
                .graphicsLayer { rotationZ = chevronRotation },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 14.dp else 18.dp),
                tint = chevronTint,
            )
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(AppPickerFieldShape)
            .semantics { if (!showLabel) contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button) {
                AppHaptics.tick(haptics)
                onClick()
            },
        shape = AppPickerFieldShape,
        color = containerColor,
    ) {
        Row(
            modifier = if (compact) Modifier.padding(8.dp) else {
                Modifier.padding(start = if (showLeading) 10.dp else 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showLeading && leadingContent != null) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { leadingContent() }
                Spacer(Modifier.width(12.dp))
            } else if (showLeading && icon != null) {
                AppIconTile(icon, tint = scheme.primary, background = scheme.primaryContainer)
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
                if (showLabel) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = label,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
                            maxLines = if (chevronInLabel) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (chevronInLabel) {
                            Spacer(Modifier.width(4.dp))
                            chevron()
                        }
                    }
                }
                val hasValue = value.isNotBlank()
                Text(
                    text = if (hasValue) value else placeholder,
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        hasValue -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = if (singleLineValue || compact || !showLabel) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!chevronInLabel) {
                Spacer(Modifier.width(if (compact) 4.dp else 12.dp))
                chevron()
            }
        }
    }
}
