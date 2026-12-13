package cn.pxyb.mycontrol.ui.components.layout

import android.os.Build
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import kotlin.math.roundToInt
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.ui.components.interaction.pressFeedback
import cn.pxyb.mycontrol.ui.isRefreshing
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.components.feedback.AppCircularProgressIndicator
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

internal val LocalAppNavigationHandlesBack = staticCompositionLocalOf { false }
private val LocalTopBarProgress = compositionLocalOf { 0f }
private val LocalAppTopBarIcons = staticCompositionLocalOf { false }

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
    content: @Composable RowScope.() -> Unit,
) {
    val surfaceHeight = 56.dp - 12.dp * collapseProgress
    val dark = isAppInDarkTheme()
    val colors = MaterialTheme.colorScheme
    val backdrop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LocalTopBarBackdrop.current ?: emptyBackdrop()
    } else {
        null
    }
    Box(modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(surfaceHeight.coerceIn(44.dp, 56.dp)),
            shape = CircleShape,
            color = when {
                backdrop != null -> Color.Transparent
                dark -> colors.surfaceContainerHigh
                else -> colors.surface
            },
            border = if (backdrop == null) BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.35f)) else null,
            shadowElevation = when {
                backdrop == null -> 8.dp
                dark -> 0.dp
                else -> 6.dp
            },
        ) {
            if (backdrop != null) {
                NavigationGlass(backdrop, CircleShape, colors.surface, dark, Modifier.fillMaxSize())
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
    val progress = LocalTopBarProgress.current
    val titleScale = 1f - (2f / 18f) * progress
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val barWidth = maxWidth - (maxWidth - minOf(maxWidth, 186.dp)) * progress
        AppTopBarSurface(Modifier.width(barWidth), collapseProgress = progress) {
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (actions != null) AppTopBarActions(progress, actions)
        }
        }
        if (showBack && subtitle.isNotBlank() && appContentHeight() >= 360.dp) {
            Text(subtitle, modifier = Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AppTopBarActions(progress: Float, actions: @Composable RowScope.() -> Unit) {
    var moreOpen by remember { mutableStateOf(false) }
    // 展开层先退场、更多层后落位：两层可见窗口不重叠，避免叠在同一条右边缘上互相穿透。
    val expandedAlpha = 1f - smoothstep(0.02f, 0.22f, progress)
    val moreAlpha = smoothstep(0.24f, 0.44f, progress)
    // 交互与无障碍跟随可见性，而不是收拢进度的中点。
    val expandedInteractive = expandedAlpha >= 0.5f
    val useMore = moreAlpha >= 0.5f
    LaunchedEffect(useMore) { if (!useMore) moreOpen = false }
    Layout(modifier = Modifier.clipToBounds(), content = {
        Row(
            modifier = Modifier
                .then(if (expandedInteractive) Modifier else Modifier.clearAndSetSemantics {})
                .pointerInput(expandedInteractive) {
                    if (!expandedInteractive) awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                },
            verticalAlignment = Alignment.CenterVertically, content = actions,
        )
        Box(Modifier.then(if (!useMore) Modifier.clearAndSetSemantics {} else Modifier)) {
            AppHeaderIconButton(Icons.Outlined.MoreHoriz, "更多操作", { moreOpen = !moreOpen }, enabled = useMore)
            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                Row(Modifier.widthIn(max = 320.dp).horizontalScroll(rememberScrollState()).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically, content = actions)
            }
        }
    }) { measurables, constraints ->
        val expanded = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
        val more = measurables[1].measure(constraints.copy(minWidth = 0))
        val width = constraints.constrainWidth((expanded.width + (more.width - expanded.width) * progress).roundToInt())
        val height = constraints.constrainHeight(maxOf(expanded.height, more.height))
        layout(width, height) {
            // 当前可交互的一层最后放置，避免淡出中的按钮拦截点击。
            if (!useMore && progress > 0f) more.placeRelativeWithLayer(width - more.width, (height - more.height) / 2) { alpha = moreAlpha }
            expanded.placeRelativeWithLayer(width - expanded.width, (height - expanded.height) / 2) { alpha = expandedAlpha }
            if (useMore) more.placeRelativeWithLayer(width - more.width, (height - more.height) / 2) { alpha = moreAlpha }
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
        val contentBackdrop = if (headerBackdrop != null) {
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
        // 最后绘制胶囊；外部留白透明，不占用下方列表的滚动视口。
        if (showHeader) Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().onSizeChanged { headerHeightPx = it.height }
            .padding(start = AppPageHorizontalPadding, end = AppPageHorizontalPadding,
                top = contentPadding.calculateTopPadding() + AppPageTopSpacing, bottom = 4.dp)) {
            CompositionLocalProvider(LocalTopBarBackdrop provides headerBackdrop) {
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
        animationSpec = MotionTokens.followSpring(), label = "top-bar-follow-progress")
    CompositionLocalProvider(LocalTopBarProgress provides progress.coerceIn(0f, 1f), content = content)
}
