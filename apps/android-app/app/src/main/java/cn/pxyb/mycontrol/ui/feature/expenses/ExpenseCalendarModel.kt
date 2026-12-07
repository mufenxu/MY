package cn.pxyb.mycontrol.ui.feature.expenses

import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import java.time.LocalDate
import java.time.YearMonth

internal data class ExpenseCalendarDaySummary(
  val netExpenseCents: Long = 0L,
  val incomeCents: Long = 0L,
  val entryCount: Int = 0,
) {
  val hasRecords: Boolean get() = entryCount > 0
}

internal fun expenseCalendarDaySummaries(
  entriesByDate: Map<LocalDate, List<ExpenseEntry>>,
): Map<LocalDate, ExpenseCalendarDaySummary> = entriesByDate.mapValues { (_, entries) ->
  var netExpenseCents = 0L
  var incomeCents = 0L
  entries.forEach { entry ->
    netExpenseCents += entry.netCents
    if (entry.kind == ExpenseKind.Income) incomeCents += entry.amountCents
  }
  ExpenseCalendarDaySummary(
    netExpenseCents = netExpenseCents,
    incomeCents = incomeCents,
    entryCount = entries.size,
  )
}

internal fun expenseCalendarWeeks(month: YearMonth): List<List<LocalDate?>> {
  val offset = month.atDay(1).dayOfWeek.value - 1
  val lastDay = month.lengthOfMonth()
  val weeks = (offset + lastDay + 6) / 7
  return List(weeks) { week ->
    List(7) { weekday ->
      val day = week * 7 + weekday - offset + 1
      if (day in 1..lastDay) month.atDay(day) else null
    }
  }
}

internal fun expenseCalendarDate(month: YearMonth, today: LocalDate, selection: LocalDate?): LocalDate =
  selection?.takeIf { YearMonth.from(it) == month }
    ?: if (YearMonth.from(today) == month) today else month.atEndOfMonth()
