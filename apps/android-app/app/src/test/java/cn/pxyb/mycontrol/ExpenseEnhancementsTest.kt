package cn.pxyb.mycontrol

import cn.pxyb.mycontrol.data.DefaultExpenseSubcategory
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.availableExpenseYears
import cn.pxyb.mycontrol.data.expenseYearlySummary
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpenseEnhancementsTest {
  private val today = LocalDate.of(2026, 12, 7)
  private val categories = ExpenseLedgerSettings().allCategories()

  @Test
  fun yearlySummaryAggregatesMonthsAndTopCategories() {
    val entries = listOf(
      ExpenseEntry(LocalDate.of(2026, 1, 10), 10000, DefaultExpenseSubcategory.Lunch.id, "午餐", "1"),
      ExpenseEntry(LocalDate.of(2026, 1, 12), 2000, DefaultExpenseSubcategory.Lunch.id, "退款", "2", kind = ExpenseKind.Refund),
      ExpenseEntry(LocalDate.of(2026, 3, 5), 50000, DefaultExpenseSubcategory.OnlineShopping.id, "键盘", "3"),
      ExpenseEntry(LocalDate.of(2026, 3, 6), 300000, "Other", "工资", "4", kind = ExpenseKind.Income),
      ExpenseEntry(LocalDate.of(2025, 11, 1), 15000, "Food", "去年", "5"),
    )
    assertEquals(listOf(2026, 2025), availableExpenseYears(entries, today))
    val summary = expenseYearlySummary(entries, categories, 2026)
    assertEquals(58000L, summary.totalNetExpenseCents)
    assertEquals(60000L, summary.totalGrossExpenseCents)
    assertEquals(300000L, summary.totalIncomeCents)
    assertEquals(242000L, summary.balanceCents)
    assertEquals(2, summary.activeMonthCount)
    assertEquals(YearMonth.of(2026, 3), summary.peakExpenseMonth?.month)
    assertEquals("Shopping", summary.topCategories.first().categoryId)
    assertEquals(50000L, summary.topCategories.first().netCents)
  }
}
