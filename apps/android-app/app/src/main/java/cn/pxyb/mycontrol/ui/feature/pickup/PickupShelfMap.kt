package cn.pxyb.mycontrol.ui.feature.pickup

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MapSkew = 0.18f
private const val MapTilt = 0.036f
private const val MapPitch = 0.86f
private const val MapMaxZoom = 4f
private const val MapZoomStep = 1.35f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PickupShelfMap(
    stationName: String,
    layout: PickupShelfLayout?,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    if (layout == null) {
        AppInsetPanel(modifier) {
            Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (loading) "正在读取货架地图…" else "暂无货架地图",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val scene = remember(layout) { ShelfMapScene(layout) }
    val options = remember(layout) {
        layout.regions
            .filter { it.kind == PickupShelfKind.Shelf }
            .sortedWith(compareBy<PickupShelfRegion> { it.code.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.code })
            .map { AppSelectOption(it.id, it.name) }
    }
    val kinds = remember(layout) { PickupShelfKind.entries.filter { kind -> layout.regions.any { it.kind == kind } } }
    val colors = MaterialTheme.colorScheme
    val doorColors = ColorTokens.Green
    val counterColors = ColorTokens.Amber
    val deskColors = ColorTokens.Purple
    val shelfColors = ColorTokens.Sky
    val fills = mapOf(
        PickupShelfKind.Shelf to lerp(shelfColors.container, shelfColors.border, 0.42f),
        PickupShelfKind.Door to doorColors.border,
        PickupShelfKind.Counter to counterColors.border,
        PickupShelfKind.Desk to deskColors.border,
    )
    val labelColors = mapOf(
        PickupShelfKind.Shelf to colors.onSurface,
        PickupShelfKind.Door to doorColors.foreground,
        PickupShelfKind.Counter to counterColors.foreground,
        PickupShelfKind.Desk to deskColors.foreground,
    )
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var camera by remember { mutableStateOf(ShelfMapCamera()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }
    val zoomLabel by remember { derivedStateOf { (camera.zoom * 100f).roundToInt() } }
    val zoomed by remember { derivedStateOf { camera.zoom > 1f } }
    val canZoomIn by remember { derivedStateOf { camera.zoom < MapMaxZoom } }
    val gutter = with(LocalDensity.current) { 12.dp.toPx() }
    val center = Offset(viewport.width / 2f, viewport.height / 2f)
    val fit = minOf(
        (viewport.width - 2f * gutter) / scene.bounds.width,
        (viewport.height - 2f * gutter) / scene.bounds.height,
    ).coerceAtLeast(0.01f)

    fun moveCamera(zoom: Float, pan: Offset) {
        val contentScale = zoom * fit
        val limitX = ((scene.bounds.width * contentScale - viewport.width) / 2f).coerceAtLeast(0f)
        val limitY = ((scene.bounds.height * contentScale - viewport.height) / 2f).coerceAtLeast(0f)
        camera = ShelfMapCamera(zoom, Offset(pan.x.coerceIn(-limitX, limitX), pan.y.coerceIn(-limitY, limitY)))
    }

    fun zoomAt(factor: Float, centroid: Offset = Offset.Unspecified, delta: Offset = Offset.Zero) {
        val previous = camera
        val target = (previous.zoom * factor).coerceIn(1f, MapMaxZoom)
        val pivot = if (centroid.isSpecified) centroid - center else Offset.Zero
        val pan = pivot - (pivot - previous.pan) * (target / previous.zoom) + delta
        moveCamera(target, pan)
    }

    val gestureState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        zoomAt(zoomChange, centroid, panChange)
    }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            isLinearText = true
            isSubpixelText = true
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("货架地图", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${options.size} 个货架 · ${zoomLabel}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            AppHeaderIconButton(
                Icons.Outlined.Remove, "缩小地图", onClick = { zoomAt(1f / MapZoomStep) },
                enabled = zoomed, iconSize = 20.dp, useTopBarIcon = false,
            )
            AppHeaderIconButton(
                Icons.Outlined.Add, "放大地图", onClick = { zoomAt(MapZoomStep) },
                enabled = canZoomIn, iconSize = 20.dp, useTopBarIcon = false,
            )
            AppHeaderIconButton(
                Icons.Outlined.CenterFocusStrong, "复位地图", onClick = { camera = ShelfMapCamera() },
                enabled = zoomed, iconSize = 20.dp, useTopBarIcon = false,
            )
        }
        AppInsetPanel {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth()
                        .height(maxWidth.coerceIn(230.dp, 352.dp))
                        .clipToBounds()
                        .onSizeChanged {
                            viewport = it
                            camera = ShelfMapCamera()
                        }
                        .semantics {
                            contentDescription = "${stationName}立体货架地图"
                            stateDescription = "${zoomLabel}%"
                        }
                        .transformable(
                            gestureState,
                            canPan = { delta ->
                                val scale = camera.zoom * fit
                                if (abs(delta.x) > abs(delta.y)) scene.bounds.width * scale > viewport.width
                                else scene.bounds.height * scale > viewport.height
                            },
                            lockRotationOnZoomPan = true,
                        )
                        .pointerInput(scene, center, fit) {
                            detectTapGestures { point ->
                                val view = camera
                                val projected = (point - center - view.pan) / (fit * view.zoom) + scene.bounds.center
                                selected = scene.regions.lastOrNull { it.containsShelf(projected) }?.region?.id ?: selected
                            }
                        },
                ) {
                    val view = camera
                    val magnification = fit * view.zoom
                    val translation = center + view.pan - scene.bounds.center * magnification
                    val labelSize = (10.dp.toPx() / fit).coerceIn(0.62f, 1.06f)
                    withTransform({
                        translate(translation.x, translation.y)
                        scale(magnification, magnification, Offset.Zero)
                    }) {
                        drawPath(scene.floorShadow, colors.onSurface.copy(alpha = 0.09f))
                        drawPath(scene.floorBase, colors.surfaceContainerHighest)
                        drawPath(scene.floor, colors.surface)
                        clipPath(scene.floor) {
                            drawPoints(scene.grid, PointMode.Points, colors.outlineVariant, 0.09f, StrokeCap.Round)
                        }
                        scene.walls.forEach { wall ->
                            drawPath(wall, colors.outline, style = Stroke(0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        for (shape in scene.regions) {
                            val kind = shape.region.kind
                            val active = shape.region.id == selected
                            val fill = if (active) colors.primary else fills.getValue(kind)
                            val ink = if (active) colors.onPrimary else labelColors.getValue(kind)
                            drawPath(shape.side, lerp(fill, colors.onSurface, 0.22f))
                            drawPath(shape.end, lerp(fill, colors.onSurface, 0.12f))
                            drawPath(shape.top, fill)
                            val label = shape.region.code.ifEmpty { kind.marker }
                            if (label.isNotEmpty()) {
                                drawShelfText(textPaint, label, shape.center, labelSize, shape.angle, ink, shape.labelWidth)
                            }
                        }
                        scene.entrance?.let { entry ->
                            drawPath(scene.entranceArrow, doorColors.foreground, style = Stroke(0.10f, cap = StrokeCap.Round))
                            drawShelfText(
                                textPaint, "大门", entry + Offset(0f, 1.32f), labelSize,
                                angle = 0f, color = doorColors.foreground,
                            )
                        }
                    }
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            kinds.forEach { kind ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(fills.getValue(kind), CircleShape))
                    Text(kind.label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
        Text(
            "双指缩放，放大后拖动查看",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        AppSelectField(
            label = "定位货架",
            value = selected,
            options = options,
            onValueChange = { id ->
                selected = id
                val shelf = scene.regions.first { it.region.id == id }
                val zoom = maxOf(2f, camera.zoom)
                moveCamera(zoom, (scene.bounds.center - shelf.center) * (fit * zoom))
            },
            expanded = pickerOpen,
            onExpandedChange = { pickerOpen = it },
            placeholder = "点地图或选择编号",
            icon = Icons.Outlined.Place,
            compact = true,
        )
    }
}

private data class ShelfMapCamera(val zoom: Float = 1f, val pan: Offset = Offset.Zero)

private class ShelfMapScene(layout: PickupShelfLayout) {
    private val perimeter = layout.walls.first().map { project(it.y, it.x) }
    val floor = perimeter.toMapPath()
    val floorBase = perimeter.map { it + Offset(0f, 0.24f) }.toMapPath()
    val floorShadow = perimeter.map { it + Offset(0.15f, 0.45f) }.toMapPath()
    val bounds = Rect(
        left = perimeter.minOf { it.x },
        top = perimeter.minOf { it.y } - 0.5f,
        right = perimeter.maxOf { it.x } + 0.15f,
        bottom = perimeter.maxOf { it.y } + 1.9f,
    )
    val grid = buildList {
        for (row in 0..layout.rows) {
            for (column in 0..layout.columns) add(project(row.toFloat(), column.toFloat()))
        }
    }
    // 墙线为开放折线，首尾之间留给大门。
    val walls = layout.walls.map { wall -> wall.map { project(it.y, it.x) }.toMapPath(close = false) }
    val regions = layout.regions
        .sortedWith(compareBy<PickupShelfRegion> { it.maxRow }.thenBy { it.minColumn })
        .map(::ShelfMapShape)
    val entrance = layout.regions.firstOrNull { it.kind == PickupShelfKind.Door }?.let { door ->
        project(door.maxRow.toFloat(), (door.minColumn + door.maxColumn) / 2f)
    }
    val entranceArrow = entrance?.let { point ->
        listOf(point + Offset(-0.22f, 0.65f), point + Offset(0f, 0.42f), point + Offset(0.22f, 0.65f))
            .toMapPath(close = false)
    } ?: Path()
}

private class ShelfMapShape(val region: PickupShelfRegion) {
    private val lift = if (region.kind == PickupShelfKind.Door) 0f else 0.38f
    private val inset = 0.08f
    private val corners = listOf(
        project(region.minRow + inset, region.minColumn + inset, lift),
        project(region.minRow + inset, region.maxColumn - inset, lift),
        project(region.maxRow - inset, region.maxColumn - inset, lift),
        project(region.maxRow - inset, region.minColumn + inset, lift),
    )
    private val tall = region.maxRow - region.minRow > region.maxColumn - region.minColumn
    val angle = if (tall) -78f else 2f
    val labelWidth = if (tall) (region.maxRow - region.minRow - 2f * inset) * MapPitch
        else region.maxColumn - region.minColumn - 2f * inset
    val center = (corners[0] + corners[2]) / 2f
    val top = corners.toMapPath()
    val side = face(corners[0], corners[3])
    val end = face(corners[3], corners[2])

    private fun face(a: Offset, b: Offset): Path {
        val depth = Offset(0f, lift)
        return listOf(a, b, b + depth, a + depth).toMapPath()
    }

    fun containsShelf(point: Offset): Boolean {
        if (region.kind != PickupShelfKind.Shelf) return false
        val row = (point.y + lift - MapTilt * point.x) / (MapPitch + MapTilt * MapSkew)
        val column = point.x + MapSkew * row
        return row >= region.minRow && row < region.maxRow && column >= region.minColumn && column < region.maxColumn
    }
}

private fun project(row: Float, column: Float, lift: Float = 0f): Offset =
    Offset(column - MapSkew * row, MapPitch * row + MapTilt * column - lift)

private fun List<Offset>.toMapPath(close: Boolean = true): Path = Path().also { path ->
    path.moveTo(first().x, first().y)
    for (index in 1 until size) path.lineTo(this[index].x, this[index].y)
    if (close) path.close()
}

private fun DrawScope.drawShelfText(
    paint: Paint,
    text: String,
    position: Offset,
    textSize: Float,
    angle: Float,
    color: Color,
    maxWidth: Float = Float.POSITIVE_INFINITY,
) {
    drawIntoCanvas { canvas ->
        paint.textSize = textSize
        paint.textScaleX = 1f
        paint.textScaleX = (maxWidth / paint.measureText(text)).coerceAtMost(1f)
        paint.color = color.toArgb()
        val native = canvas.nativeCanvas
        val checkpoint = native.save()
        native.rotate(angle, position.x, position.y)
        native.drawText(text, position.x, position.y - (paint.ascent() + paint.descent()) / 2f, paint)
        native.restoreToCount(checkpoint)
    }
}
