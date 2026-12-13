package cn.pxyb.mycontrol.data

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.YearMonth

@Immutable
internal data class ExpenseDailyReminderConfig(
  val enabled: Boolean = false,
  val hour: Int = 21,
  val minute: Int = 0,
) {
  val formattedTime: String get() = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}

@Immutable
internal data class ExpenseYearlyMonth(
  val month: YearMonth,
  val netExpenseCents: Long,
  val incomeCents: Long,
  val entryCount: Int,
)

@Immutable
internal data class ExpenseYearlyCategoryTotal(
  val categoryId: String,
  val netCents: Long,
)

@Immutable
internal data class ExpenseYearlySummary(
  val year: Int,
  val totalNetExpenseCents: Long,
  val totalGrossExpenseCents: Long,
  val totalIncomeCents: Long,
  val months: List<ExpenseYearlyMonth>,
  val topCategories: List<ExpenseYearlyCategoryTotal>,
) {
  val balanceCents: Long get() = totalIncomeCents - totalNetExpenseCents
  val activeMonthCount: Int get() = months.count { it.entryCount > 0 }
  val peakExpenseMonth: ExpenseYearlyMonth? get() = months.filter { it.netExpenseCents > 0 }.maxByOrNull { it.netExpenseCents }
  val monthlyAverageCents: Long get() = if (activeMonthCount == 0) 0L else totalNetExpenseCents / activeMonthCount
}

internal fun availableExpenseYears(entries: List<ExpenseEntry>, today: LocalDate): List<Int> =
  buildSet {
    add(today.year)
    entries.filterNot { it.kind.accountOnly }.forEach { add(it.date.year) }
  }.sortedDescending()

internal fun expenseYearlySummary(
  entries: List<ExpenseEntry>,
  categories: List<ExpenseCategory>,
  year: Int,
): ExpenseYearlySummary {
  val yearEntries = entries.filter { !it.kind.accountOnly && it.date.year == year }
  val byMonth = yearEntries.groupBy { YearMonth.from(it.date) }
  val months = (1..12).map { m ->
    val ym = YearMonth.of(year, m)
    val list = byMonth[ym].orEmpty()
    ExpenseYearlyMonth(
      month = ym,
      netExpenseCents = list.sumOf(ExpenseEntry::netCents),
      incomeCents = list.filter { it.kind == ExpenseKind.Income }.sumOf(ExpenseEntry::amountCents),
      entryCount = list.size,
    )
  }

  val parentById = categories.associate { it.id to (it.parentId ?: it.id) }
  val categoryTotals = LinkedHashMap<String, Long>()
  var gross = 0L
  yearEntries.forEach { entry ->
    if (entry.kind == ExpenseKind.Spending) gross += entry.amountCents
    if (entry.kind == ExpenseKind.Spending || entry.kind.isReturn) {
      val rootId = parentById[entry.categoryId] ?: entry.categoryId
      categoryTotals[rootId] = (categoryTotals[rootId] ?: 0L) + entry.netCents
    }
  }

  val topCategories = categoryTotals.entries
    .filter { it.value > 0L }
    .sortedByDescending { it.value }
    .take(5)
    .map { ExpenseYearlyCategoryTotal(it.key, it.value) }

  return ExpenseYearlySummary(
    year = year,
    totalNetExpenseCents = months.sumOf(ExpenseYearlyMonth::netExpenseCents),
    totalGrossExpenseCents = gross,
    totalIncomeCents = months.sumOf(ExpenseYearlyMonth::incomeCents),
    months = months,
    topCategories = topCategories,
  )
}
