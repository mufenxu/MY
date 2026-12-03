package cn.pxyb.mycontrol.ui.feature.expenses

import java.time.LocalDate
import java.time.YearMonth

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
