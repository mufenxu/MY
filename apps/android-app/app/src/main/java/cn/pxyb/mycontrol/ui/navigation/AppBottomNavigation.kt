package cn.pxyb.mycontrol.ui.navigation

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.components.layout.LocalAdaptiveWindow
import cn.pxyb.mycontrol.ui.components.layout.NavigationGlass
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import com.kyant.backdrop.backdrops.LayerBackdrop
import kotlin.math.roundToInt

// 紧凑浮动底栏：54dp 高，项 48dp 保住触控热区。
// 宽度按「可用空间均分」算，助手位恒定预留：开关助手时胶囊宽度一个 dp 都不变，只改居中位置。
// 手机不再设上界（360dp 屏 = 4×65 + 6 = 266dp），只有平板给项宽封顶 104dp（422dp）。
private val NavBarShape = RoundedCornerShape(50)
private val NavItemShape = RoundedCornerShape(50)
private val NavBarInnerPadding = 3.dp
private val NavItemMinHeight = 48.dp
private val NavItemWidthExpanded = 104.dp
private val NavIconSize = 22.dp
private val NavLabelSize = 11.sp
private val NavLabelLineHeight = 13.sp
private val NavHairlineWidth = 0.5.dp
private val NavShadowElevation = 6.dp
private val NavDockGap = 8.dp
private val NavDockHorizontalPadding = 16.dp
private val NavDockVerticalPadding = 6.dp
private val NavAssistantSize = 54.dp
private val NavAssistantSizeExpanded = 96.dp

@Composable
internal fun AppBottomNavigation(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((MainTab) -> Unit)? = null,
    assistant: (@Composable () -> Unit)? = null,
    backdrop: LayerBackdrop? = null,
) {
    val expanded = LocalAdaptiveWindow.current.isTabletOrExpanded
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NavDockHorizontalPadding, vertical = NavDockVerticalPadding),
    ) {
        // 助手位恒定预留（即使按钮当前隐藏），这样开关助手时胶囊宽度完全不变，只改居中位置。
        // 项宽把剩余空间均分给 4 个标签，圆钮始终保持原尺寸、不会被挤扁。
        val assistantSlot = (if (expanded) NavAssistantSizeExpanded else NavAssistantSize) + NavDockGap
        val widthForItems = (maxWidth - assistantSlot - NavBarInnerPadding * 2).coerceAtLeast(0.dp)
        val itemWidth = if (expanded) {
            // 平板给项宽封顶，避免 4 个标签横跨整块屏；手机直接均分，能多宽就多宽。
            minOf(NavItemWidthExpanded, widthForItems / appNavigationTabs.size)
        } else {
            widthForItems / appNavigationTabs.size
        }
        Row(
            // 整组居中：助手开关只改变这一组的内容宽度，胶囊自身宽度恒为 itemWidth × 4 + 内边距。
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(NavDockGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavigationBarSurface(
                selected = selected,
                expanded = expanded,
                onSelect = onSelect,
                onLongPress = onLongPress,
                itemWidth = itemWidth,
                backdrop = backdrop,
            )
            assistant?.invoke()
        }
    }
}

@Composable
private fun NavigationBarSurface(
    selected: MainTab,
    expanded: Boolean,
    onSelect: (MainTab) -> Unit,
    onLongPress: ((MainTab) -> Unit)?,
    itemWidth: Dp,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = isAppInDarkTheme()
    val useGlass = backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val indicatorFill = if (useGlass) {
        colors.primaryContainer.copy(alpha = if (dark) 0.24f else 0.32f)
    } else {
        colors.primaryContainer
    }
    val selectedIndex = appNavigationTabs.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
    val itemWidthPx = with(LocalDensity.current) { itemWidth.roundToPx() }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val haptics = LocalHapticFeedback.current
    val selectTab by rememberUpdatedState(onSelect)
    val interactions = remember { appNavigationTabs.map { MutableInteractionSource() } }
    val pressed by key(selectedIndex) { interactions[selectedIndex].collectIsPressedAsState() }
    var dragIndex by remember(selectedIndex, itemWidthPx, direction) { mutableFloatStateOf(Float.NaN) }
    val dragging = !dragIndex.isNaN()
    val reduceMotion = isReduceMotionEnabled()
    val indicatorIndex by animateFloatAsState(
        targetValue = if (dragging) dragIndex else selectedIndex.toFloat(),
        animationSpec = if (dragging || reduceMotion) snap() else MotionTokens.navigationTween(),
        label = "nav-indicator-index",
    )
    val lifted = useGlass && !reduceMotion && (pressed || dragging)
    val lift by animateFloatAsState(
        targetValue = if (lifted) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else if (lifted) MotionTokens.pressTween() else MotionTokens.BouncySpring,
        label = "nav-indicator-lift",
    )
    val dragGesture = if (itemWidthPx > 0) {
        Modifier.pointerInput(selectedIndex, itemWidthPx, direction, haptics) {
            detectHorizontalDragGestures(
                onDragStart = { dragIndex = selectedIndex.toFloat() },
                onHorizontalDrag = { _, amount ->
                    dragIndex = (dragIndex + direction * amount / itemWidthPx)
                        .coerceIn(0f, appNavigationTabs.lastIndex.toFloat())
                },
                onDragEnd = {
                    val targetIndex = dragIndex.roundToInt()
                    dragIndex = Float.NaN
                    if (targetIndex != selectedIndex) {
                        AppHaptics.tick(haptics)
                        selectTab(appNavigationTabs[targetIndex].tab)
                    }
                },
                onDragCancel = { dragIndex = Float.NaN },
            )
        }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .width(itemWidth * appNavigationTabs.size + NavBarInnerPadding * 2)
            // 浅色用冷调柔影托起胶囊。
            .then(
                if (dark) {
                    Modifier
                } else {
                    Modifier.shadow(
                        elevation = NavShadowElevation,
                        shape = NavBarShape,
                        clip = false,
                        ambientColor = ColorTokens.CardShadowLight,
                        spotColor = ColorTokens.CardShadowLight,
                    )
                },
            )
            .clip(NavBarShape)
            .then(
                if (useGlass) {
                    Modifier
                } else {
                    Modifier.background(colors.surface).border(
                        NavHairlineWidth,
                        if (dark) Color.White.copy(alpha = 0.09f) else colors.outlineVariant.copy(alpha = 0.75f),
                        NavBarShape,
                    )
                },
            ),
    ) {
        if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            NavigationGlass(
                backdrop = backdrop,
                shape = NavBarShape,
                surface = colors.surface,
                dark = dark,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(Modifier.padding(NavBarInnerPadding)) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .offset {
                            val index = if (dragIndex.isNaN()) indicatorIndex else dragIndex
                            IntOffset((itemWidthPx * index).roundToInt(), 0)
                        }
                        .width(itemWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = 1f + 0.06f * lift
                            scaleY = 1f + 0.04f * lift
                        }
                        .background(indicatorFill, NavItemShape)
                        .then(
                            if (useGlass) {
                                Modifier.border(NavHairlineWidth, Color.White.copy(alpha = if (dark) 0.20f else 0.64f), NavItemShape)
                            } else {
                                Modifier
                            },
                        ),
                )
            }
            Row(
                modifier = Modifier.selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                appNavigationTabs.forEachIndexed { index, item ->
                    val isSelected = selected == item.tab
                    BottomNavigationItem(
                        item = item,
                        selected = isSelected,
                        expanded = expanded,
                        itemWidth = itemWidth,
                        glass = useGlass,
                        interaction = interactions[index],
                        modifier = if (isSelected) dragGesture else Modifier,
                        onLongClick = onLongPress?.let { handler -> { handler(item.tab) } },
                    ) { onSelect(item.tab) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BottomNavigationItem(
    item: TabItem,
    selected: Boolean,
    expanded: Boolean,
    itemWidth: Dp,
    glass: Boolean,
    interaction: MutableInteractionSource,
    modifier: Modifier,
    onLongClick: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val foreground by animateColorAsState(
        when {
            selected && glass -> lerp(colors.primary, colors.onSurface, 0.55f)
            selected -> colors.primary
            glass -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        tween(MotionTokens.DurationShort), label = "nav-foreground",
    )
    val itemModifier = modifier.width(itemWidth).heightIn(min = NavItemMinHeight)
        .pressFeedback(interaction)
        .clip(NavItemShape)
        .semantics { this.selected = selected }
        .combinedClickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            role = Role.Tab,
            onLongClickLabel = "快捷直达${item.label}子功能",
            onLongClick = onLongClick?.let { handler ->
                {
                    AppHaptics.heavy(haptics)
                    handler()
                }
            },
            onClick = { AppHaptics.tick(haptics); onClick() },
        )
        .padding(vertical = 4.dp)
    val content: @Composable () -> Unit = {
        Icon(item.icon, contentDescription = null, tint = foreground, modifier = Modifier.size(NavIconSize))
        Text(item.label, color = foreground, fontSize = NavLabelSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            lineHeight = NavLabelLineHeight, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (expanded) Row(
        modifier = itemModifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() } else Column(
        modifier = itemModifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        content()
    }
}
