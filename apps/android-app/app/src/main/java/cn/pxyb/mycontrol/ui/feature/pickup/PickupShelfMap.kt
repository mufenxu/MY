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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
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

    val scene = remember(layout) { PickupShelfScene(layout) }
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
    val orange = ColorTokens.Orange
    val palette = PickupShelfPalette(
        colors = colors,
        fills = fills,
        inks = labelColors,
        cardboard = listOf(
            lerp(orange.border, orange.foreground, 0.20f),
            lerp(counterColors.border, counterColors.foreground, 0.22f),
            lerp(orange.border, colors.surfaceVariant, 0.54f),
        ),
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
                                selected = scene.shelfAt(projected) ?: selected
                            }
                        },
                ) {
                    val view = camera
                    val magnification = fit * view.zoom
                    val translation = center + view.pan - scene.bounds.center * magnification
                    val labelSize = (10.dp.toPx() / fit).coerceIn(0.65f, 1.12f)
                    val visible = Rect(-translation / magnification, (Offset(size.width, size.height) - translation) / magnification)
                    val detail = ((magnification - 6.dp.toPx()) / 10.dp.toPx()).coerceIn(0.23f, 1f)
                    withTransform({
                        translate(translation.x, translation.y)
                        scale(magnification, magnification, Offset.Zero)
                    }) {
                        with(scene) {
                            draw(textPaint, palette, visible, labelSize, selected, detail)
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
                val zoom = maxOf(2f, camera.zoom)
                moveCamera(zoom, (scene.bounds.center - scene.shelfCenter(id)) * (fit * zoom))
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
