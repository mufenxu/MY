package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseYearlySummary
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.feedback.AppLinearProgressIndicator
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.util.Locale

@Composable
internal fun ExpenseYearlyOverviewCard(
  summary: ExpenseYearlySummary,
  years: List<Int>,
  categories: List<ExpenseCategory>,
  selectedMonth: YearMonth,
  enabled: Boolean,
  onYearChange: (Int) -> Unit,
  onSelectMonth: (YearMonth) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val incomeColor = ColorTokens.Green.foreground
  val peakColor = ColorTokens.Red.foreground
  val amountFormat = remember {
    NumberFormat.getNumberInstance(Locale.SIMPLIFIED_CHINESE).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }
  val percentFormat = remember {
    NumberFormat.getPercentInstance(Locale.SIMPLIFIED_CHINESE).apply { maximumFractionDigits = 1 }
  }
  val yearIndex = years.indexOf(summary.year)
  val canPrevYear = yearIndex >= 0 && yearIndex + 1 < years.size
  val canNextYear = yearIndex > 0

  AppPanel {
    Column(
      Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text("${summary.year}年度账单", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
          Text(
            "有记账 ${summary.activeMonthCount} 个月 · 点击柱状图可切至对应月份",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
          )
        }
        AppHeaderIconButton(
          Icons.Outlined.ChevronLeft, "上一年",
          onClick = { if (canPrevYear) onYearChange(years[yearIndex + 1]) },
          enabled = enabled && canPrevYear,
        )
        AppHeaderIconButton(
          Icons.Outlined.ChevronRight, "下一年",
          onClick = { if (canNextYear) onYearChange(years[yearIndex - 1]) },
          enabled = enabled && canNextYear,
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("全年净支出", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
          text = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.titleMedium.fontSize)) {
              if (summary.totalNetExpenseCents < 0L) append("−")
              append("¥")
            }
            append('\u202F')
            append(amountFormat.format(BigDecimal.valueOf(summary.totalNetExpenseCents, 2).abs()))
          },
          style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
          color = colors.onSurface,
        )
      }

      AppInsetPanel {
        Row(
          Modifier.fillMaxWidth().padding(12.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          YearlyStatCell(
            label = "全年收入",
            value = "+¥${formatExpenseAmount(summary.totalIncomeCents)}",
            valueColor = if (summary.totalIncomeCents > 0L) incomeColor else colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          YearlyStatCell(
            label = "年度结余",
            value = (if (summary.balanceCents < 0L) "−¥" else "¥") + formatExpenseAmount(kotlin.math.abs(summary.balanceCents)),
            valueColor = when {
              summary.balanceCents < 0L -> peakColor
              summary.balanceCents > 0L -> incomeColor
              else -> colors.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
          )
          YearlyStatCell(
            label = "月均支出",
            value = "¥${formatExpenseAmount(summary.monthlyAverageCents)}",
            valueColor = colors.onSurface,
            modifier = Modifier.weight(1f),
          )
        }
      }

      ExpenseTearDivider()

      // 12 个月净支出柱状图
      YearlyMonthBars(
        summary = summary,
        selectedMonth = selectedMonth,
        enabled = enabled,
        onSelectMonth = onSelectMonth,
      )

      if (summary.topCategories.isNotEmpty() && summary.totalNetExpenseCents > 0L) {
        ExpenseTearDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("年度 Top 分类", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
          summary.topCategories.forEach { item ->
            val label = categories.expenseCategoryLabel(item.categoryId)
            val ratio = (item.netCents.toDouble() / summary.totalNetExpenseCents.toDouble()).coerceIn(0.0, 1.0)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                ExpenseCategoryIcon(item.categoryId, label, circular = true)
                Column(Modifier.weight(1f)) {
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                      "¥${formatExpenseAmount(item.netCents)} · ${percentFormat.format(ratio)}",
                      style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                      color = colors.onSurfaceVariant,
                    )
                  }
                  AppLinearProgressIndicator(
                    progress = { ratio.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    animateProgress = false,
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun YearlyStatCell(
  label: String,
  value: String,
  valueColor: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier,
) {
  Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    Text(
      value,
      style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
      color = valueColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun YearlyMonthBars(
  summary: ExpenseYearlySummary,
  selectedMonth: YearMonth,
  enabled: Boolean,
  onSelectMonth: (YearMonth) -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val peakMonth = summary.peakExpenseMonth?.month
  val maxExpense = summary.months.maxOfOrNull { it.netExpenseCents.coerceAtLeast(0L) }?.coerceAtLeast(1L) ?: 1L
  val barPrimary = colors.primary
  val barPeak = ColorTokens.Amber.foreground
  val barMuted = colors.surfaceContainerHigh
  val barActiveTrack = colors.primaryContainer

  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text("月度净支出走势", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
      summary.peakExpenseMonth?.let { peak ->
        Text(
          "最高 ${peak.month.monthValue}月 ¥${formatExpenseAmount(peak.netExpenseCents)}",
          style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
          color = colors.onSurfaceVariant,
        )
      }
    }
    Canvas(
      Modifier
        .fillMaxWidth()
        .height(108.dp)
        .semantics { contentDescription = "${summary.year}年12个月净支出柱状图" }
        .pointerInput(summary.year, enabled) {
          if (!enabled) return@pointerInput
          detectTapGestures { offset ->
            val colWidth = size.width / 12f
            val index = (offset.x / colWidth).toInt().coerceIn(0, 11)
            onSelectMonth(summary.months[index].month)
          }
        },
    ) {
      val colWidth = size.width / 12f
      val barWidth = (colWidth * 0.52f).coerceAtLeast(6.dp.toPx())
      val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
      val maxBarHeight = size.height - 6.dp.toPx()

      summary.months.forEachIndexed { index, item ->
        val left = index * colWidth + (colWidth - barWidth) / 2f
        val value = item.netExpenseCents.coerceAtLeast(0L)
        val fraction = if (value == 0L) 0f else (value.toFloat() / maxExpense.toFloat()).coerceIn(0.08f, 1f)
        val barHeight = maxBarHeight * fraction
        val isSelected = item.month == selectedMonth
        val isPeak = item.month == peakMonth && value > 0L

        // 背景轨道
        drawRoundRect(
          color = if (isSelected) barActiveTrack else barMuted,
          topLeft = Offset(left, 4.dp.toPx()),
          size = Size(barWidth, maxBarHeight),
          cornerRadius = radius,
        )
        if (barHeight > 0f) {
          drawRoundRect(
            color = when {
              isSelected -> barPrimary
              isPeak -> barPeak
              else -> barPrimary.copy(alpha = 0.55f)
            },
            topLeft = Offset(left, size.height - 2.dp.toPx() - barHeight),
            size = Size(barWidth, barHeight),
            cornerRadius = radius,
          )
        }
      }
    }
    Row(Modifier.fillMaxWidth()) {
      summary.months.forEach { item ->
        val isSelected = item.month == selectedMonth
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
          Text(
            "${item.month.monthValue}",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = if (isSelected) colors.primary else colors.onSurfaceVariant,
          )
        }
      }
    }
  }
}
