package cn.pxyb.mycontrol

import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseLedgerException
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.adjustAccountBalance
import cn.pxyb.mycontrol.data.assignUnlinkedExpenses
import cn.pxyb.mycontrol.data.balanceOf
import cn.pxyb.mycontrol.data.encodeExpenseBackup
import cn.pxyb.mycontrol.data.expenseBackupDocument
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.mergeBackup
import cn.pxyb.mycontrol.data.parseExpenseBackupDocument
import cn.pxyb.mycontrol.data.readExpenseBackup
import cn.pxyb.mycontrol.data.saveExpense
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ExpenseAccountsTest {
  private val opening = LocalDate.of(2026, 12, 1)
  private val bank = ExpenseAccount("a".repeat(32), "银行卡", ExpenseAccountType.DebitCard, opening, 10_000)
  private val wallet = ExpenseAccount("b".repeat(32), "微信零钱", ExpenseAccountType.Wallet, opening, 500)
  private val credit = ExpenseAccount("c".repeat(32), "信用卡", ExpenseAccountType.CreditCard, opening, -2_000)

  @Test
  fun balancesUseOpeningDateAndKeepTransfersAndAdjustmentsOutOfReports() {
    val old = ExpenseEntry(opening.minusDays(1), 5_000, "Food", "", backupId = "d".repeat(32))
    val template = ExpensePreset("e".repeat(32), "午饭", 2_000, "Food", accountId = wallet.id)
    val empty = ExpenseLedgerSnapshot(listOf(old), ExpenseLedgerSettings(
      templates = listOf(template), accounts = listOf(bank, wallet, credit),
    ))
    val snapshot = empty.assignUnlinkedExpenses(setOf(old.backupId), bank.id)
      .saveExpense(ExpenseEntry(opening, 800, "Food", "", accountId = bank.id))
      .saveExpense(ExpenseEntry(opening, 4_000, "Other", "", kind = ExpenseKind.Income, accountId = bank.id))
      .saveExpense(ExpenseEntry(opening, 2_000, "Other", "", kind = ExpenseKind.Transfer,
        accountId = bank.id, targetAccountId = wallet.id))
      .saveExpense(ExpenseEntry(opening, 1_000, "Other", "", kind = ExpenseKind.Transfer,
        accountId = bank.id, targetAccountId = credit.id))
      .adjustAccountBalance(wallet.id, opening, 2_450, "盘点")
    assertEquals(10_200L, snapshot.balanceOf(bank, opening))
    assertEquals(0L, snapshot.balanceOf(bank, opening.minusDays(1)))
    assertEquals(2_450L, snapshot.balanceOf(wallet, opening))
    assertEquals(-1_000L, snapshot.balanceOf(credit, opening))
    val summary = expenseLedgerSummary(snapshot.entries, opening, YearMonth.from(opening), null, "")
    assertEquals(800L, summary.monthCents)
    assertEquals(4_000L, summary.monthIncomeCents)
    assertEquals(listOf(ExpenseKind.Income, ExpenseKind.Spending), summary.entriesByDate.getValue(opening).map { it.kind })
    assertEquals(snapshot, readExpenseBackup(encodeExpenseBackup(snapshot).inputStream()))
  }

  @Test
  fun refundsCanCreditADifferentAccountAndLegacyBackupsStayUnlinked() {
    val base = ExpenseLedgerSnapshot(settings = ExpenseLedgerSettings(accounts = listOf(bank, wallet)))
    val purchase = base.saveExpense(ExpenseEntry(opening, 900, "Food", "", accountId = bank.id))
    val refund = purchase.saveExpense(ExpenseEntry(opening, 300, "Food", "", kind = ExpenseKind.Refund,
      parentBackupId = purchase.entries.single().backupId, accountId = wallet.id))
    assertEquals(9_100L, refund.balanceOf(bank, opening))
    assertEquals(800L, refund.balanceOf(wallet, opening))
    assertThrows(ExpenseLedgerException::class.java) {
      refund.saveExpense(ExpenseEntry(opening, 100, "Other", "", kind = ExpenseKind.Transfer,
        accountId = bank.id, targetAccountId = bank.id))
    }

    val legacy = ExpenseLedgerSnapshot(listOf(
      ExpenseEntry(opening, 150, "Food", "", backupId = "f".repeat(32), paymentMethod = "微信"),
    ))
    val file = expenseBackupDocument(legacy)
    assertEquals(2, file.getInt("version"))
    val restored = refund.mergeBackup(parseExpenseBackupDocument(file)).snapshot
    assertNull(restored.entries.first { it.backupId == "f".repeat(32) }.accountId)
    assertEquals(9_100L, restored.balanceOf(bank, opening))
    val month = YearMonth.from(opening)
    val bankDetails = expenseLedgerSummary(restored.entries, opening, month, null, "", bank.id)
    val unlinkedDetails = expenseLedgerSummary(restored.entries, opening, month, null, "", "")
    assertEquals(purchase.entries, bankDetails.entriesByDate.getValue(opening))
    assertEquals(legacy.entries, unlinkedDetails.entriesByDate.getValue(opening))
  }
}
