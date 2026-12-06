package cn.pxyb.mycontrol.ui.navigation

import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight

@Composable
internal fun BottomNavigationGlass(
    backdrop: LayerBackdrop,
    shape: CornerBasedShape,
    surface: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val clearGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val tint = surface.copy(
        alpha = if (clearGlass) {
            if (dark) 0.16f else 0.10f
        } else {
            if (dark) 0.56f else 0.44f
        },
    )
    Spacer(
        modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                if (clearGlass) {
                    // 保留中心的背景细节，让透镜边缘承担折射。
                    lens(24.dp.toPx(), 24.dp.toPx(), chromaticAberration = true)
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
