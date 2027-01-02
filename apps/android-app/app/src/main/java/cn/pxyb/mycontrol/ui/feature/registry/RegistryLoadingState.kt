package cn.pxyb.mycontrol.ui.feature.registry

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.ui.theme.MotionTokens
import cn.pxyb.mycontrol.ui.theme.isReduceMotionEnabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun RegistryLoadingState(modifier: Modifier = Modifier) {
  val reduceMotion = isReduceMotionEnabled()
  val phase = if (reduceMotion) null else {
    rememberInfiniteTransition(label = "registry-layers").animateFloat(
      initialValue = 0f,
      targetValue = (2 * PI).toFloat(),
      animationSpec = infiniteRepeatable(
        animation = tween(MotionTokens.DurationStatusPulse, easing = LinearEasing),
      ),
      label = "registry-layer-phase",
    )
  }
  val colors = MaterialTheme.colorScheme
  val layerShape = RoundedCornerShape(15.dp)

  Column(
    modifier = modifier
      .fillMaxWidth()
      .heightIn(min = 285.dp)
      .padding(vertical = 24.dp)
      .semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
      },
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Box(modifier = Modifier.size(width = 128.dp, height = 120.dp)) {
      repeat(3) { index ->
        val topLayer = index == 2
        Box(
          modifier = Modifier
            .offset(x = 29.dp, y = (48 - index * 20).dp)
            .size(70.dp)
            .graphicsLayer {
              // 在绘制层读取逐帧值，避免让文案和页面列表跟随动画重组。
              translationY = if (reduceMotion) 0f else {
                (-1.5f + cos((phase?.value ?: 0f) + index * 0.39f) * 4.5f).dp.toPx()
              }
              rotationX = 56f
              rotationZ = -45f
              alpha = if (topLayer) 1f else 0.55f + index * 0.25f
            }
            .background(if (topLayer) colors.primary else colors.primaryContainer, layerShape)
            .then(
              if (topLayer) Modifier else Modifier.border(
                1.dp,
                colors.primary.copy(alpha = 0.26f),
                layerShape,
              ),
            ),
          contentAlignment = Alignment.Center,
        ) {
          if (topLayer) {
            Icon(
              imageVector = Icons.Outlined.Inventory2,
              contentDescription = null,
              tint = colors.onPrimary,
              modifier = Modifier.size(28.dp),
            )
          }
        }
      }
    }
    Spacer(Modifier.height(24.dp))
    Text(
      text = "正在读取镜像版本",
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.SemiBold,
      color = colors.onSurface,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(8.dp))
    Text(
      text = "从仓库获取最新的版本信息",
      style = MaterialTheme.typography.bodySmall,
      color = colors.onSurfaceVariant,
      textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
      repeat(3) { index ->
        Box(
          modifier = Modifier
            .size(4.dp)
            .graphicsLayer {
              val pulse = if (reduceMotion) 0.6f else {
                (sin((phase?.value ?: 0f) - index * 0.65f) + 1f) / 2f
              }
              alpha = 0.24f + 0.76f * pulse
              translationY = if (reduceMotion) 0f else (-3f * pulse).dp.toPx()
            }
            .background(colors.primary, CircleShape),
        )
      }
    }
  }
}
