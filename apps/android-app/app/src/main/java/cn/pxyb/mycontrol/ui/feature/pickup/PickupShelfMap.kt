package cn.pxyb.mycontrol.ui.feature.pickup

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.PowerManager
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LayersClear
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
            Box(Modifier.fillMaxWidth().height(276.dp), contentAlignment = Alignment.Center) {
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
    var renderUnsupported by remember(parsed) { mutableStateOf(false) }
    var textureViewRef by remember { mutableStateOf<PickupShelf3DTextureView?>(null) }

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

    DisposableEffect(lifecycleOwner, textureViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> textureViewRef?.setPaused(true)
                Lifecycle.Event.ON_RESUME -> textureViewRef?.setPaused(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            textureViewRef?.releaseRenderer()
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

    val density = LocalDensity.current
    val overlayStyle = remember(colors, darkTheme, doorColors, counterColors, deskColors) {
        ShelfLabelOverlayStyle(
            pillBg = colors.surface.copy(alpha = if (darkTheme) 0.90f else 0.93f),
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
            shadow = colors.onSurface.copy(alpha = 0.20f),
        )
    }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isSubpixelText = true
        }
    }
    val bgPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val strokePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                icon = Icons.Outlined.Remove,
                contentDescription = "缩小 3D 地图",
                onClick = { controller.zoomBy(1f / MapZoomStep) },
                enabled = canZoomOut && !renderUnsupported,
                iconSize = 20.dp,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = Icons.Outlined.Add,
                contentDescription = "放大 3D 地图",
                onClick = { controller.zoomBy(MapZoomStep) },
                enabled = canZoomIn && !renderUnsupported,
                iconSize = 20.dp,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = if (cutawayEnabled) Icons.Outlined.Layers else Icons.Outlined.LayersClear,
                contentDescription = if (cutawayEnabled) "关闭智能剖墙" else "开启智能剖墙",
                onClick = { cutawayEnabled = !cutawayEnabled },
                enabled = !renderUnsupported,
                iconSize = 20.dp,
                iconTint = if (showCutawayHint) colors.primary else colors.onSurfaceVariant,
                useTopBarIcon = false,
            )
            AppHeaderIconButton(
                icon = Icons.Outlined.CenterFocusStrong,
                contentDescription = "复位 3D 视角",
                onClick = {
                    selectedId = null
                    activeRoute = controller.selectShelf(null, flyCamera = false)
                    cameraPreset = ShelfCameraPreset.Isometric
                    controller.applyPreset(ShelfCameraPreset.Isometric)
                },
                enabled = !renderUnsupported,
                iconSize = 20.dp,
                useTopBarIcon = false,
            )
        }

        // 视角快捷切换（立体 / 俯视 / 入口）
        AppSegmentedControl<ShelfCameraPreset?>(
            options = ShelfCameraPreset.entries,
            selected = cameraPreset,
            onSelect = { preset ->
                if (preset != null) {
                    cameraPreset = preset
                    controller.applyPreset(preset)
                }
            },
            label = { it?.label.orEmpty() },
            enabled = !renderUnsupported,
            singleLineLabels = true,
        )

        // 3D 写实微缩沙盘视口
        AppInsetPanel {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small),
            ) {
                val mapHeight = maxWidth.coerceIn(276.dp, 384.dp)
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
                    } else {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                PickupShelf3DTextureView(ctx, controller).also { view ->
                                    textureViewRef = view
                                }
                            },
                            onRelease = { view ->
                                view.releaseRenderer()
                                if (textureViewRef === view) textureViewRef = null
                            },
                        )
                        // 同步投影的高清 2D 标牌叠加层（大门/出库点/前台/防重叠货架编号牌）
                        val snap = snapshot
                        Canvas(Modifier.fillMaxSize()) {
                            if (snap != null) {
                                drawProjectedLabels(
                                    stationName = stationName,
                                    parsed = parsed,
                                    pickables = sceneData.pickables,
                                    snapshot = snap,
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
            }
        }

        // 选中货架后的室内取件与出库导引卡片
        if (selectedRegion != null) {
            AppInsetPanel(containerColor = colors.primaryContainer) {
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
                        val route = activeRoute
                        val routeText = when {
                            route != null && route.toShelfMeters > 0 && route.toCounterMeters > 0 ->
                                "蓝线从大门约 ${route.toShelfMeters} 米到达 · 绿线约 ${route.toCounterMeters} 米至最近出库点"
                            route != null && route.toShelfMeters > 0 ->
                                "蓝线从大门步行约 ${route.toShelfMeters} 米到达"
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
                        onClick = {
                            selectedId = null
                            activeRoute = controller.selectShelf(null, flyCamera = false)
                            cameraPreset = ShelfCameraPreset.Isometric
                            controller.applyPreset(ShelfCameraPreset.Isometric)
                        },
                        iconSize = 18.dp,
                        iconTint = colors.onPrimaryContainer,
                        useTopBarIcon = false,
                    )
                }
            }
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
            "单指拖拽旋转，双指缩放平移，点击货架自动导航，双击复位",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )

        AppSelectField(
            label = "定位货架",
            value = selectedId,
            options = options,
            onValueChange = { id ->
                selectedId = id
                cameraPreset = null
                activeRoute = controller.selectShelf(id, flyCamera = true)
            },
            expanded = pickerOpen,
            onExpandedChange = { pickerOpen = it },
            placeholder = "点模型或选择编号",
            icon = Icons.Outlined.Place,
            compact = true,
        )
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
                PickupShelfKind.Door -> 2.58f
                PickupShelfKind.Counter -> 1.72f
                PickupShelfKind.Desk -> 1.52f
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

        // 2. 货架编号标牌（选中置顶 + 距离排序 + 防重叠碰撞剔除，保证多多 76 架依然清爽易读）
        val projected = ArrayList<ProjectedShelfLabel>(pickables.size)
        for (pk in pickables) {
            val pt = projectToScreen(vp, pk.labelAnchor, w, h) ?: continue
            projected.add(ProjectedShelfLabel(pk, pt, pk.region.region.id == selectedId))
        }
        projected.sortWith(compareByDescending<ProjectedShelfLabel> { it.selected }.thenBy { it.screen.depth })

        val occupied = ArrayList<RectF>(projected.size)
        val densityPad = (if (pickables.size > 40) 3f else 2f) * density

        for (item in projected) {
            val isSel = item.selected
            val text = if (isSel) item.pickable.region.region.name else item.pickable.region.region.code
            if (text.isEmpty()) continue

            textPaint.textSize = (if (isSel) 12f else if (item.screen.depth < 18f) 11f else 10f) * density
            textPaint.isFakeBoldText = isSel
            val tw = textPaint.measureText(text)
            val pw = max((if (isSel) 54f else 22f) * density, tw + (if (isSel) 18f else 10f) * density)
            val ph = (if (isSel) 24f else 18f) * density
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

            val alphaMul = if (selectedId != null && !isSel) 0.66f else 1f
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
