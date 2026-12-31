package cn.pxyb.mycontrol.ui.components.layout

import android.os.Build
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import kotlin.math.roundToInt
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.isRefreshing
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.Forest
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import cn.pxyb.mycontrol.ui.theme.LocalLowPowerGlass
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs

internal val LocalAppNavigationHandlesBack = staticCompositionLocalOf { false }
private val LocalTopBarProgress = compositionLocalOf { 0f }
private val LocalAppTopBarIcons = staticCompositionLocalOf { false }

/** 顶部悬浮胶囊灵动融合的短提示状态（仅用于非错误的瞬时成功反馈）。 */
internal data class TopBarMorphFeedback(
    val message: String = "",
    val visible: Boolean = false,
    val onDismiss: () -> Unit = {},
)

/** 外壳感知当前页面是否挂载了可融合顶栏的注册入口。 */
internal fun interface TopBarMorphHost {
    fun register(): () -> Unit
}

internal val LocalTopBarMorphFeedback = compositionLocalOf { TopBarMorphFeedback() }
internal val LocalTopBarMorphHost = staticCompositionLocalOf<TopBarMorphHost?> { null }

/** 顶栏收拢胶囊展开「更多操作」时的状态；外壳持有以便点击正文空白处收回。 */
private class TopBarExpansionState {
    var expanded by mutableStateOf(false)
        private set
    private var openedAtProgress = 0f

    fun toggle(progress: Float) {
        if (expanded) {
            expanded = false
        } else {
            openedAtProgress = progress
            expanded = true
        }
    }

    fun close() { expanded = false }

    /** 展开期间滚动导致收拢进度变化时自动收回，不冻结列表滚动。 */
    fun closeIfScrolled(progress: Float) {
        if (expanded && abs(progress - openedAtProgress) > 0.02f) expanded = false
    }
}

private val LocalTopBarExpansion = compositionLocalOf<TopBarExpansionState?> { null }

/** 收拢胶囊原地展开「更多操作」后需要给标题保留的最小宽度。 */
private val TopBarExpandedTitleMinWidth = 56.dp
/** 展开态的固定占位：内容层左右内边距 8dp + 前导操作位 48dp + 标题最小宽度 56dp。 */
private val TopBarExpandedFixedWidth = 8.dp + 48.dp + TopBarExpandedTitleMinWidth

/**
 * 悬浮在顶部导航胶囊正下方的覆层（错误提示、离线提示、无融合顶栏时的降级提示）顶部偏移量：
 * AppPageTopSpacing(6dp) + AppSecondaryHeader 上边距(8dp) + 胶囊高度(56dp) + 呼吸缝隙(8dp) = 78dp。
 */
internal val AppTopBarFloatingOverlayTopOffset = 78.dp

internal val AppPageHorizontalPadding = 16.dp
internal val AppPageTopSpacing = 6.dp
internal val AppPageBottomSpacing = 16.dp
internal val AppPageActionSize = 36.dp
/** 极简取景：圆头细线四角与扫描线，由按钮继承主题前景色。 */
internal val AppScanIcon: ImageVector by lazy {
    ImageVector.Builder("AppScan", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(4f, 7f); lineTo(4f, 5f); quadTo(4f, 3f, 6f, 3f); lineTo(8f, 3f)
            moveTo(16f, 3f); lineTo(18f, 3f); quadTo(20f, 3f, 20f, 5f); lineTo(20f, 7f)
            moveTo(20f, 17f); lineTo(20f, 19f); quadTo(20f, 21f, 18f, 21f); lineTo(16f, 21f)
            moveTo(8f, 21f); lineTo(6f, 21f); quadTo(4f, 21f, 4f, 19f); lineTo(4f, 17f)
            moveTo(7f, 12f); lineTo(17f, 12f)
        }
    }.build()
}
/** 默认页面宽度；工作台、阅读和表单由外壳按用途覆盖。 */
internal val AppTabletContentMaxWidth = 1120.dp

internal data class AuthenticatedShellInsets(
    val navigationTop: Dp,
    val navigationStart: Dp,
    val navigationEnd: Dp,
    val contentBottom: Dp,
)

internal fun resolveAuthenticatedShellInsets(
    safeTop: Dp,
    safeStart: Dp,
    safeEnd: Dp,
    safeBottom: Dp,
    isSubScreen: Boolean,
    isTablet: Boolean = false,
    usesNavigationRail: Boolean = false,
): AuthenticatedShellInsets = AuthenticatedShellInsets(
    navigationTop = safeTop,
    navigationStart = safeStart,
    navigationEnd = safeEnd,
    // 侧边导航轨不占用底部空间；只有显示底栏的页面才为它预留高度。
    contentBottom = safeBottom + if (usesNavigationRail || (isSubScreen && !isTablet)) 16.dp else 90.dp,
)

internal fun appPageContentPadding(
    contentPadding: PaddingValues,
    topSpacing: Dp = AppPageTopSpacing,
    bottomSpacing: Dp = AppPageBottomSpacing,
    topPadding: Dp = contentPadding.calculateTopPadding() + topSpacing,
    horizontalPadding: Dp = AppPageHorizontalPadding,
): PaddingValues {
    val fixedPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = topPadding)
    return object : PaddingValues by fixedPadding {
        // 键盘内边距由布局读取，避免在组合阶段展开成逐帧变化的 Dp。
        override fun calculateBottomPadding(): Dp = contentPadding.calculateBottomPadding() + bottomSpacing
    }
}

@Composable
internal fun AppTopBarSurface(
    modifier: Modifier = Modifier,
    collapseProgress: Float = 0f,
    accentBorderColor: Color? = null,
    strongerGlassTint: Boolean = false,
    surfaceHeightOverride: Dp? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val surfaceHeight = surfaceHeightOverride ?: (56.dp - 12.dp * collapseProgress).coerceIn(44.dp, 56.dp)
    val dark = isAppInDarkTheme()
    val colors = MaterialTheme.colorScheme
    // 没有同页取样的 Backdrop 宿主（如全屏覆盖层里的页面）时不伪造空层：空层经透镜后会渲染成灰胶囊。
    // 此时与 Android 9–11 一致退回主题实色表面，由调用方自行决定是否提供真实 backdrop。
    val backdrop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LocalTopBarBackdrop.current
    } else {
        null
    }
    val resolvedBorder = when {
        accentBorderColor != null -> BorderStroke(1.dp, accentBorderColor)
        backdrop == null -> BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.35f))
        else -> null
    }
    Box(modifier.fillMaxWidth().heightIn(min = maxOf(56.dp, surfaceHeight)), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(surfaceHeight),
            shape = CircleShape,
            color = when {
                backdrop != null -> Color.Transparent
                dark -> colors.surfaceContainerHigh
                else -> colors.surface
            },
            border = resolvedBorder,
            shadowElevation = when {
                backdrop == null -> 8.dp
                dark -> 0.dp
                else -> 6.dp
            },
        ) {
            if (backdrop != null) {
                NavigationGlass(
                    backdrop = backdrop,
                    shape = CircleShape,
                    surface = colors.surface,
                    dark = dark,
                    modifier = Modifier.fillMaxSize(),
                    strongerTint = strongerGlassTint,
                )
            }
        }
        // 内容层保留 48dp 热区，视觉表面可收至 44dp。
        CompositionLocalProvider(LocalAppTopBarIcons provides true) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

@Composable
fun AppSecondaryHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val morphHost = LocalTopBarMorphHost.current
    DisposableEffect(morphHost) {
        val unregister = morphHost?.register()
        onDispose { unregister?.invoke() }
    }
    val progress = LocalTopBarProgress.current
    val useMore = smoothstep(0.24f, 0.44f, progress) >= 0.5f
    val hostExpansion = LocalTopBarExpansion.current
    val fallbackExpansion = remember { TopBarExpansionState() }
    val expansion = hostExpansion ?: fallbackExpansion
    val moreOpen = expansion.expanded && useMore
    val actionsWidthPx = remember { mutableIntStateOf(0) }
    val moreWidthPx = remember { mutableIntStateOf(0) }
    val morph = LocalTopBarMorphFeedback.current
    val reduceMotion = isReduceMotionEnabled()
    val dark = isAppInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    var displayMessage by remember { mutableStateOf(morph.message) }
    if (morph.message.isNotBlank()) {
        displayMessage = morph.message
    }
    val morphProgress by animateFloatAsState(
        targetValue = if (morph.visible) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
        label = "top-bar-morph-progress",
    )
    var morphContentHeightPx by remember { mutableIntStateOf(0) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(morph.visible, displayMessage) {
        if (!morph.visible) {
            dragOffsetPx = 0f
            dragging = false
        }
    }
    val animatedDragOffset by animateFloatAsState(
        targetValue = dragOffsetPx,
        animationSpec = if (dragging || reduceMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow),
        label = "top-bar-morph-drag",
    )
    val dismissThresholdPx = with(density) { 72.dp.toPx() }
    val morphing = morphProgress > 0.001f
    // 胶囊展开「更多操作」后：滚回展开态、开始灵动融合或再次滚动都会收回。
    LaunchedEffect(useMore) { if (!useMore) expansion.close() }
    LaunchedEffect(morphing) { if (morphing) expansion.close() }
    if (expansion.expanded) {
        LaunchedEffect(progress) { expansion.closeIfScrolled(progress) }
    }
    BackHandler(enabled = expansion.expanded) { expansion.close() }
    val morphInteractive = morph.visible && morphProgress >= 0.5f
    val normalAlpha = (1f - morphProgress * 1.6f).coerceIn(0f, 1f)
    val morphAlpha = ((morphProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)
    val titleScale = 1f - (2f / 18f) * progress
    val accentColor = if (dark) colors.secondary else Forest
    val morphBorderColor = if (morphing) {
        val baseBorder = if (dark) ColorTokens.Green.foreground else Forest
        baseBorder.copy(alpha = (if (dark) 0.44f else 0.34f) * morphProgress)
    } else null
    val normalHeight = (56.dp - 12.dp * progress).coerceIn(44.dp, 56.dp)
    val morphHeightDp = with(density) { morphContentHeightPx.toDp() }
    val targetMorphHeight by animateDpAsState(
        targetValue = maxOf(48.dp, morphHeightDp),
        animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
        label = "top-bar-morph-height",
    )
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val normalWidth = maxWidth - (maxWidth - minOf(maxWidth, 186.dp)) * progress
            val targetMorphWidth = if (displayMessage.length <= 10 && density.fontScale <= 1.15f) {
                minOf(maxWidth, 236.dp)
            } else {
                minOf(maxWidth, 360.dp)
            }
            // 收拢态点「⋯」后胶囊原地加宽：按真实按钮测量宽度算出所需宽度，居中展开并保留标题。
            val actionsWidth = with(density) { actionsWidthPx.intValue.toDp() }
            val moreWidth = with(density) { moreWidthPx.intValue.toDp() }
            val expandedWidth = minOf(
                maxWidth,
                maxOf(normalWidth, TopBarExpandedFixedWidth + actionsWidth + moreWidth),
            )
            val extraWidth by animateDpAsState(
                targetValue = if (moreOpen) (expandedWidth - normalWidth).coerceAtLeast(0.dp) else 0.dp,
                animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
                label = "top-bar-more-width",
            )
            val extraHeight by animateDpAsState(
                targetValue = if (moreOpen) (48.dp - normalHeight).coerceAtLeast(0.dp) else 0.dp,
                animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
                label = "top-bar-more-height",
            )
            val barWidth = if (morphing) lerp(normalWidth, targetMorphWidth, morphProgress)
            else normalWidth + extraWidth
            val morphInteraction = remember { MutableInteractionSource() }
            val capsuleModifier = Modifier
                .width(barWidth)
                .graphicsLayer {
                    translationX = if (morphing) animatedDragOffset else 0f
                    if (morphing) {
                        alpha = (1f - abs(animatedDragOffset) / (dismissThresholdPx * 2f)).coerceIn(0.45f, 1f)
                    }
                }
                .then(
                    if (morphInteractive) {
                        Modifier
                            .clickable(
                                interactionSource = morphInteraction,
                                indication = null,
                                onClickLabel = "关闭提示",
                            ) {
                                AppHaptics.tick(haptics)
                                morph.onDismiss()
                            }
                            .pointerInput(displayMessage, dismissThresholdPx) {
                                detectHorizontalDragGestures(
                                    onDragStart = { dragging = true },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        dragOffsetPx += dragAmount
                                    },
                                    onDragEnd = {
                                        dragging = false
                                        if (abs(dragOffsetPx) >= dismissThresholdPx) {
                                            AppHaptics.tick(haptics)
                                            morph.onDismiss()
                                        } else {
                                            dragOffsetPx = 0f
                                        }
                                    },
                                    onDragCancel = {
                                        dragging = false
                                        dragOffsetPx = 0f
                                    },
                                )
                            }
                            .semantics(mergeDescendants = true) {
                                liveRegion = LiveRegionMode.Polite
                                dismiss(label = "关闭提示") {
                                    morph.onDismiss()
                                    true
                                }
                            }
                    } else Modifier,
                )
            AppTopBarSurface(
                modifier = capsuleModifier,
                collapseProgress = progress,
                accentBorderColor = morphBorderColor,
                strongerGlassTint = morphProgress > 0.35f,
                surfaceHeightOverride = if (morphing) lerp(normalHeight, targetMorphHeight, morphProgress)
                else normalHeight + extraHeight,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // 正常导航层：融合态启动时前半段快速淡出并屏蔽点击与读屏语义，避免与提示文字重叠。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = normalAlpha
                                val s = 1f - 0.04f * morphProgress
                                scaleX = s
                                scaleY = s
                            }
                            .then(if (morphInteractive) Modifier.clearAndSetSemantics {} else Modifier)
                            .pointerInput(morphInteractive) {
                                if (morphInteractive) awaitPointerEventScope {
                                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showBack) AppHeaderIconButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回", onClick = onBack,
                        ) else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            // 主页面无返回键时以应用品牌标占位；图形自带透明底，深浅色主题共用一张图。
                            Image(
                                painter = painterResource(R.drawable.brand_mark),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            title,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .graphicsLayer {
                                    scaleX = titleScale
                                    scaleY = titleScale
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                                .semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (actions != null) AppTopBarActions(
                            progress = progress,
                            moreOpen = moreOpen,
                            expansion = expansion,
                            onActionsWidthChanged = { width ->
                                if (width != actionsWidthPx.intValue) actionsWidthPx.intValue = width
                            },
                            onMoreWidthChanged = { width ->
                                if (width != moreWidthPx.intValue) moreWidthPx.intValue = width
                            },
                            actions = actions,
                        )
                    }
                    // 灵动融合提示层：后半段淡入，居中展示成功徽章与反馈文案。
                    if (morphing && displayMessage.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { morphContentHeightPx = it.height }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .graphicsLayer {
                                    alpha = morphAlpha
                                    val s = 0.94f + 0.06f * morphProgress
                                    scaleX = s
                                    scaleY = s
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = accentColor,
                                modifier = Modifier.size(20.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.onSecondary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Text(
                                text = displayMessage,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                }
            }
        }
        if (showBack && subtitle.isNotBlank() && appContentHeight() >= 360.dp) {
            Text(subtitle, modifier = Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AppTopBarActions(
    progress: Float,
    moreOpen: Boolean,
    expansion: TopBarExpansionState,
    onActionsWidthChanged: (Int) -> Unit,
    onMoreWidthChanged: (Int) -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    // 展开层先退场、更多层后落位：两层可见窗口不重叠，避免叠在同一条右边缘上互相穿透。
    val expandedAlpha = 1f - smoothstep(0.02f, 0.22f, progress)
    val moreAlpha = smoothstep(0.24f, 0.44f, progress)
    // 交互与无障碍跟随可见性，而不是收拢进度的中点。
    val expandedInteractive = expandedAlpha >= 0.5f
    val moreVisible = moreAlpha >= 0.5f
    val inlineOpen = moreOpen && moreVisible
    val reduceMotion = isReduceMotionEnabled()
    val inlineAlpha by animateFloatAsState(
        targetValue = if (inlineOpen) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else MotionTokens.standardTween(),
        label = "top-bar-inline-actions",
    )
    val inlineLayout = inlineOpen || inlineAlpha > 0.001f
    val actionsInteractive = expandedInteractive || (inlineOpen && inlineAlpha >= 0.5f)
    val actionsAlpha = maxOf(expandedAlpha, inlineAlpha)
    Layout(modifier = Modifier.clipToBounds(), content = {
        Row(
            modifier = Modifier
                .onSizeChanged { onActionsWidthChanged(it.width) }
                .then(if (actionsInteractive) Modifier else Modifier.clearAndSetSemantics {})
                .pointerInput(actionsInteractive, inlineOpen) {
                    when {
                        // 收拢态屏蔽被淡出的操作行，避免拦截胶囊或「⋯」的点击。
                        !actionsInteractive -> awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                        // 展开态点了任一操作后自动收起，避免返回页面时胶囊仍停在展开态。
                        inlineOpen -> awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                                if (event.type == PointerEventType.Release) expansion.close()
                            }
                        }
                        else -> Unit
                    }
                }
                .graphicsLayer { alpha = actionsAlpha },
            verticalAlignment = Alignment.CenterVertically, content = actions,
        )
        Box(
            modifier = Modifier
                .onSizeChanged { onMoreWidthChanged(it.width) }
                .then(if (!moreVisible) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            Crossfade(
                targetState = inlineOpen,
                animationSpec = MotionTokens.fastTween(),
                label = "top-bar-more-icon",
            ) { open ->
                if (open) {
                    AppHeaderIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = "收起更多操作",
                        onClick = { expansion.close() },
                        enabled = moreVisible,
                    )
                } else {
                    AppHeaderIconButton(
                        icon = Icons.Outlined.MoreHoriz,
                        contentDescription = "更多操作",
                        onClick = { expansion.toggle(progress) },
                        enabled = moreVisible,
                    )
                }
            }
        }
    }) { measurables, constraints ->
        val expanded = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
        val more = measurables[1].measure(constraints.copy(minWidth = 0))
        val normalWidth = expanded.width + (more.width - expanded.width) * progress
        val inlineWidth = more.width + expanded.width * inlineAlpha
        val targetWidth = when {
            inlineOpen -> inlineWidth
            // 收起动画期间在「常规渐变宽度」和「展开宽度」之间收束，避免落位跳变。
            inlineAlpha > 0.001f -> normalWidth + (inlineWidth - normalWidth) * inlineAlpha
            else -> normalWidth
        }
        val width = constraints.constrainWidth(targetWidth.roundToInt())
        val height = constraints.constrainHeight(maxOf(expanded.height, more.height))
        layout(width, height) {
            if (inlineLayout) {
                // 操作行紧贴「×」左侧，随宽度从胶囊内滑出；左侧越界部分由 clipToBounds 裁掉。
                expanded.placeRelativeWithLayer(
                    width - more.width - expanded.width, (height - expanded.height) / 2,
                ) { alpha = actionsAlpha }
                more.placeRelativeWithLayer(width - more.width, (height - more.height) / 2) { alpha = moreAlpha }
            } else {
                // 当前可交互的一层最后放置，避免淡出中的按钮拦截点击。
                if (!moreVisible && progress > 0f) more.placeRelativeWithLayer(
                    width - more.width, (height - more.height) / 2,
                ) { alpha = moreAlpha }
                expanded.placeRelativeWithLayer(
                    width - expanded.width, (height - expanded.height) / 2,
                ) { alpha = expandedAlpha }
                if (moreVisible) more.placeRelativeWithLayer(
                    width - more.width, (height - more.height) / 2,
                ) { alpha = moreAlpha }
            }
        }
    }
}

/** 0..1 平滑过渡；展开层与更多层共用同一收拢进度，但各自拥有不重叠的可见窗口。 */
private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun AppHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = AppPageActionSize,
    iconSize: Dp = 22.dp,
    shape: Shape = CircleShape,
    enabled: Boolean = true,
    loading: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color? = null,
    borderColor: Color? = null,
    useTopBarIcon: Boolean = LocalAppTopBarIcons.current,
) {
    val isDark = isAppInDarkTheme()
    val haptics = LocalHapticFeedback.current
    val resolvedBg = containerColor ?: Color.Transparent
    val resolvedBorder = borderColor ?: Color.Transparent

    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = {
            AppHaptics.tick(haptics)
            onClick()
        },
        enabled = enabled && !loading,
        interactionSource = interactionSource,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .pressFeedback(interactionSource, pressedScale = 0.92f),
        shape = shape,
        color = resolvedBg,
        border = BorderStroke(0.6.dp, resolvedBorder),
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = loading, animationSpec = MotionTokens.fastTween(), label = "header-action") { busy ->
                if (busy) {
                    AppCircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    val topBarIcon = if (useTopBarIcon && iconTint != Color.Unspecified) {
                        val accent = MaterialTheme.colorScheme.primary
                        remember(icon, iconTint, accent) { buildAppTopBarIcon(icon, iconTint, accent) }
                    } else null
                    Icon(
                        imageVector = topBarIcon ?: icon,
                        contentDescription = contentDescription,
                        tint = if (topBarIcon == null) iconTint else Color.Unspecified,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AppScanButton(
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    AppHeaderIconButton(
        icon = AppScanIcon,
        contentDescription = contentDescription,
        onClick = onClick,
        enabled = enabled,
        useTopBarIcon = true,
    )
}

/** 胶囊叠放在滚动内容上；首屏避让通过滚动内容的内边距实现。 */
@Composable
fun AppSubPage(
    title: String,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    showBack: Boolean = true,
    showHeader: Boolean = true,
    body: (@Composable (topContentPadding: Dp) -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit = {},
) {
    BackHandler(enabled = showBack && !LocalAppNavigationHandlesBack.current, onBack = onBack)
    val dark = isAppInDarkTheme()
    val topBarExpansion = remember { TopBarExpansionState() }
    val background = MaterialTheme.colorScheme.background
    val headerBackdrop = if (showHeader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        rememberLayerBackdrop {
            drawRect(background)
            drawContent()
        }
    } else {
        null
    }
    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val topContentPadding = if (!showHeader) contentPadding.calculateTopPadding()
        else if (headerHeightPx > 0) with(density) { headerHeightPx.toDp() } + 4.dp
        else contentPadding.calculateTopPadding() + AppPageTopSpacing + 84.dp
    Box(
        modifier = modifier.fillMaxSize().auroraBackdrop(dark),
        contentAlignment = Alignment.TopCenter,
    ) {
        val contentWidth = Modifier.widthIn(max = LocalAppContentMaxWidth.current).fillMaxWidth()
        val contentBackdrop = if (headerBackdrop != null && !LocalLowPowerGlass.current) {
            // 屏幕和玻璃取样复用正文的绘制层。
            Modifier.layerBackdrop(headerBackdrop).graphicsLayer()
        } else {
            Modifier
        }
        Box(Modifier.fillMaxHeight().then(contentWidth).then(contentBackdrop)) {
            if (body != null) {
                ProvideAppContentLayout(
                    modifier = Modifier.fillMaxSize()
                        .padding(appPageContentPadding(contentPadding, topPadding = 0.dp, horizontalPadding = 0.dp)),
                ) { body(topContentPadding) }
            } else PullToRefresh(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                enabled = onRefresh != null,
                atTop = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
            ) {
                LazyColumn(
                    state = listState, modifier = Modifier.fillMaxSize(),
                    contentPadding = appPageContentPadding(contentPadding, topPadding = topContentPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (subtitle.isNotBlank()) item(key = "app-page-description", contentType = "description") {
                        Text(subtitle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    content()
                }
            }
        }
        // 「更多操作」展开时铺一层无可见内容的点击层：点正文空白处先收起胶囊，不穿透触及页面控件。
        if (showHeader && topBarExpansion.expanded) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(topBarExpansion) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            topBarExpansion.close()
                        }
                    },
            )
        }
        // 最后绘制胶囊；外部留白透明，不占用下方列表的滚动视口。
        // 灵动融合提示若因多行文案撑高胶囊，不改写首屏内边距，防止下方列表发生跳动。
        val morphVisible = LocalTopBarMorphFeedback.current.visible
        if (showHeader) Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().onSizeChanged {
            if (!morphVisible || headerHeightPx == 0) headerHeightPx = it.height
        }
            .padding(start = AppPageHorizontalPadding, end = AppPageHorizontalPadding,
                top = contentPadding.calculateTopPadding() + AppPageTopSpacing, bottom = 4.dp)) {
            CompositionLocalProvider(
                LocalTopBarBackdrop provides headerBackdrop,
                LocalTopBarExpansion provides topBarExpansion,
            ) {
                CollapsingTopBar(listState) {
                    if (header != null) header() else AppSecondaryHeader(
                        title = title, subtitle = "", onBack = onBack, actions = actions, showBack = showBack,
                    )
                }
            }
        }
    }
}

@Composable
private fun CollapsingTopBar(listState: LazyListState, content: @Composable () -> Unit) {
    val collapseDistance = with(LocalDensity.current) { 200.dp.toPx() }
    var targetProgress by remember(listState) { mutableFloatStateOf(0f) }
    LaunchedEffect(listState, collapseDistance) {
        // 缓存短条目尺寸；滚动采样只输出进度，不为每帧创建条目集合。
        val itemSizes = IntArray(32) { -1 }
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            if (index >= itemSizes.size) {
                1f
            } else {
                val layoutInfo = listState.layoutInfo
                layoutInfo.visibleItemsInfo.forEach { item ->
                    if (item.index in itemSizes.indices) itemSizes[item.index] = item.size
                }
                var distance = listState.firstVisibleItemScrollOffset.toFloat()
                for (i in 0 until index) {
                    distance += (itemSizes[i].takeIf { it >= 0 } ?: collapseDistance.toInt()) + layoutInfo.mainAxisItemSpacing
                    if (distance >= collapseDistance) break
                }
                (distance / collapseDistance).coerceIn(0f, 1f)
            }
        }.collect { targetProgress = it }
    }
    val progress by animateFloatAsState(targetProgress,
        animationSpec = if (isReduceMotionEnabled()) snap() else MotionTokens.followSpring(),
        label = "top-bar-follow-progress")
    CompositionLocalProvider(LocalTopBarProgress provides progress.coerceIn(0f, 1f), content = content)
}
