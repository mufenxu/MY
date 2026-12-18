package cn.pxyb.mycontrol.ui.feature.pickup

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.AppHaptics
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import cn.pxyb.mycontrol.ui.theme.isAppInDarkTheme
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import kotlin.math.abs
import kotlin.math.max

private const val MapZoomStep = 1.32f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickupShelfMap(
    stationName: String,
    stationBrandColor: Color,
    layout: PickupShelfLayout?,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    if (layout == null) {
        AppInsetPanel(modifier) {
            Box(Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (loading) "正在读取货架地图…" else "暂无货架地图",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val darkTheme = isAppInDarkTheme()
    val reduceMotion = isReduceMotionEnabled()
    val powerSaveMode = remember(context) {
        runCatching {
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }.getOrDefault(false)
    }

    val colors = MaterialTheme.colorScheme
    val blueColors = ColorTokens.Blue
    val doorColors = ColorTokens.Green
    val counterColors = ColorTokens.Amber
    val deskColors = ColorTokens.Purple
    val shelfColors = ColorTokens.Sky
    val orangeColors = ColorTokens.Orange

    val parsed = remember(layout) { ParsedShelf3DLayout(layout) }
    val palette = remember(colors, darkTheme, stationBrandColor, blueColors, doorColors, counterColors, orangeColors, shelfColors) {
        PickupShelf3DPalette.fromTheme(
            colors = colors,
            darkTheme = darkTheme,
            stationBrand = stationBrandColor,
            blue = blueColors,
            green = doorColors,
            amber = counterColors,
            orange = orangeColors,
            sky = shelfColors,
        )
    }
    val sceneData = remember(parsed, palette) { buildDioramaScene3D(parsed, palette) }

    val controller = remember(parsed) { PickupShelf3DController(parsed, sceneData) }
    var snapshot by remember(parsed) { mutableStateOf<ShelfCameraSnapshot?>(null) }
    var selectedId by remember(parsed) { mutableStateOf<String?>(null) }
    var activeRoute by remember(parsed) { mutableStateOf<ShelfRouteResult?>(null) }
    var cameraPreset by remember(parsed) { mutableStateOf<ShelfCameraPreset?>(ShelfCameraPreset.Isometric) }
    var cutawayEnabled by remember { mutableStateOf(true) }
    var pickerOpen by remember(parsed) { mutableStateOf(false) }
    var fullscreenOpen by remember(parsed) { mutableStateOf(false) }
    var renderUnsupported by remember(parsed) { mutableStateOf(false) }
    val activeTextureView = remember(parsed) { arrayOfNulls<PickupShelf3DTextureView>(1) }

    LaunchedEffect(parsed, sceneData) {
        controller.updateScene(parsed, sceneData, resetCamera = false)
    }

    LaunchedEffect(reduceMotion, powerSaveMode, cutawayEnabled) {
        controller.updatePreferences(
            reduceMotion = reduceMotion,
            powerSaveMode = powerSaveMode,
            cutaway = cutawayEnabled,
        )
    }

    DisposableEffect(controller) {
        controller.onSnapshotUpdated = { snap -> snapshot = snap }
        controller.onShelfPicked = { id ->
            AppHaptics.tick(haptics)
            selectedId = id
            cameraPreset = null
            activeRoute = controller.selectShelf(id, flyCamera = true)
        }
        controller.onDoubleTapReset = {
            AppHaptics.tick(haptics)
            cameraPreset = ShelfCameraPreset.Isometric
            controller.applyPreset(ShelfCameraPreset.Isometric)
        }
        controller.onUserCameraGesture = {
            if (cameraPreset != null) cameraPreset = null
        }
        controller.onRenderError = { renderUnsupported = true }
        onDispose {
            controller.onSnapshotUpdated = null
            controller.onShelfPicked = null
            controller.onDoubleTapReset = null
            controller.onUserCameraGesture = null
            controller.onRenderError = null
        }
    }

    DisposableEffect(lifecycleOwner, activeTextureView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> activeTextureView[0]?.setPaused(true)
                Lifecycle.Event.ON_RESUME -> activeTextureView[0]?.setPaused(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val options = remember(layout) {
        layout.regions
            .filter { it.kind == PickupShelfKind.Shelf }
            .sortedWith(compareBy<PickupShelfRegion> { it.code.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.code })
            .map { AppSelectOption(it.id, it.name) }
    }
    val kinds = remember(layout) {
        PickupShelfKind.entries.filter { kind -> layout.regions.any { it.kind == kind } }
    }
    val legendColors = mapOf(
        PickupShelfKind.Shelf to lerp(shelfColors.container, shelfColors.border, 0.55f),
        PickupShelfKind.Door to doorColors.foreground,
        PickupShelfKind.Counter to counterColors.foreground,
        PickupShelfKind.Desk to deskColors.foreground,
    )

    val zoomLabel = snapshot?.zoomPercent ?: 100
    val canZoomIn = snapshot?.canZoomIn ?: true
    val canZoomOut = snapshot?.canZoomOut ?: true
    val selectedRegion = remember(parsed, selectedId) { parsed.regionById(selectedId) }
    val showCutawayHint = cutawayEnabled && cameraPreset != ShelfCameraPreset.TopDown

    val overlayStyle = remember(colors, darkTheme, doorColors, counterColors, deskColors) {
        ShelfLabelOverlayStyle(
            pillBg = colors.surface.copy(alpha = if (darkTheme) 0.90f else 0.94f),
            pillText = colors.onSurface,
            pillBorder = colors.outlineVariant,
            selectedBg = colors.primary,
            selectedText = colors.onPrimary,
            selectedBorder = colors.surface,
            doorBg = doorColors.foreground,
            doorText = colors.surface,
            counterBg = counterColors.foreground,
            counterText = colors.surface,
            deskBg = deskColors.foreground,
            deskText = colors.surface,
            leadLine = colors.primary,
            shadow = colors.onSurface.copy(alpha = 0.22f),
        )
    }

    val onResetView = {
        selectedId = null
        activeRoute = controller.selectShelf(null, flyCamera = false)
        cameraPreset = ShelfCameraPreset.Isometric
        controller.applyPreset(ShelfCameraPreset.Isometric)
    }
    val onClearSelection = {
        selectedId = null
        activeRoute = controller.selectShelf(null, flyCamera = false)
        cameraPreset = ShelfCameraPreset.Isometric
        controller.applyPreset(ShelfCameraPreset.Isometric)
    }
    val onSelectShelf: (String) -> Unit = { id ->
        selectedId = id
        cameraPreset = null
        activeRoute = controller.selectShelf(id, flyCamera = true)
    }
    val onSelectPreset: (ShelfCameraPreset?) -> Unit = { preset ->
        if (preset != null) {
            cameraPreset = preset
            controller.applyPreset(preset)
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 顶部精简标题栏：标题与高频「全屏 / 复位」入口，把首屏空间还给 3D 画面
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("货架地图", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${options.size} 个货架 · 3D 沙盘 · ${zoomLabel}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            AppHeaderIconButton(
                icon = Icons.Outlined.CenterFocusStrong,
                contentDescription = "复位 3D 视角",
                onClick = onResetView,
                enabled = !renderUnsupported,
                iconSize = 20.dp,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = Icons.Outlined.OpenInFull,
                contentDescription = "全屏查看 3D 货架地图",
                onClick = { fullscreenOpen = true },
                enabled = !renderUnsupported,
                iconSize = 20.dp,
                iconTint = colors.primary,
                useTopBarIcon = false,
            )
        }

        // 视角快捷切换（立体 / 俯视 / 入口）
        AppSegmentedControl<ShelfCameraPreset?>(
            options = ShelfCameraPreset.entries,
            selected = cameraPreset,
            onSelect = onSelectPreset,
            label = { it?.label.orEmpty() },
            enabled = !renderUnsupported,
            singleLineLabels = true,
        )

        // 3D 写实微缩沙盘视口（拉高至竖屏 4:5 沉浸比例 + 角落悬浮操作胶囊）
        AppInsetPanel {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small),
            ) {
                val mapHeight = (maxWidth * 1.16f).coerceIn(360.dp, 460.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(mapHeight)
                        .clipToBounds()
                        .semantics {
                            contentDescription = "${stationName}3D 写实货架地图"
                            stateDescription = "${zoomLabel}%"
                        },
                ) {
                    if (renderUnsupported) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "当前设备暂不支持 OpenGL ES 3.0 3D 渲染",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    } else if (fullscreenOpen) {
                        // 全屏展开期间仅保留全屏内的单一 TextureView 渲染线程，避免双视图争抢控制器
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "正在全屏浏览 3D 沙盘…",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    } else {
                        Shelf3DViewportCanvas(
                            stationName = stationName,
                            parsed = parsed,
                            sceneData = sceneData,
                            controller = controller,
                            snapshot = snapshot,
                            selectedId = selectedId,
                            overlayStyle = overlayStyle,
                            activeTextureView = activeTextureView,
                            modifier = Modifier.fillMaxSize(),
                        )

                        // 右下角悬浮缩放与智能剖墙胶囊，不挤占顶部空间
                        Shelf3DFloatingToolCapsule(
                            canZoomIn = canZoomIn,
                            canZoomOut = canZoomOut,
                            cutawayEnabled = cutawayEnabled,
                            showCutawayHint = showCutawayHint,
                            onZoomIn = { controller.zoomBy(MapZoomStep) },
                            onZoomOut = { controller.zoomBy(1f / MapZoomStep) },
                            onToggleCutaway = { cutawayEnabled = !cutawayEnabled },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp),
                        )
                    }
                }
            }
        }

        // 选中货架后的室内取件与出库导引卡片
        if (selectedRegion != null) {
            SelectedShelfRouteBanner(
                selectedRegion = selectedRegion,
                activeRoute = activeRoute,
                onClear = onClearSelection,
            )
        }

        // 图例
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            kinds.forEach { kind ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(legendColors.getValue(kind), CircleShape))
                    Text(kind.label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            if (selectedRegion != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(blueColors.foreground, CircleShape))
                    Text("取件路线", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(doorColors.foreground, CircleShape))
                    Text("出库路线", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }

        Text(
            "单指旋转 · 双指缩放平移 · 点货架自动导航 · 右上角可全屏查看",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )

        AppSelectField(
            label = "定位货架",
            value = selectedId,
            options = options,
            onValueChange = onSelectShelf,
            expanded = pickerOpen,
            onExpandedChange = { pickerOpen = it },
            placeholder = "点模型或选择编号",
            icon = Icons.Outlined.Place,
            compact = true,
        )
    }

    if (fullscreenOpen && !renderUnsupported) {
        FullscreenShelfMapDialog(
            stationName = stationName,
            parsed = parsed,
            sceneData = sceneData,
            controller = controller,
            snapshot = snapshot,
            selectedId = selectedId,
            selectedRegion = selectedRegion,
            activeRoute = activeRoute,
            cameraPreset = cameraPreset,
            cutawayEnabled = cutawayEnabled,
            showCutawayHint = showCutawayHint,
            zoomLabel = zoomLabel,
            canZoomIn = canZoomIn,
            canZoomOut = canZoomOut,
            options = options,
            overlayStyle = overlayStyle,
            activeTextureView = activeTextureView,
            onSelectPreset = onSelectPreset,
            onSelectShelf = onSelectShelf,
            onClearSelection = onClearSelection,
            onToggleCutaway = { cutawayEnabled = !cutawayEnabled },
            onResetView = onResetView,
            onDismiss = { fullscreenOpen = false },
        )
    }
}

@Composable
private fun Shelf3DViewportCanvas(
    stationName: String,
    parsed: ParsedShelf3DLayout,
    sceneData: DioramaSceneData3D,
    controller: PickupShelf3DController,
    snapshot: ShelfCameraSnapshot?,
    selectedId: String?,
    overlayStyle: ShelfLabelOverlayStyle,
    activeTextureView: Array<PickupShelf3DTextureView?>,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isSubpixelText = true
        }
    }
    val bgPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val strokePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PickupShelf3DTextureView(ctx, controller).also { view ->
                    activeTextureView[0] = view
                }
            },
            onRelease = { view ->
                view.releaseRenderer()
                if (activeTextureView[0] === view) activeTextureView[0] = null
            },
        )
        Canvas(Modifier.fillMaxSize()) {
            if (snapshot != null &&
                abs(snapshot.widthPx - size.width) <= 2f &&
                abs(snapshot.heightPx - size.height) <= 2f
            ) {
                drawProjectedLabels(
                    stationName = stationName,
                    parsed = parsed,
                    pickables = sceneData.pickables,
                    snapshot = snapshot,
                    selectedId = selectedId,
                    density = density.density,
                    style = overlayStyle,
                    textPaint = textPaint,
                    bgPaint = bgPaint,
                    strokePaint = strokePaint,
                )
            }
        }
    }
}

@Composable
private fun Shelf3DFloatingToolCapsule(
    canZoomIn: Boolean,
    canZoomOut: Boolean,
    cutawayEnabled: Boolean,
    showCutawayHint: Boolean,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onToggleCutaway: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = colors.surface.copy(alpha = 0.90f),
        border = BorderStroke(0.6.dp, colors.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppHeaderIconButton(
                icon = Icons.Outlined.Add,
                contentDescription = "放大 3D 地图",
                onClick = onZoomIn,
                enabled = canZoomIn,
                size = 38.dp,
                iconSize = 18.dp,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = Icons.Outlined.Remove,
                contentDescription = "缩小 3D 地图",
                onClick = onZoomOut,
                enabled = canZoomOut,
                size = 38.dp,
                iconSize = 18.dp,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = if (cutawayEnabled) Icons.Outlined.Layers else Icons.Outlined.LayersClear,
                contentDescription = if (cutawayEnabled) "关闭智能剖墙" else "开启智能剖墙",
                onClick = onToggleCutaway,
                size = 38.dp,
                iconSize = 18.dp,
                iconTint = if (showCutawayHint) colors.primary else colors.onSurfaceVariant,
                useTopBarIcon = false,
            )
        }
    }
}

@Composable
private fun SelectedShelfRouteBanner(
    selectedRegion: ShelfRegion3D,
    activeRoute: ShelfRouteResult?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    AppInsetPanel(modifier = modifier, containerColor = colors.primaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "已定位 ${selectedRegion.region.name}",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onPrimaryContainer,
                )
                val routeText = when {
                    activeRoute != null && activeRoute.toShelfMeters > 0 && activeRoute.toCounterMeters > 0 ->
                        "蓝线从大门约 ${activeRoute.toShelfMeters} 米到达 · 绿线约 ${activeRoute.toCounterMeters} 米至最近出库点"
                    activeRoute != null && activeRoute.toShelfMeters > 0 ->
                        "蓝线从大门步行约 ${activeRoute.toShelfMeters} 米到达"
                    else -> "已高亮标记目标货架位置"
                }
                Text(
                    routeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onPrimaryContainer,
                )
            }
            AppHeaderIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = "取消定位货架",
                onClick = onClear,
                iconSize = 18.dp,
                iconTint = colors.onPrimaryContainer,
                useTopBarIcon = false,
            )
        }
    }
}

@Composable
private fun FullscreenShelfMapDialog(
    stationName: String,
    parsed: ParsedShelf3DLayout,
    sceneData: DioramaSceneData3D,
    controller: PickupShelf3DController,
    snapshot: ShelfCameraSnapshot?,
    selectedId: String?,
    selectedRegion: ShelfRegion3D?,
    activeRoute: ShelfRouteResult?,
    cameraPreset: ShelfCameraPreset?,
    cutawayEnabled: Boolean,
    showCutawayHint: Boolean,
    zoomLabel: Int,
    canZoomIn: Boolean,
    canZoomOut: Boolean,
    options: List<AppSelectOption<String>>,
    overlayStyle: ShelfLabelOverlayStyle,
    activeTextureView: Array<PickupShelf3DTextureView?>,
    onSelectPreset: (ShelfCameraPreset?) -> Unit,
    onSelectShelf: (String) -> Unit,
    onClearSelection: () -> Unit,
    onToggleCutaway: () -> Unit,
    onResetView: () -> Unit,
    onDismiss: () -> Unit,
) {
    var fullscreenPickerOpen by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        val view = LocalView.current
        val dark = isAppInDarkTheme()
        val colors = MaterialTheme.colorScheme
        LaunchedEffect(view, dark) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.setDimAmount(0f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background),
        ) {
            Shelf3DViewportCanvas(
                stationName = stationName,
                parsed = parsed,
                sceneData = sceneData,
                controller = controller,
                snapshot = snapshot,
                selectedId = selectedId,
                overlayStyle = overlayStyle,
                activeTextureView = activeTextureView,
                modifier = Modifier.fillMaxSize(),
            )

            // 顶部悬浮标题胶囊 + 视角切换条
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.surface.copy(alpha = 0.92f),
                    border = BorderStroke(0.6.dp, colors.outlineVariant),
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${stationName} · 3D 沙盘",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface,
                            )
                            Text(
                                "${options.size} 个货架 · 缩放 ${zoomLabel}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        AppHeaderIconButton(
                            icon = Icons.Outlined.CenterFocusStrong,
                            contentDescription = "复位 3D 视角",
                            onClick = onResetView,
                            size = 40.dp,
                            iconSize = 20.dp,
                            useTopBarIcon = false,
                        )
                        AppHeaderIconButton(
                            icon = Icons.Outlined.CloseFullscreen,
                            contentDescription = "退出全屏",
                            onClick = onDismiss,
                            size = 40.dp,
                            iconSize = 20.dp,
                            useTopBarIcon = false,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = colors.surface.copy(alpha = 0.90f),
                    border = BorderStroke(0.6.dp, colors.outlineVariant),
                    shadowElevation = 0.dp,
                ) {
                    Box(Modifier.padding(4.dp)) {
                        AppSegmentedControl<ShelfCameraPreset?>(
                            options = ShelfCameraPreset.entries,
                            selected = cameraPreset,
                            onSelect = onSelectPreset,
                            label = { it?.label.orEmpty() },
                            singleLineLabels = true,
                        )
                    }
                }
            }

            // 右侧悬浮缩放与智能剖墙胶囊
            Shelf3DFloatingToolCapsule(
                canZoomIn = canZoomIn,
                canZoomOut = canZoomOut,
                cutawayEnabled = cutawayEnabled,
                showCutawayHint = showCutawayHint,
                onZoomIn = { controller.zoomBy(MapZoomStep) },
                onZoomOut = { controller.zoomBy(1f / MapZoomStep) },
                onToggleCutaway = onToggleCutaway,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            )

            // 底部悬浮导引与快速定位栏
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selectedRegion != null) {
                    SelectedShelfRouteBanner(
                        selectedRegion = selectedRegion,
                        activeRoute = activeRoute,
                        onClear = onClearSelection,
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.surface.copy(alpha = 0.94f),
                    border = BorderStroke(0.6.dp, colors.outlineVariant),
                    shadowElevation = 0.dp,
                ) {
                    Box(Modifier.padding(12.dp)) {
                        AppSelectField(
                            label = "定位货架",
                            value = selectedId,
                            options = options,
                            onValueChange = onSelectShelf,
                            expanded = fullscreenPickerOpen,
                            onExpandedChange = { fullscreenPickerOpen = it },
                            placeholder = "点模型或选择编号",
                            icon = Icons.Outlined.Place,
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}

private class ShelfLabelOverlayStyle(
    val pillBg: Color,
    val pillText: Color,
    val pillBorder: Color,
    val selectedBg: Color,
    val selectedText: Color,
    val selectedBorder: Color,
    val doorBg: Color,
    val doorText: Color,
    val counterBg: Color,
    val counterText: Color,
    val deskBg: Color,
    val deskText: Color,
    val leadLine: Color,
    val shadow: Color,
)

private data class ProjectedShelfLabel(
    val pickable: ShelfPickable3D,
    val screen: ProjectedPoint,
    val selected: Boolean,
)

private fun DrawScope.drawProjectedLabels(
    stationName: String,
    parsed: ParsedShelf3DLayout,
    pickables: List<ShelfPickable3D>,
    snapshot: ShelfCameraSnapshot,
    selectedId: String?,
    density: Float,
    style: ShelfLabelOverlayStyle,
    textPaint: Paint,
    bgPaint: Paint,
    strokePaint: Paint,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return
    val vp = snapshot.viewProj

    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas

        // 1. 设施标注（大门、扫描出库、前台服务）
        textPaint.textSize = 11f * density
        textPaint.isFakeBoldText = true
        val facilityPadH = 7f * density
        val facilityH = 20f * density
        val facilityRadius = 10f * density
        val rect = RectF()

        for (reg in parsed.regions) {
            if (reg.region.kind == PickupShelfKind.Shelf) continue
            val anchorY = when (reg.region.kind) {
                PickupShelfKind.Door -> 2.66f
                PickupShelfKind.Counter -> 1.76f
                PickupShelfKind.Desk -> 1.56f
                PickupShelfKind.Shelf -> continue
            }
            val pt = projectToScreen(vp, Vec3(reg.wx, anchorY, reg.wz), w, h) ?: continue
            val label = when (reg.region.kind) {
                PickupShelfKind.Door -> "${stationName}大门"
                PickupShelfKind.Counter -> "扫描出库"
                PickupShelfKind.Desk -> "前台服务"
                PickupShelfKind.Shelf -> ""
            }
            val (bg, fg) = when (reg.region.kind) {
                PickupShelfKind.Door -> style.doorBg to style.doorText
                PickupShelfKind.Counter -> style.counterBg to style.counterText
                PickupShelfKind.Desk -> style.deskBg to style.deskText
                PickupShelfKind.Shelf -> style.pillBg to style.pillText
            }
            val tw = textPaint.measureText(label)
            val pw = tw + facilityPadH * 2f
            rect.set(pt.x - pw * 0.5f, pt.y - facilityH * 0.5f, pt.x + pw * 0.5f, pt.y + facilityH * 0.5f)

            bgPaint.color = style.shadow.toArgb()
            native.drawRoundRect(
                rect.left, rect.top + 1.5f * density, rect.right, rect.bottom + 1.5f * density,
                facilityRadius, facilityRadius, bgPaint,
            )
            bgPaint.color = bg.toArgb()
            native.drawRoundRect(rect, facilityRadius, facilityRadius, bgPaint)
            textPaint.color = fg.toArgb()
            native.drawText(label, pt.x, pt.y - (textPaint.ascent() + textPaint.descent()) * 0.5f, textPaint)
        }

        // 2. 货架编号标牌（选中置顶 + 距离排序 + 按缩放自适应防重叠碰撞剔除）
        val projected = ArrayList<ProjectedShelfLabel>(pickables.size)
        for (pk in pickables) {
            val pt = projectToScreen(vp, pk.labelAnchor, w, h) ?: continue
            projected.add(ProjectedShelfLabel(pk, pt, pk.region.region.id == selectedId))
        }
        projected.sortWith(compareByDescending<ProjectedShelfLabel> { it.selected }.thenBy { it.screen.depth })

        val occupied = ArrayList<RectF>(projected.size)
        val zoomedIn = snapshot.zoomPercent >= 135
        val densityPad = when {
            zoomedIn -> 1.5f * density
            pickables.size > 40 -> 3.5f * density
            else -> 2.2f * density
        }

        for (item in projected) {
            val isSel = item.selected
            val text = if (isSel) item.pickable.region.region.name else item.pickable.region.region.code
            if (text.isEmpty()) continue

            textPaint.textSize = (if (isSel) 12.5f else if (item.screen.depth < 16f || zoomedIn) 11f else 10f) * density
            textPaint.isFakeBoldText = isSel
            val tw = textPaint.measureText(text)
            val pw = max((if (isSel) 56f else 22f) * density, tw + (if (isSel) 18f else 10f) * density)
            val ph = (if (isSel) 25f else 18f) * density
            val bx = item.screen.x - pw * 0.5f
            val by = item.screen.y - ph * 0.5f - (if (isSel) 18f * density else 0f)

            if (!isSel) {
                var overlaps = false
                for (o in occupied) {
                    if (bx < o.right + densityPad && bx + pw + densityPad > o.left &&
                        by < o.bottom + densityPad && by + ph + densityPad > o.top
                    ) {
                        overlaps = true
                        break
                    }
                }
                if (overlaps) continue
            }
            val box = RectF(bx, by, bx + pw, by + ph)
            occupied.add(box)

            if (isSel) {
                strokePaint.color = style.leadLine.toArgb()
                strokePaint.strokeWidth = 1.8f * density
                native.drawLine(item.screen.x, item.screen.y + 3f * density, item.screen.x, box.bottom, strokePaint)
                bgPaint.color = style.leadLine.toArgb()
                native.drawCircle(item.screen.x, item.screen.y + 3f * density, 3f * density, bgPaint)
            }

            val alphaMul = if (selectedId != null && !isSel) 0.64f else 1f
            val radius = ph * 0.5f
            bgPaint.color = style.shadow.copy(alpha = style.shadow.alpha * alphaMul).toArgb()
            native.drawRoundRect(
                box.left, box.top + 1.2f * density, box.right, box.bottom + 1.2f * density,
                radius, radius, bgPaint,
            )

            val fillColor = (if (isSel) style.selectedBg else style.pillBg).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }
            val borderColor = (if (isSel) style.selectedBorder else style.pillBorder).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }
            val inkColor = (if (isSel) style.selectedText else style.pillText).let {
                if (alphaMul < 1f) it.copy(alpha = it.alpha * alphaMul) else it
            }

            bgPaint.color = fillColor.toArgb()
            native.drawRoundRect(box, radius, radius, bgPaint)
            strokePaint.color = borderColor.toArgb()
            strokePaint.strokeWidth = (if (isSel) 1.4f else 0.9f) * density
            native.drawRoundRect(box, radius, radius, strokePaint)

            textPaint.color = inkColor.toArgb()
            native.drawText(
                text,
                box.centerX(),
                box.centerY() - (textPaint.ascent() + textPaint.descent()) * 0.5f,
                textPaint,
            )
        }
    }
}
