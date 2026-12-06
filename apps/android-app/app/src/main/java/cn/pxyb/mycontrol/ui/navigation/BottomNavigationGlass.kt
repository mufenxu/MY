package cn.pxyb.mycontrol.ui.navigation

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Stable
internal class NavigationBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Unspecified)
}

@Composable
internal fun rememberNavigationBackdrop(): NavigationBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { NavigationBackdrop(layer) }
}

internal fun Modifier.recordNavigationBackdrop(backdrop: NavigationBackdrop): Modifier = this
    .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
    .drawWithContent {
        // 页面绘制指令供底栏复用，保留滚动和过渡中的内容。
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        } else {
            drawContent()
        }
    }

@RequiresApi(Build.VERSION_CODES.S)
@Composable
internal fun BottomNavigationGlass(
    backdrop: NavigationBackdrop,
    surface: Color,
    background: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val sampleLayer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    Spacer(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .drawWithCache {
                // 给模糊与折射留出边缘取样空间，离屏渲染区域仍只覆盖底栏附近。
                val padding = 25.dp.roundToPx()
                val sampleSize = IntSize(
                    size.width.roundToInt() + 2 * padding,
                    size.height.roundToInt() + 2 * padding,
                )
                val blurRadius = 5.dp.toPx()
                val blur = RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP)
                sampleLayer.clip = true
                sampleLayer.renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    createGlassRefraction(blur, size, padding, 12.dp.toPx(), 9.dp.toPx())
                } else {
                    blur
                }.asComposeRenderEffect()
                val tint = surface.copy(alpha = if (dark) 0.70f else 0.50f)
                val sheen = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (dark) 0.08f else 0.30f), Color.Transparent),
                    endY = size.height * 0.55f,
                )

                onDrawBehind {
                    val sourceOrigin = backdrop.origin
                    if (origin.isSpecified && sourceOrigin.isSpecified &&
                        drawContext.canvas.nativeCanvas.isHardwareAccelerated
                    ) {
                        val offset = origin - sourceOrigin
                        sampleLayer.record(size = sampleSize) {
                            drawRect(background)
                            translate(padding - offset.x, padding - offset.y) { drawLayer(backdrop.layer) }
                        }
                        translate(-padding.toFloat(), -padding.toFloat()) { drawLayer(sampleLayer) }
                        drawRect(tint)
                    } else {
                        drawRect(surface)
                    }
                    drawRect(sheen)
                }
            },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createGlassRefraction(
    blur: RenderEffect,
    size: Size,
    padding: Int,
    bevelWidth: Float,
    displacement: Float,
): RenderEffect {
    val radius = size.minDimension / 2f
    val shader = RuntimeShader(GlassRefractionShader).apply {
        setFloatUniform("center", padding + size.width / 2f, padding + size.height / 2f)
        setFloatUniform("coreHalfSize", size.width / 2f - radius, size.height / 2f - radius)
        setFloatUniform("radius", radius)
        setFloatUniform("bevelWidth", minOf(bevelWidth, radius))
        setFloatUniform("displacement", displacement)
    }
    return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"), blur)
}

private const val GlassRefractionShader = """
    uniform shader backdrop;
    uniform float2 center;
    uniform float2 coreHalfSize;
    uniform float radius;
    uniform float bevelWidth;
    uniform float displacement;

    half4 main(float2 position) {
        float2 local = position - center;
        float2 normal = local - clamp(local, -coreHalfSize, coreHalfSize);
        float rimDistance = length(normal);
        float depth = radius - rimDistance;
        if (depth < 0.0 || depth >= bevelWidth) {
            return backdrop.eval(position);
        }
        float edge = 1.0 - depth / bevelWidth;
        float2 shift = normal * (displacement * edge * edge / max(rimDistance, 0.001));
        half4 color = backdrop.eval(position - shift);
        color.r = backdrop.eval(position - shift * 1.06).r;
        color.b = backdrop.eval(position - shift * 0.94).b;
        return color;
    }
"""
