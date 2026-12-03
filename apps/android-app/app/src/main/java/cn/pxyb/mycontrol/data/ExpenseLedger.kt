package cn.pxyb.mycontrol.data

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

internal enum class ExpenseCategory(val label: String) {
  Food("餐饮"),
  Transport("交通"),
  Shopping("购物"),
  Daily("日用"),
  Entertainment("娱乐"),
  Other("其他"),
}

internal data class ExpenseEntry(
  val id: Long,
  val date: LocalDate,
  val amountCents: Long,
  val category: ExpenseCategory,
  val note: String,
  val backupId: String = "",
)

internal data class ExpenseLedgerSummary(
  val todayCents: Long,
  val monthCents: Long,
  val categoryTotals: Map<ExpenseCategory, Long>,
  val entriesByDate: Map<LocalDate, List<ExpenseEntry>>,
)

internal const val EXPENSE_NOTE_MAX_LENGTH = 200
internal const val EXPENSE_AMOUNT_MAX_CENTS = 99_999_999_999L

private val expenseAmountPattern = Regex("""(?:[0-9]{1,9}(?:[.,][0-9]{0,2})?|[.,][0-9]{1,2})""")

internal fun parseExpenseCents(input: String): Long? {
  val amount = input.trim()
  if (!expenseAmountPattern.matches(amount)) return null
  return amount.replace(',', '.').toBigDecimal().movePointRight(2).longValueExact().takeIf { it > 0 }
}

internal fun formatExpenseAmount(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString()

internal fun expenseLedgerSummary(
  entries: List<ExpenseEntry>,
  today: LocalDate,
  month: YearMonth,
  category: ExpenseCategory?,
  noteQuery: String,
): ExpenseLedgerSummary {
  val monthEntries = entries.filter { YearMonth.from(it.date) == month }
  val search = noteQuery.trim()
  val filtered = monthEntries.filter {
    (category == null || it.category == category) && it.note.contains(search, ignoreCase = true)
  }
  return ExpenseLedgerSummary(
    todayCents = entries.sumOf { if (it.date == today) it.amountCents else 0L },
    monthCents = monthEntries.sumOf(ExpenseEntry::amountCents),
    categoryTotals = monthEntries.groupingBy(ExpenseEntry::category)
      .fold(0L) { total, entry -> total + entry.amountCents },
    entriesByDate = filtered.groupBy(ExpenseEntry::date),
  )
}
