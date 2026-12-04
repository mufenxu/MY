package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseMonthTrend
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class ExpenseTrendMode(val label: String) {
  Daily("每日净支出"),
  Cumulative("累计支出对比"),
}

@Composable
internal fun ExpenseMonthTrendPanel(
  month: YearMonth,
  trend: ExpenseMonthTrend,
  enabled: Boolean,
  onShowDay: (LocalDate) -> Unit,
) {
  if (trend.dailyCents.isEmpty()) return
  var mode by rememberSaveable { mutableStateOf(ExpenseTrendMode.Daily) }
  var selectedDay by rememberSaveable(month.toString()) { mutableIntStateOf(0) }
  val daily = mode == ExpenseTrendMode.Daily
  val points = if (daily) trend.dailyCents else trend.cumulativeCents
  val previous = if (daily) emptyList() else trend.previousCumulativeCents
  val index = if (selectedDay == 0) points.lastIndex else (selectedDay - 1).coerceIn(points.indices)
  val dateLabel = expenseDayLabel(month.atDay(index + 1))
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  fun select(dayIndex: Int) {
    selectedDay = dayIndex + 1
    if (daily) onShowDay(month.atDay(selectedDay))
  }

  AppPanel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      AppSegmentedControl(
        ExpenseTrendMode.entries, mode, { mode = it }, ExpenseTrendMode::label, enabled = enabled,
      )
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
          when {
            daily -> "支出减抵扣"
            previous.isEmpty() -> "当月累计净支出"
            else -> "当月（实线） · 上月同期（虚线）"
          },
          modifier = Modifier.weight(1f),
          style = MaterialTheme.typography.labelMedium,
          color = muted,
        )
        Text("元", style = MaterialTheme.typography.labelMedium, color = muted)
      }
      ExpenseTrendChart(points, previous, daily, index, enabled, ::select)
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppHeaderIconButton(
          Icons.Outlined.ChevronLeft, "前一天", onClick = { select(index - 1) },
          enabled = enabled && index > 0,
        )
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
            if (daily) "${dateLabel}净支出" else "截至$dateLabel",
            style = MaterialTheme.typography.labelMedium,
            color = muted,
            textAlign = TextAlign.Center,
          )
          Text("¥${formatExpenseAmount(points[index])}", style = MaterialTheme.typography.titleMedium)
        }
        AppHeaderIconButton(
          Icons.Outlined.ChevronRight, "后一天", onClick = { select(index + 1) },
          enabled = enabled && index < points.lastIndex,
        )
      }
      if (!daily) {
        val comparison = when {
          previous.isEmpty() -> "上月暂无账目"
          index > previous.lastIndex -> "上月月底累计 ¥${formatExpenseAmount(previous.last())}"
          else -> {
            val difference = points[index] - previous[index]
            val priorTotal = "上月同期 ¥${formatExpenseAmount(previous[index])}"
            when {
              difference == 0L -> "$priorTotal · 持平"
              difference > 0L -> "$priorTotal · 多 ¥${formatExpenseAmount(difference)}"
              else -> "$priorTotal · 少 ¥${formatExpenseAmount(-difference)}"
            }
          }
        }
        Text(
          comparison,
          modifier = Modifier.fillMaxWidth(),
          style = MaterialTheme.typography.bodySmall,
          color = muted,
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

@Composable
private fun ExpenseTrendChart(
  points: List<Long>,
  previous: List<Long>,
  daily: Boolean,
  selected: Int,
  enabled: Boolean,
  onSelect: (Int) -> Unit,
) {
  val tickValues = remember(points, previous) { trendAxisTicks(points + previous) }
  val measurer = rememberTextMeasurer()
  val scheme = MaterialTheme.colorScheme
  val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
  val yLabels = remember(tickValues, axisStyle, measurer) {
    tickValues.map { measurer.measure(trendTickLabel(it), style = axisStyle, maxLines = 1) }
  }
  val xLabels = remember(points.size, axisStyle, measurer) {
    points.indices.map { measurer.measure("${it + 1}日", style = axisStyle, maxLines = 1) }
  }
  val left = yLabels.maxOf { it.size.width }.toFloat()
  val labelHeight = yLabels.maxOf { it.size.height }.toFloat()
  val xLabelWidth = xLabels.maxOf { it.size.width }
  val chartHeight = 122.dp + with(LocalDensity.current) { labelHeight.toDp() * 2 }
  val current = ColorTokens.Amber.foreground
  val negative = ColorTokens.Green.foreground
  val select by rememberUpdatedState(onSelect)
  val chartDescription = if (daily) "每日净支出柱状图。零线下方表示抵扣超过支出。"
    else "累计净支出折线图。"

  Canvas(
    Modifier.fillMaxWidth().height(chartHeight)
      .semantics { contentDescription = chartDescription }
      .pointerInput(left, points.size, enabled) {
        if (!enabled) return@pointerInput
        detectTapGestures { location ->
          val plotLeft = left + 8.dp.toPx()
          val plotRight = size.width - 8.dp.toPx()
          if (plotRight > plotLeft && location.x in plotLeft..plotRight) {
            val fraction = (location.x - plotLeft) / (plotRight - plotLeft)
            select((fraction * points.size).toInt().coerceIn(points.indices))
          }
        }
      },
  ) {
    val gutter = 8.dp.toPx()
    val plotLeft = left + gutter
    val plotRight = size.width - gutter
    if (plotLeft >= plotRight) return@Canvas
    val plotTop = labelHeight / 2 + 4.dp.toPx()
    val plotBottom = size.height - labelHeight - gutter
    val step = (plotRight - plotLeft) / points.size
    val minimum = tickValues.first().toDouble()
    val span = tickValues.last().toDouble() - minimum
    fun x(index: Int): Float = plotLeft + (index + .5f) * step
    fun y(cents: Long): Float = plotBottom - ((cents - minimum) / span).toFloat() * (plotBottom - plotTop)

    val focusWidth = minOf(step, 36.dp.toPx())
    drawRoundRect(
      scheme.primaryContainer.copy(alpha = .5f),
      Offset(x(selected) - focusWidth / 2, plotTop),
      Size(focusWidth, plotBottom - plotTop),
      CornerRadius(4.dp.toPx()),
    )
    tickValues.forEachIndexed { index, amount ->
      val yPosition = y(amount)
      val label = yLabels[index]
      drawLine(
        if (amount == 0L) scheme.outline else scheme.outlineVariant,
        Offset(plotLeft, yPosition), Offset(plotRight, yPosition), 1.dp.toPx(),
      )
      drawText(label, topLeft = Offset(left - label.size.width, yPosition - label.size.height / 2f))
    }

    if (daily) {
      val zero = y(0L)
      val barWidth = minOf(step * .68f, 24.dp.toPx())
      points.forEachIndexed { index, cents ->
        val position = y(cents)
        val color = (if (cents < 0) negative else current).copy(alpha = if (index == selected) 1f else .68f)
        if (cents != 0L) {
          drawRoundRect(
            color, Offset(x(index) - barWidth / 2, minOf(zero, position)),
            Size(barWidth, abs(position - zero).coerceAtLeast(1.dp.toPx())), CornerRadius(2.dp.toPx()),
          )
        } else if (index == selected) {
          drawCircle(color, 3.dp.toPx(), Offset(x(index), zero))
        }
      }
    } else {
      if (previous.isNotEmpty()) drawTrendLine(previous.mapIndexed { index, cents -> Offset(x(index), y(cents)) },
        selected.coerceAtMost(previous.lastIndex), scheme.secondary, dashed = true)
      drawTrendLine(points.mapIndexed { index, cents -> Offset(x(index), y(cents)) }, selected, current)
    }

    val labelCount = ((plotRight - plotLeft) / (xLabelWidth + gutter)).toInt().coerceIn(2, 5)
    val labeledDays = (0 until labelCount).map { (points.lastIndex * it / (labelCount - 1f)).roundToInt() }.distinct()
    labeledDays.forEach { index ->
      val label = xLabels[index]
      val labelLeft = (x(index) - label.size.width / 2f).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f))
      drawText(label, topLeft = Offset(labelLeft, plotBottom + 4.dp.toPx()))
    }
  }
}

private fun DrawScope.drawTrendLine(points: List<Offset>, selected: Int, color: Color, dashed: Boolean = false) {
  val path = Path().apply {
    moveTo(points.first().x, points.first().y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
  }
  drawPath(path, color, style = Stroke(
    width = if (dashed) 2.dp.toPx() else 2.5.dp.toPx(),
    cap = StrokeCap.Round,
    join = StrokeJoin.Round,
    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null,
  ))
  drawCircle(color, if (dashed) 3.dp.toPx() else 3.5.dp.toPx(), points[selected])
}

private fun trendAxisTicks(values: List<Long>): List<Long> {
  val low = minOf(values.min(), 0L)
  val high = maxOf(values.max(), 0L)
  if (low == 0L && high == 0L) return listOf(0L, 100L, 200L)
  val target = maxOf(-low, high) / 2.0
  val magnitude = 10.0.pow(floor(log10(target.coerceAtLeast(1.0))))
  val step = (magnitude * listOf(1, 2, 5, 10).first { it * magnitude >= target }).toLong()
  return (floor(low.toDouble() / step).toInt()..ceil(high.toDouble() / step).toInt()).map { it * step }
}

private fun trendTickLabel(cents: Long): String {
  val (scale, suffix) = when {
    abs(cents) >= 10_000_000_000L -> 10 to "亿"
    abs(cents) >= 1_000_000L -> 6 to "万"
    else -> 2 to ""
  }
  return BigDecimal.valueOf(cents, scale).stripTrailingZeros().toPlainString() + suffix
}
