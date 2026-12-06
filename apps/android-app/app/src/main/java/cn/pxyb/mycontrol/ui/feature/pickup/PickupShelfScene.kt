package cn.pxyb.mycontrol.ui.feature.pickup

import android.graphics.Paint
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.roundToInt

private const val MapSkew = 0.25f
private const val MapTilt = -0.105f
private const val MapPitch = 0.86f
private const val RackTop = 0.90f

internal class PickupShelfPalette(
    val colors: ColorScheme,
    val fills: Map<PickupShelfKind, Color>,
    val inks: Map<PickupShelfKind, Color>,
    val cardboard: List<Color>,
)

internal class PickupShelfScene(layout: PickupShelfLayout) {
    private val perimeter = layout.walls.first().map { project(it.y, it.x) }
    private val floor = perimeter.toMapPath()
    private val floorBase = perimeter.map { it + Offset(0f, 0.26f) }.toMapPath()
    private val floorShadow = perimeter.map { it + Offset(0.18f, 0.48f) }.toMapPath()
    val bounds = Rect(
        left = perimeter.minOf { it.x } - 0.12f,
        top = perimeter.minOf { it.y } - 1.28f,
        right = perimeter.maxOf { it.x } + 0.2f,
        bottom = perimeter.maxOf { it.y } + 2.05f,
    )
    private val tiles = Path().apply {
        for (row in 0..layout.rows step 2) {
            join(project(row.toFloat(), 0f), project(row.toFloat(), layout.columns.toFloat()))
        }
        for (column in 0..layout.columns step 2) {
            join(project(0f, column.toFloat()), project(layout.rows.toFloat(), column.toFloat()))
        }
    }
    // 近侧墙留作矮边，远侧才升起墙面。保持原始折线的大门缺口。
    private val walls = layout.walls.flatMap { wall ->
        wall.zipWithNext { from, to ->
            val start = project(from.y, from.x)
            val end = project(to.y, to.x)
            val lift = Offset(0f, if (to.x > from.x || to.y > from.y) 0.62f else 0f)
            ShelfMapWall(
                face = if (lift.y == 0f) null else listOf(start, end, end - lift, start - lift).toMapPath(),
                start = start - lift,
                end = end - lift,
            )
        }
    }
    private val shapes = layout.regions.map(::ShelfMapShape).sortedBy { it.depth }
    private val entrance = layout.regions.firstOrNull { it.kind == PickupShelfKind.Door }?.let { door ->
        project(door.maxRow.toFloat(), (door.minColumn + door.maxColumn) / 2f)
    }
    private val entranceArrow = entrance?.let { point ->
        listOf(point + Offset(-0.23f, 0.69f), point + Offset(0f, 0.43f), point + Offset(0.23f, 0.69f))
            .toMapPath(close = false)
    }

    fun shelfAt(point: Offset): String? = shapes.lastOrNull { it.containsShelf(point) }?.region?.id

    fun shelfCenter(id: String): Offset = shapes.first { it.region.id == id }.center

    fun DrawScope.draw(
        paint: Paint,
        palette: PickupShelfPalette,
        visible: Rect,
        labelSize: Float,
        selected: String?,
        parcelDetail: Float,
    ) {
        val colors = palette.colors
        drawPath(floorShadow, colors.onSurface.copy(alpha = 0.11f))
        drawPath(floorBase, colors.surfaceContainerHighest)
        drawPath(
            floor,
            Brush.linearGradient(
                listOf(lerp(colors.surface, colors.surfaceContainerHigh, 0.64f), colors.surface),
                start = bounds.topLeft,
                end = bounds.bottomRight,
            ),
        )
        clipPath(floor) {
            drawPath(tiles, colors.outlineVariant.copy(alpha = 0.64f), style = Stroke(0.043f))
        }
        walls.forEach { wall ->
            wall.face?.let { drawPath(it, colors.surfaceContainerHighest) }
            drawLine(colors.outline.copy(alpha = 0.77f), wall.start, wall.end, 0.09f, StrokeCap.Round)
        }
        for (shape in shapes) {
            if (!visible.overlaps(shape.bounds)) continue
            val kind = shape.region.kind
            val active = shape.region.id == selected
            val fill = palette.fills.getValue(kind)
            if (shape.rack == null) {
                drawSolid(shape.block, fill, colors.onSurface)
            } else {
                val frame = if (active) lerp(fill, colors.primary, 0.78f) else lerp(fill, colors.outline, 0.40f)
                if (active) {
                    drawPath(shape.block.top, colors.primary.copy(alpha = 0.18f))
                    drawPath(shape.block.top, colors.primary, style = Stroke(0.07f, join = StrokeJoin.Round))
                } else {
                    drawPath(shape.shadow, colors.onSurface.copy(alpha = 0.11f))
                }
                drawRack(shape.rack, frame, palette, parcelDetail)
                val numberPlate = if (active) colors.primary else lerp(fill, colors.surface, 0.68f)
                drawPath(shape.rack.numberPlate, numberPlate)
            }
            val label = shape.region.code.ifEmpty { kind.marker }
            if (label.isNotEmpty()) {
                val ink = if (active) colors.onPrimary else palette.inks.getValue(kind)
                drawMapText(paint, label, shape.center, labelSize, shape.angle, ink, shape.labelWidth)
            }
        }
        entrance?.let { entry ->
            val ink = palette.inks.getValue(PickupShelfKind.Door)
            entranceArrow?.let { drawPath(it, ink, style = Stroke(0.11f, cap = StrokeCap.Round)) }
            drawMapText(paint, "大门", entry + Offset(0f, 1.43f), labelSize, angle = 0f, color = ink)
        }
    }
}

private data class ShelfMapWall(val face: Path?, val start: Offset, val end: Offset)

private class ShelfMapShape(val region: PickupShelfRegion) {
    private val foot = ShelfFootprint(
        region.minRow + 0.10f, region.maxRow - 0.10f,
        region.minColumn + 0.10f, region.maxColumn - 0.10f,
    )
    val rack = if (region.kind == PickupShelfKind.Shelf) ShelfRack(foot, region.code) else null
    private val height = when (region.kind) {
        PickupShelfKind.Shelf -> RackTop
        PickupShelfKind.Door -> 0f
        else -> 0.50f
    }
    val block = ShelfSolid(foot, 0f, if (rack != null) 0f else height)
    val shadow = foot.corners(0f).map { it + Offset(0.08f, 0.09f) }.toMapPath()
    val center = project((foot.rowStart + foot.rowEnd) / 2, (foot.colStart + foot.colEnd) / 2, height)
    val depth = (foot.rowEnd + foot.rowStart - MapSkew * (foot.colStart + foot.colEnd)) / 2
    val angle = Math.toDegrees(
        if (foot.alongRows) atan2(-MapPitch, MapSkew).toDouble() else atan2(MapTilt, 1f).toDouble(),
    ).toFloat()
    val labelWidth = (rack?.numberPlateLength ?: foot.length) * if (foot.alongRows) MapPitch else 1f
    val bounds = (foot.corners(height + 0.30f) + foot.corners(0f)).let { points ->
        Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x } + 0.09f, points.maxOf { it.y } + 0.10f)
    }

    fun containsShelf(point: Offset): Boolean {
        if (rack == null || !bounds.contains(point)) return false
        // 沿投影射线反求可命中的高度区间，立柱和侧面都可点选。
        val slope = MapPitch + MapTilt * MapSkew
        val row = (point.y - MapTilt * point.x) / slope
        val column = point.x + MapSkew * row
        val firstLift = maxOf(0f, (foot.rowStart - row) * slope, (foot.colStart - column) * slope / MapSkew)
        val lastLift = minOf(rack.highest, (foot.rowEnd - row) * slope, (foot.colEnd - column) * slope / MapSkew)
        return firstLift <= lastLift
    }
}

private class ShelfRack(foot: ShelfFootprint, code: String) {
    private val postWidth = 0.095f / foot.length
    val numberPlateLength = (0.58f + code.length * 0.40f).coerceAtMost(foot.length - 0.07f)
    private val plateFraction = numberPlateLength / foot.length
    val numberPlate = foot.section(0.5f - plateFraction / 2, 0.5f + plateFraction / 2, 0.07f, 0.93f)
        .corners(RackTop + 0.012f).toMapPath()
    private val posts = listOf(
        foot.section(0f, postWidth, 0f, 0.11f),
        foot.section(0f, postWidth, 0.89f, 1f),
        foot.section(1f - postWidth, 1f, 0f, 0.11f),
        foot.section(1f - postWidth, 1f, 0.89f, 1f),
    ).map { ShelfSolid(it, 0f, RackTop) }
    private val rearPostIndex = if (foot.alongRows) 1 else 2
    val rearPost = posts[rearPostIndex]
    val frontPosts = posts.filterIndexed { index, _ -> index != rearPostIndex }
    val levels = listOf(0.16f, 0.51f, RackTop).mapIndexed { row, height ->
        val slots = if (row == 2) {
            // 顶层中间保留编号牌，两端有空间才放纸箱。
            val available = (1f - plateFraction) / 2
            if (available * foot.length >= 0.34f) listOf(0.02f to available - 0.025f, 1f - available + 0.025f to 0.98f)
            else emptyList()
        } else {
            val count = foot.length.roundToInt().coerceIn(1, 3)
            List(count) { i -> (i / count.toFloat()) to ((i + 1) / count.toFloat()) }
        }
        val parcels = slots.mapIndexed { index, (start, end) ->
            // 纸箱只用于刻画货架材质，位置由编号稳定派生。
            val style = (code.hashCode() + 11 * row + 7 * index).mod(9)
            val margin = (end - start) * 0.11f
            val parcel = foot.section(start + margin, end - margin, 0.14f + (style % 2) * 0.10f, 0.84f)
            val top = height + 0.16f + (style % 3) * 0.045f
            ShelfParcel(
                solid = ShelfSolid(parcel, height, top),
                tape = parcel.section(0.42f, 0.55f, 0f, 1f).corners(top + 0.004f).toMapPath(),
                colorIndex = style / 3,
            )
        }
        ShelfLevel(ShelfSolid(foot, height - 0.078f, height), parcels)
    }
    val highest = RackTop + if (levels.last().parcels.isEmpty()) 0.012f else 0.25f
}

private data class ShelfLevel(val board: ShelfSolid, val parcels: List<ShelfParcel>)

private data class ShelfParcel(val solid: ShelfSolid, val tape: Path, val colorIndex: Int)

private data class ShelfFootprint(val rowStart: Float, val rowEnd: Float, val colStart: Float, val colEnd: Float) {
    val alongRows = rowEnd - rowStart > colEnd - colStart + 0.001f
    val length = maxOf(rowEnd - rowStart, colEnd - colStart)

    fun corners(height: Float) = listOf(
        project(rowStart, colStart, height),
        project(rowStart, colEnd, height),
        project(rowEnd, colEnd, height),
        project(rowEnd, colStart, height),
    )

    fun section(start: Float, end: Float, acrossStart: Float, acrossEnd: Float): ShelfFootprint {
        val (r0, r1, c0, c1) = if (alongRows) {
            listOf(start, end, acrossStart, acrossEnd)
        } else {
            listOf(acrossStart, acrossEnd, start, end)
        }
        return ShelfFootprint(
            rowStart + (rowEnd - rowStart) * r0,
            rowStart + (rowEnd - rowStart) * r1,
            colStart + (colEnd - colStart) * c0,
            colStart + (colEnd - colStart) * c1,
        )
    }
}

private class ShelfSolid(foot: ShelfFootprint, bottom: Float, height: Float) {
    private val corners = foot.corners(height)
    private val drop = Offset(0f, height - bottom)
    val top = corners.toMapPath()
    val left = if (height > bottom) face(corners[0], corners[3]) else null
    val front = if (height > bottom) face(corners[3], corners[2]) else null

    private fun face(a: Offset, b: Offset) = listOf(a, b, b + drop, a + drop).toMapPath()
}

private fun DrawScope.drawRack(rack: ShelfRack, frame: Color, palette: PickupShelfPalette, detail: Float) {
    val colors = palette.colors
    drawSolid(rack.rearPost, frame, colors.onSurface)
    for (level in rack.levels) {
        drawSolid(level.board, lerp(frame, colors.surface, 0.20f), colors.onSurface)
        for (parcel in level.parcels) {
            val cardboard = palette.cardboard[parcel.colorIndex]
            drawSolid(parcel.solid, cardboard, colors.onSurface, detail)
            if (detail > 0.45f) {
                drawPath(parcel.tape, lerp(cardboard, colors.surface, 0.51f), alpha = detail)
            }
        }
    }
    rack.frontPosts.forEach { drawSolid(it, frame, colors.onSurface) }
}

private fun DrawScope.drawSolid(solid: ShelfSolid, fill: Color, shade: Color, alpha: Float = 1f) {
    solid.left?.let { drawPath(it, lerp(fill, shade, 0.37f), alpha = alpha) }
    solid.front?.let { drawPath(it, lerp(fill, shade, 0.19f), alpha = alpha) }
    drawPath(solid.top, fill, alpha = alpha)
}

private fun project(row: Float, column: Float, height: Float = 0f): Offset =
    Offset(column - MapSkew * row, MapPitch * row + MapTilt * column - height)

private fun Path.join(from: Offset, to: Offset) {
    moveTo(from.x, from.y)
    lineTo(to.x, to.y)
}

private fun List<Offset>.toMapPath(close: Boolean = true): Path = Path().also { path ->
    path.moveTo(first().x, first().y)
    for (index in 1 until size) path.lineTo(this[index].x, this[index].y)
    if (close) path.close()
}

private fun DrawScope.drawMapText(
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
