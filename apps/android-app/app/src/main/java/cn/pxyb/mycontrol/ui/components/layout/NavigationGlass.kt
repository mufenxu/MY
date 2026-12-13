package cn.pxyb.mycontrol.ui.components.layout

import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight

// Backdrop 的初始化留在渲染层，避免 JDK 17 的布局单测加载其 Java 21 字节码。
internal val LocalTopBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

@Composable
internal fun NavigationGlass(
    backdrop: Backdrop,
    shape: CornerBasedShape,
    surface: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
    strongerTint: Boolean = false,
) {
    val context = LocalContext.current
    val reduceMotion = isReduceMotionEnabled()
    val powerSaveMode = remember(context) {
        runCatching { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }
            .getOrDefault(false)
    }
    if (reduceMotion || powerSaveMode) {
        // 减弱动效或省电模式下降级为低开销半透明表面，避免逐帧运行透镜/色散 GPU Shader。
        Spacer(
            modifier.background(
                color = surface.copy(alpha = if (dark) 0.92f else 0.94f),
                shape = shape,
            ),
        )
        return
    }
    val clearGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val tint = surface.copy(
        alpha = when {
            strongerTint -> if (dark) 0.80f else 0.72f
            clearGlass -> if (dark) 0.16f else 0.10f
            else -> if (dark) 0.56f else 0.44f
        },
    )
    Spacer(
        modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (clearGlass) {
                    // 顶栏收拢时也让折射在胶囊中线前结束。
                    val refraction = 24.dp.toPx()
                    lens(minOf(refraction, size.minDimension / 2f), refraction, chromaticAberration = true)
                } else {
                    blur(4.dp.toPx())
                }
            },
            highlight = { Highlight.Default.copy(width = 0.8.dp) },
            shadow = null,
            onDrawSurface = { drawRect(tint) },
        ),
    )
}
