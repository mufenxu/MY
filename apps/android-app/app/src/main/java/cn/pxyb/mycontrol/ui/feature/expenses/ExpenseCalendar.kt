package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseLedgerSummary
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

private val weekdays = listOf("一", "二", "三", "四", "五", "六", "日")
private val CalendarCellShape = RoundedCornerShape(12.dp)

internal fun expenseDayLabel(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

// 收支小票手账日历：上段为月度票据头（月份、已记天数、净支出与收支摘要），虚线撕口后衔接七列收支日历。
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExpenseCalendarMonth(
  month: YearMonth,
  today: LocalDate,
  selectedDate: LocalDate,
  summary: ExpenseLedgerSummary,
  dailySummaries: Map<LocalDate, ExpenseCalendarDaySummary>,
  enabled: Boolean,
  onMonthChange: (YearMonth) -> Unit,
  onDateChange: (LocalDate) -> Unit,
  onOpenDetails: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val weeks = remember(month) { expenseCalendarWeeks(month) }
  val recordedDays = remember(dailySummaries) { dailySummaries.values.count(ExpenseCalendarDaySummary::hasRecords) }
  val isCurrentMonth = month == YearMonth.from(today)
  val period = if (isCurrentMonth) "本月" else "当月"
  val amountFormat = remember {
    NumberFormat.getNumberInstance(Locale.SIMPLIFIED_CHINESE).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }
  val weekendColor = ColorTokens.Blue.foreground
  val incomeColor = ColorTokens.Green.foreground

  AppPanel {
    Column(
      Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // 票据头部：月份、已记天数徽章与月份切换
      Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              "${month.year}年${month.monthValue}月",
              style = MaterialTheme.typography.titleLarge,
              color = colors.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Box(
              Modifier
                .clip(CircleShape)
                .background(colors.surfaceContainerLow)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
              Text(
                "已记 $recordedDays 天",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
              )
            }
          }
          AppHeaderIconButton(
            Icons.Outlined.ChevronLeft, "上个月", onClick = { onMonthChange(month.minusMonths(1)) },
            enabled = enabled && (month.year > 1 || month.monthValue > 1),
          )
          AppHeaderIconButton(
            Icons.Outlined.ChevronRight, "下个月", onClick = { onMonthChange(month.plusMonths(1)) },
            enabled = enabled && month < YearMonth.from(today),
          )
        }

        // 当月净支出大数字
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            "${period}净支出",
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
          )
          Text(
            text = buildAnnotatedString {
              withStyle(SpanStyle(color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.titleMedium.fontSize)) {
                if (summary.monthCents < 0) append("−")
                append("¥")
              }
              append('\u202F')
              append(amountFormat.format(BigDecimal.valueOf(summary.monthCents, 2).abs()))
            },
            style = MaterialTheme.typography.headlineMedium,
            color = colors.onSurface,
          )
        }

        // 收支小摘要 + 月度明细入口
        Row(
          Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            CalendarHeaderMetric("支出", "¥${calendarCompactAmount(summary.monthGrossCents)}", colors.onSurface)
            CalendarHeaderMetric(
              "收入",
              "+¥${calendarCompactAmount(summary.monthIncomeCents)}",
              if (summary.monthIncomeCents > 0L) incomeColor else colors.onSurfaceVariant,
            )
          }
          AppSecondaryButton("月度明细", onOpenDetails, enabled = enabled, height = 36.dp, compact = true)
        }
      }

      // 与记账首页一致的票据虚线撕口
      ExpenseTearDivider(Modifier.padding(horizontal = 4.dp))

      // 星期表头（周末柔和主色区分）
      Row(Modifier.fillMaxWidth()) {
        weekdays.forEachIndexed { index, weekday ->
          Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
              weekday,
              style = MaterialTheme.typography.labelSmall,
              color = if (index >= 5) weekendColor else colors.onSurfaceVariant,
            )
          }
        }
      }

      // 七列收支日历网格
      Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        weeks.forEach { week ->
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEachIndexed { colIndex, date ->
              if (date == null) {
                Box(Modifier.weight(1f))
              } else {
                ExpenseCalendarCell(
                  date = date,
                  today = today,
                  isWeekend = colIndex >= 5,
                  daySummary = dailySummaries[date],
                  selected = date == selectedDate,
                  enabled = enabled,
                  modifier = Modifier.weight(1f),
                  onClick = { onDateChange(date) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CalendarHeaderMetric(label: String, value: String, valueColor: Color) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.labelLarge, color = valueColor)
  }
}

@Composable
private fun ExpenseCalendarCell(
  date: LocalDate,
  today: LocalDate,
  isWeekend: Boolean,
  daySummary: ExpenseCalendarDaySummary?,
  selected: Boolean,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  val scheme = MaterialTheme.colorScheme
  val incomeColor = ColorTokens.Green.foreground
  val weekendColor = ColorTokens.Blue.foreground
  val isToday = date == today
  val isFuture = date > today

  val circleBackground = when {
    selected -> scheme.primary
    isToday -> scheme.primaryContainer
    else -> Color.Transparent
  }
  val dayTextColor = when {
    selected -> scheme.onPrimary
    isToday -> scheme.primary
    isFuture -> scheme.onSurfaceVariant.copy(alpha = 0.5f)
    isWeekend -> weekendColor
    else -> scheme.onSurface
  }

  val netExpense = daySummary?.netExpenseCents ?: 0L
  val income = daySummary?.incomeCents ?: 0L
  val hasRecords = daySummary?.hasRecords == true

  val description = buildString {
    append(expenseDayLabel(date))
    if (isToday) append("，今天")
    if (hasRecords) {
      if (netExpense != 0L) append("，净支出 ${formatExpenseAmount(netExpense)} 元")
      if (income > 0L) append("，收入 ${formatExpenseAmount(income)} 元")
    }
  }

  Column(
    modifier
      .heightIn(min = 56.dp)
      .clip(CalendarCellShape)
      .background(if (selected) scheme.surfaceContainerLow else Color.Transparent)
      .selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)
      .semantics { contentDescription = description }
      .padding(horizontal = 2.dp, vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Box(
      Modifier
        .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
        .clip(CircleShape)
        .background(circleBackground)
        .padding(horizontal = 4.dp, vertical = 2.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        date.dayOfMonth.toString(),
        style = MaterialTheme.typography.labelLarge,
        color = dayTextColor,
        fontWeight = if (selected || isToday) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.clearAndSetSemantics {},
      )
    }

    if (hasRecords) {
      if (netExpense != 0L) {
        val isReturnNet = netExpense < 0L
        Text(
          text = (if (isReturnNet) "+" else "−") + calendarCompactAmount(netExpense),
          style = MaterialTheme.typography.labelSmall,
          color = if (isReturnNet) incomeColor else scheme.onSurface,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.clearAndSetSemantics {},
        )
      }
      if (income > 0L) {
        Text(
          text = "+${calendarCompactAmount(income)}",
          style = MaterialTheme.typography.labelSmall,
          color = incomeColor,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.clearAndSetSemantics {},
        )
      }
    }
  }
}

private fun calendarCompactAmount(cents: Long): String {
  val magnitude = abs(cents)
  return when {
    magnitude >= 1_000_000 -> BigDecimal.valueOf(magnitude, 6).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "万"
    magnitude >= 100_000 -> BigDecimal.valueOf(magnitude, 5).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "千"
    else -> BigDecimal.valueOf(magnitude, 2).stripTrailingZeros().toPlainString()
  }
}

@Composable
internal fun ExpenseCalendarRecordButton(date: LocalDate, enabled: Boolean, onClick: () -> Unit) {
  AppButton(
    text = "为 ${expenseDayLabel(date)} 记一笔", onClick = onClick,
    modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Add, enabled = enabled,
  )
}
