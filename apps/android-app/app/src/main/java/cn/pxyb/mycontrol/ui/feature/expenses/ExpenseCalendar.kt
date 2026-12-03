package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

private val weekdays = listOf("一", "二", "三", "四", "五", "六", "日")

internal fun expenseDayLabel(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

@Composable
internal fun ExpenseCalendarMonth(
  month: YearMonth,
  today: LocalDate,
  selectedDate: LocalDate,
  dailyNet: Map<LocalDate, Long>,
  enabled: Boolean,
  onMonthChange: (YearMonth) -> Unit,
  onDateChange: (LocalDate) -> Unit,
) {
  val weeks = remember(month) { expenseCalendarWeeks(month) }
  AppPanel {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
      Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppHeaderIconButton(
          Icons.Outlined.ChevronLeft, "上个月", onClick = { onMonthChange(month.minusMonths(1)) },
          enabled = enabled && (month.year > 1 || month.monthValue > 1),
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
          Text("${month.year}年${month.monthValue}月", style = MaterialTheme.typography.titleMedium)
        }
        AppHeaderIconButton(
          Icons.Outlined.ChevronRight, "下个月", onClick = { onMonthChange(month.plusMonths(1)) },
          enabled = enabled && month < YearMonth.from(today),
        )
      }
      Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        weekdays.forEach { weekday ->
          Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(weekday, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
      Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        weeks.forEach { week ->
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { date ->
              if (date == null) Box(Modifier.weight(1f))
              else ExpenseCalendarCell(
                date, today, dailyNet[date], date == selectedDate, enabled, Modifier.weight(1f),
                onClick = { onDateChange(date) },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExpenseCalendarCell(
  date: LocalDate,
  today: LocalDate,
  cents: Long?,
  selected: Boolean,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  val warm = ColorTokens.Orange
  val scheme = MaterialTheme.colorScheme
  val titleColor = when {
    selected -> warm.container
    date == today -> warm.foreground
    date > today -> scheme.onSurfaceVariant
    else -> scheme.onSurface
  }
  val description = buildString {
    append(expenseDayLabel(date))
    if (date == today) append("，今天")
    if (cents != null) append("，净支出 ${formatExpenseAmount(cents)} 元")
  }
  Column(
    modifier
      .heightIn(min = 48.dp)
      .clip(MaterialTheme.shapes.medium)
      .background(if (selected) warm.foreground else Color.Transparent)
      .selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick)
      .semantics { contentDescription = description }
      .padding(vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Text(
      date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium,
      color = titleColor, fontWeight = if (selected || date == today) FontWeight.SemiBold else FontWeight.Normal,
      modifier = Modifier.clearAndSetSemantics {},
    )
    if (cents != null) {
      Text(
        calendarAmount(cents), style = MaterialTheme.typography.labelSmall,
        color = if (selected) warm.container else scheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics {},
      )
    }
  }
}

private fun calendarAmount(cents: Long): String {
  val magnitude = abs(cents)
  val amount = when {
    magnitude >= 1_000_000 -> BigDecimal.valueOf(magnitude, 6).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "万"
    magnitude >= 100_000 -> BigDecimal.valueOf(magnitude, 5).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "千"
    else -> BigDecimal.valueOf(magnitude, 2).stripTrailingZeros().toPlainString()
  }
  return if (cents < 0) "−¥$amount" else "¥$amount"
}

@Composable
internal fun ExpenseCalendarMonthTotal(cents: Long, enabled: Boolean, onOpenDetails: () -> Unit) {
  val warm = ColorTokens.Orange
  AppPanel(containerColor = warm.container) {
    Row(
      Modifier.fillMaxWidth().padding(16.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("当月净支出", style = MaterialTheme.typography.labelMedium, color = warm.foreground)
        Text("¥${formatExpenseAmount(cents)}", style = MaterialTheme.typography.titleLarge, color = warm.foreground)
      }
      AppSecondaryButton("月度明细", onOpenDetails, enabled = enabled)
    }
  }
}

@Composable
internal fun ExpenseCalendarRecordButton(date: LocalDate, enabled: Boolean, onClick: () -> Unit) {
  val warm = ColorTokens.Orange
  val scheme = MaterialTheme.colorScheme
  MaterialTheme(colorScheme = scheme.copy(primary = warm.foreground, onPrimary = warm.container)) {
    AppButton(
      text = "为 ${expenseDayLabel(date)} 记一笔", onClick = onClick,
      modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Add, enabled = enabled,
    )
  }
}
