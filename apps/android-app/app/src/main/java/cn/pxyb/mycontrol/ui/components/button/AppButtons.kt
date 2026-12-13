package cn.pxyb.mycontrol.ui.components.button

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.Coral
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator

/** 弹窗主操作按钮：对齐官方科技蓝与 48dp 最小高度。 */
// 主操作、次要操作与危险操作共享触控尺寸和胶囊形状。

/**
 * 柔光平面表面配方：纵向微渐变（顶部略亮、底部极浅压暗）+ 1dp 顶部受光细线 + 1dp 中性投影。
 * 由 [appButtonFinish] 统一绘制，三级按钮只换配色；按压时按钮与投影整体缩放，投影不单独收缩。
 *
 * 2026-12-12 起不再画 1.5dp 底部暗边、也不再用品牌色做柔影：卡片本身是零阴影实色，
 * 按钮带着彩色光晕就会浮在卡片之上，所以改为中性 1dp 影，让按钮落在同一层。
 */
private class ButtonFinish(
    val stops: List<Color>,
    val topLight: Color,
    val ring: Color?,
    val shadowColor: Color,
    val elevation: Dp,
)

/** 中性投影：浅色取主题前景的低透明度，深色取纯黑。按钮的影不再携带品牌色。 */
@Composable
private fun neutralShadow(): Color =
    if (isAppInDarkTheme()) {
        Color.Black.copy(alpha = 0.70f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.50f)
    }

/** 主按钮与危险按钮的受压缩放：比共享默认值略强，配合阴影收拢形成“按下去”的手感。 */
private const val AppButtonPressedScale = 0.985f

@Composable
private fun primaryFinish(base: Color): ButtonFinish = if (isAppInDarkTheme()) {
    ButtonFinish(
        stops = listOf(lerp(base, Color.White, 0.26f), base, lerp(base, Color.Black, 0.10f)),
        topLight = Color.White.copy(alpha = 0.26f),
        ring = null,
        shadowColor = neutralShadow(),
        elevation = 1.dp,
    )
} else {
    ButtonFinish(
        stops = listOf(lerp(base, Color.White, 0.085f), base, lerp(base, Color.Black, 0.05f)),
        topLight = Color.White.copy(alpha = 0.22f),
        ring = null,
        shadowColor = neutralShadow(),
        elevation = 1.dp,
    )
}

@Composable
private fun secondaryFinish(base: Color): ButtonFinish {
    val dark = isAppInDarkTheme()
    return ButtonFinish(
        stops = listOf(lerp(base, Color.White, if (dark) 0.07f else 0.70f), base),
        topLight = Color.White.copy(alpha = if (dark) 0.07f else 0.85f),
        ring = if (dark) Color.White.copy(alpha = 0.07f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f),
        shadowColor = neutralShadow(),
        elevation = 1.dp,
    )
}

@Composable
private fun dangerFinish(base: Color): ButtonFinish = if (isAppInDarkTheme()) {
    ButtonFinish(
        stops = listOf(lerp(base, Color.White, 0.18f), base, lerp(base, Color.Black, 0.10f)),
        topLight = Color.White.copy(alpha = 0.40f),
        ring = null,
        shadowColor = neutralShadow(),
        elevation = 1.dp,
    )
} else {
    // 顶部向珊瑚红提亮而不是加白，保持警示红的饱和度。
    ButtonFinish(
        stops = listOf(lerp(base, Coral, 0.30f), base, lerp(base, Color.Black, 0.06f)),
        topLight = Color.White.copy(alpha = 0.22f),
        ring = null,
        shadowColor = neutralShadow(),
        elevation = 1.dp,
    )
}

@Composable
private fun Modifier.appButtonFinish(
    buttonShape: Shape,
    interactionSource: MutableInteractionSource,
    finish: ButtonFinish,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val progress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) MotionTokens.pressTween() else MotionTokens.releaseTween(),
        label = "button-finish",
    )
    return this
        .graphicsLayer {
            shape = buttonShape
            clip = true
            // 投影跟随按钮整体缩放；按下时不单独收缩，避免影子和按钮边缘错位。
            shadowElevation = finish.elevation.toPx()
            ambientShadowColor = finish.shadowColor
            spotShadowColor = finish.shadowColor
        }
        .background(Brush.verticalGradient(finish.stops))
        .drawWithContent {
            drawContent()
            val outline = (buttonShape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect
            val radius = outline?.let { maxOf(it.topLeftCornerRadius.x, it.bottomRightCornerRadius.x) }
                ?: (size.minDimension / 2f)
            drawTopLight(finish.topLight.copy(alpha = finish.topLight.alpha * (1f - 0.6f * progress)), radius)
            finish.ring?.let { drawInnerRing(it, radius) }
        }
}

private fun DrawScope.drawTopLight(color: Color, radius: Float) {
    val stroke = 1.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(color, Color.Transparent), startY = 0f, endY = size.height * 0.5f),
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius((radius - stroke / 2f).coerceAtLeast(0f), (radius - stroke / 2f).coerceAtLeast(0f)),
        style = Stroke(stroke),
    )
}

private fun DrawScope.drawInnerRing(color: Color, radius: Float) {
    val stroke = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius((radius - stroke / 2f).coerceAtLeast(0f), (radius - stroke / 2f).coerceAtLeast(0f)),
        style = Stroke(stroke),
    )
}

/** 主操作使用主题强调色：浅色蓝底白字，深色浅蓝底深字，表面为柔光平面配方。 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 48.dp,
    shape: RoundedCornerShape = RoundedCornerShape(50),
    compact: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val primary = MaterialTheme.colorScheme.primary
    val contentColor = MaterialTheme.colorScheme.onPrimary
    val lit = enabled || loading
    Button(
        onClick = {
            AppHaptics.tick(haptics)
            onClick()
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = height)
            .pressFeedback(interactionSource, pressedScale = AppButtonPressedScale)
            .then(
                if (lit) Modifier.appButtonFinish(shape, interactionSource, primaryFinish(primary)) else Modifier,
            )
            .semantics { if (loading) stateDescription = "处理中" },
        interactionSource = interactionSource,
        enabled = enabled && !loading,
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            disabledElevation = 0.dp,
        ),
        colors = ButtonDefaults.buttonColors(
            // 表面由 appButtonFinish 绘制，按钮自身只在不可用时铺禁用底色。
            containerColor = if (lit) Color.Transparent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            contentColor = contentColor,
            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
    ) {
        AppButtonContent(
            text, icon, loading,
            if (compact) MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.labelLarge,
        )
    }
}

/** 中性柔光次要操作：微渐变灰底 + 发丝描边 + 1dp 中性影，与主按钮形成明确权重。 */
@Composable
fun AppSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 48.dp,
    shape: RoundedCornerShape = RoundedCornerShape(50),
    compact: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val lit = enabled || loading
    Button(
        onClick = {
            AppHaptics.tick(haptics)
            onClick()
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = height)
            .pressFeedback(interactionSource, pressedScale = AppButtonPressedScale)
            .then(
                if (lit) {
                    Modifier.appButtonFinish(shape, interactionSource, secondaryFinish(MaterialTheme.colorScheme.surfaceContainerHigh))
                } else {
                    Modifier
                },
            )
            .semantics { if (loading) stateDescription = "处理中" },
        interactionSource = interactionSource,
        enabled = enabled && !loading,
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (lit) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
    ) {
        AppButtonContent(
            text, icon, loading,
            if (compact) MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * 行内文字操作 (Quiet Text Action)
 *
 * 专用于**自带底色的容器**里的操作：区块标题栏（`AppSectionHeader.trailing`）、工具条、提示条。
 * 无底色、无描边、无投影，只有文字和一条可选的 `›`，与标题处于同一视觉层。
 *
 * 2026-12-12 定：这些位置**不能**用 `AppSecondaryButton`。标题栏自身是 `surfaceContainerHigh`
 * 的浅色条，次要按钮的白微渐变 + 1dp 受光 + 发丝描边叠在灰条上会变成"带亮边的白块"，
 * 比标题还抢眼。文字操作的视觉重量接近于零，读起来才是"这一栏的附属动作"。
 *
 * 需要"明显是个按钮"时不要退回胶囊，改用 `AppFilterChip`，或把操作挪到卡片正文里。
 *
 * @param color 文字与箭头颜色；默认 `onSurfaceVariant`（比标题轻一档），
 *   放在深色或彩色容器里（如 toast）时传入该容器自己的强调色。
 */
@Composable
fun AppTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true,
    showChevron: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val contentColor = if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    AppHaptics.tick(haptics)
                    onClick()
                },
            )
            .pressFeedback(interactionSource, pressedScale = 0.96f)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showChevron) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = contentColor.copy(alpha = 0.7f),
            )
        }
    }
}

/**
 * 危险警示按钮 (Rose Soft Raised Pill)
 *
 * 表面处理与主按钮一致（红色微渐变 + 1dp 受光 + 1dp 中性影），取主题 error / onError，深浅色统一处理。
 */
@Composable
fun AppDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 48.dp,
    shape: RoundedCornerShape = RoundedCornerShape(50),
    compact: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val error = MaterialTheme.colorScheme.error
    val lit = enabled || loading
    Button(
        onClick = {
            AppHaptics.heavy(haptics)
            onClick()
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = height)
            .pressFeedback(interactionSource, pressedScale = AppButtonPressedScale)
            .then(
                if (lit) Modifier.appButtonFinish(shape, interactionSource, dangerFinish(error)) else Modifier,
            )
            .semantics { if (loading) stateDescription = "处理中" },
        interactionSource = interactionSource,
        enabled = enabled && !loading,
        shape = shape,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (lit) Color.Transparent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            contentColor = MaterialTheme.colorScheme.onError,
            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
    ) {
        AppButtonContent(
            text, icon, loading,
            if (compact) MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * 全 App 现代行内轻量危险微胶囊按钮 (Compact Soft Danger Pill)
 *
 * 专用于列表项、卡片行内右侧的次要危险操作（如“撤销”、“移除”、“解绑”），
 * 采用柔和微透危险红底色 + 浅红微切边 + 全圆角胶囊，警示清晰、体量克制、不遮挡同行信息。
 */
@Composable
fun AppInlineDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor = if (enabled || loading) ColorTokens.Red.container else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (enabled || loading) ColorTokens.Red.foreground else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val borderColor = if (enabled || loading) ColorTokens.Red.border else MaterialTheme.colorScheme.outlineVariant
    // 与三级胶囊同源的顶部受光，只留一条细线，保持微胶囊的克制体量。
    val topLight = Color.White.copy(alpha = if (isAppInDarkTheme()) 0.08f else 0.70f)

    Surface(
        onClick = {
            AppHaptics.heavy(haptics)
            onClick()
        },
        modifier = modifier
            .minimumInteractiveComponentSize()
            .pressFeedback(interactionSource, pressedScale = 0.96f)
            .drawWithContent {
                drawContent()
                drawTopLight(topLight, size.minDimension / 2f)
            }
            .semantics { if (loading) stateDescription = "处理中" },
        interactionSource = interactionSource,
        enabled = enabled && !loading,
        shape = RoundedCornerShape(50),
        color = bgColor,
        contentColor = contentColor,
        border = BorderStroke(0.6.dp, borderColor),
        shadowElevation = 0.dp,
    ) {
        Box(Modifier.padding(horizontal = 11.dp, vertical = 5.dp)) {
            AppButtonContent(
                text, icon, loading,
                MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                iconSize = 13.dp, spacing = 4.dp,
            )
        }
    }
}

@Composable
private fun AppButtonContent(
    text: String,
    icon: ImageVector?,
    loading: Boolean,
    style: TextStyle,
    iconSize: Dp = 18.dp,
    spacing: Dp = 8.dp,
) {
    Box(contentAlignment = Alignment.Center) {
        // 预留进度图标宽度，加载前后尺寸一致；占位内容不参与读屏。
        Row(
            modifier = Modifier.clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            Spacer(Modifier.size(iconSize))
            Text(text, style = style, color = Color.Transparent, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (loading) {
                AppCircularProgressIndicator(
                    modifier = Modifier.size(iconSize).clearAndSetSemantics {},
                    color = LocalContentColor.current,
                )
            } else if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize), tint = LocalContentColor.current)
            }
            Text(text, style = style, color = LocalContentColor.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
