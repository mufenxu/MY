package cn.pxyb.mycontrol

import cn.pxyb.mycontrol.data.DefaultExpenseSubcategory
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.availableExpenseYears
import cn.pxyb.mycontrol.data.expenseYearlySummary
import cn.pxyb.mycontrol.data.parseQuickExpenseText
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExpenseEnhancementsTest {
  private val today = LocalDate.of(2026, 12, 7)
  private val categories = ExpenseLedgerSettings().allCategories()
  private val accounts = listOf(
    ExpenseAccount("acc-campus", "校园卡", ExpenseAccountType.Wallet, LocalDate.of(2026, 1, 1), 0),
    ExpenseAccount("acc-wx", "微信零钱", ExpenseAccountType.Wallet, LocalDate.of(2026, 1, 1), 0),
    ExpenseAccount("acc-cmb", "招商储蓄卡", ExpenseAccountType.DebitCard, LocalDate.of(2026, 1, 1), 0),
  )

  @Test
  fun parseQuickExpenseRecognizesSpendingCategoryAccountAndDate() {
    val result = parseQuickExpenseText("昨天 午饭 23.5 校园卡", categories, accounts, today)
    assertEquals(2350L, result?.amountCents)
    assertEquals(ExpenseKind.Spending, result?.kind)
    assertEquals(DefaultExpenseSubcategory.Lunch.id, result?.categoryId)
    assertEquals("acc-campus", result?.accountId)
    assertEquals(LocalDate.of(2026, 12, 6), result?.date)
    assertEquals("午饭", result?.note)
  }

  @Test
  fun parseQuickExpenseRecognizesIncomeAndAccountAlias() {
    val result = parseQuickExpenseText("助研津贴 +800 招行", categories, accounts, today)
    assertEquals(80000L, result?.amountCents)
    assertEquals(ExpenseKind.Income, result?.kind)
    assertEquals("acc-cmb", result?.accountId)
    assertEquals(today, result?.date)
    assertEquals("助研津贴", result?.note)
  }

  @Test
  fun parseQuickExpenseReturnsNullWithoutAmount() {
    assertNull(parseQuickExpenseText("今天吃了火锅", categories, accounts, today))
  }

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
