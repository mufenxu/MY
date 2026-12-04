package cn.pxyb.mycontrol

import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseBalanceCheck
import cn.pxyb.mycontrol.data.ExpenseCreditBill
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.ExpenseReceivable
import cn.pxyb.mycontrol.data.ExpenseReceivableKind
import cn.pxyb.mycontrol.data.creditBillRemaining
import cn.pxyb.mycontrol.data.expenseBackupDocument
import cn.pxyb.mycontrol.data.importExpenses
import cn.pxyb.mycontrol.data.parseExpenseBackupDocument
import cn.pxyb.mycontrol.data.receivablePaid
import cn.pxyb.mycontrol.data.removeExpense
import cn.pxyb.mycontrol.data.saveBalanceCheck
import cn.pxyb.mycontrol.data.saveCreditBill
import cn.pxyb.mycontrol.data.saveExpense
import cn.pxyb.mycontrol.data.saveReceivable
import cn.pxyb.mycontrol.data.searchExpenses
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpenseTrackingTest {
  private val day = LocalDate.of(2026, 11, 20)
  private val bank = ExpenseAccount("a".repeat(32), "储蓄卡", ExpenseAccountType.DebitCard, day, 50_000)
  private val card = ExpenseAccount("b".repeat(32), "信用卡", ExpenseAccountType.CreditCard, day, -5_000)
  private val initial = ExpenseLedgerSnapshot(settings = ExpenseLedgerSettings(accounts = listOf(bank, card)))

  @Test
  fun confirmedImportMatchKeepsTheManualRowAndBlocksDuplicateImport() {
    val original = initial.saveExpense(ExpenseEntry(day, 1200, "Food", "手记商户"), setOf("旅行"))
    val manual = original.entries.single()
    val source = "wechat:" + "f".repeat(64)
    val incoming = ExpenseEntry(day, 1200, "Other", "导入商户", sourceKey = source, accountId = bank.id)
    val result = original.importExpenses(listOf(incoming), mapOf(source to manual.backupId))
    assertEquals(0, result.added)
    assertEquals(1, result.matched)
    assertEquals(manual.copy(accountId = bank.id, sourceKey = source), result.snapshot.entries.single())
    assertEquals(1, result.snapshot.importExpenses(listOf(incoming)).skipped)
    assertEquals(setOf("旅行"), result.snapshot.settings.tracking?.tags?.get(manual.backupId))
  }

  @Test
  fun tracksReceiptsBillsAndBalanceChecksAcrossMonthsAndBackupRoundTrip() {
    val purchase = initial.saveExpense(ExpenseEntry(day, 6000, "Food", "旅行代垫", accountId = bank.id), setOf("旅行"))
    val item = ExpenseReceivable(purchase.entries.single().backupId, ExpenseReceivableKind.Advance, 5000, "同伴")
    val settlement = purchase.saveReceivable(item)
      .saveExpense(ExpenseEntry(day.plusDays(20), 3000, "Food", "", kind = ExpenseKind.Reimbursement,
        parentBackupId = item.expenseId, accountId = bank.id), setOf("旅行"))
      .saveExpense(ExpenseEntry(day, 1500, "Other", "", kind = ExpenseKind.Transfer, accountId = bank.id, targetAccountId = card.id))
    val payment = settlement.entries.first { it.kind == ExpenseKind.Transfer }
    val bill = ExpenseCreditBill("c".repeat(32), card.id, day, day.plusDays(10), 5000, 3, setOf(payment.backupId))
    val check = ExpenseBalanceCheck(bank.id, day.plusDays(10), 40_000)
    val snapshot = settlement.saveCreditBill(bill).saveBalanceCheck(check)
    assertEquals(3000L, snapshot.receivablePaid(item))
    assertEquals(3500L, snapshot.creditBillRemaining(bill))
    assertEquals(day.plusDays(7), bill.reminderDate())
    assertEquals(2, snapshot.searchExpenses("", "旅行").size)
    assertEquals(listOf(check), snapshot.settings.tracking?.balanceChecks)
    assertEquals(snapshot, parseExpenseBackupDocument(expenseBackupDocument(snapshot)))
    assertEquals(emptySet<String>(), snapshot.removeExpense(payment.backupId).settings.tracking?.creditBills?.single()?.paymentIds)
  }
}
