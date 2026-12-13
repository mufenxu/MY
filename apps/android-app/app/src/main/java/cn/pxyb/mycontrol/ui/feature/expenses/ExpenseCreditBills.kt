package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseCreditBill
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.creditBillRemaining
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.pays
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import java.time.LocalDate

internal fun LazyListScope.expenseCreditBills(
  state: ExpenseLedgerUiState, accountId: String?, onEdit: (ExpenseCreditBill) -> Unit,
) {
  val today = LocalDate.now()
  val cards = state.settings.accounts.filter { it.type == ExpenseAccountType.CreditCard && it.id == accountId }
  val bills = state.settings.tracking?.creditBills.orEmpty().filter { it.accountId == accountId }
  val active = cards.firstOrNull { !it.archived }
  if (active != null) {
    item(key = "new-credit-bill") {
      AppButton("录入信用卡账单", modifier = Modifier.fillMaxWidth(), enabled = !state.busy, onClick = {
        onEdit(ExpenseCreditBill(newExpenseId(), active.id, today, today, 0, 3))
      })
    }
  }
  if (bills.isEmpty()) {
    item(key = "empty-credit-bills") {
      AppEmptyState(title = "还没有信用卡账单",
        detail = if (active == null) "此账户当前不可录入账单。" else "录入账单后可关联还款转账。")
    }
  }
  val names = cards.associate { it.id to it.name }
  val remaining = bills.associate { it.id to state.snapshot.creditBillRemaining(it) }
  items(
    bills.sortedWith(compareBy({ remaining[it.id] == 0L }, { it.dueDate })),
    key = ExpenseCreditBill::id,
    contentType = { "credit-bill" },
  ) { bill ->
    val due = remaining.getValue(bill.id)
    val detail = when {
      due == 0L -> "已还清"
      bill.dueDate < today -> "已逾期"
      bill.reminderDays == null -> "还款日 ${bill.dueDate}"
      else -> "还款日 ${bill.dueDate} · 提醒 ${bill.reminderDate()}"
    }
    AppPanel {
      AppActionRow(names[bill.accountId].orEmpty(), subtitle = "${bill.statementDate} 账单 · $detail",
        enabled = !state.busy, onClick = { onEdit(bill) }, trailingContent = {
          Text(if (due == 0L) "已还清" else "待还 ¥${formatExpenseAmount(due)}")
        })
    }
  }
}

@Composable
internal fun ExpenseCreditBillForm(
  bill: ExpenseCreditBill,
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  onClose: () -> Unit,
) {
  val today = LocalDate.now()
  val cards = state.settings.accounts.filter { it.type == ExpenseAccountType.CreditCard }
  var accountId by remember(bill.id) { mutableStateOf<String?>(bill.accountId) }
  var statement by remember(bill.id) { mutableStateOf(bill.statementDate.toString()) }
  var due by remember(bill.id) { mutableStateOf(bill.dueDate.toString()) }
  var amount by remember(bill.id) { mutableStateOf(bill.amountCents.takeIf { it > 0L }?.let(::formatExpenseAmount).orEmpty()) }
  var reminder by remember(bill.id) { mutableStateOf(bill.reminderDays) }
  var links by remember(bill.id) { mutableStateOf(bill.paymentIds) }
  var deleting by remember(bill.id) { mutableStateOf(false) }
  val statementDate = parseExpenseDate(statement)?.takeIf { it <= today }
  val dueDate = parseExpenseDate(due)?.takeIf { statementDate != null && it >= statementDate }
  val cents = parseExpenseCents(amount)
  val taken = state.settings.tracking?.creditBills.orEmpty().filterNot { it.id == bill.id }.flatMap { it.paymentIds }.toSet()
  val eligible = if (statementDate != null && accountId != null) state.entries.filter {
    it.backupId !in taken && it.pays(bill.copy(accountId = requireNotNull(accountId), statementDate = statementDate))
  } else emptyList()
  val chosen = eligible.filter { it.backupId in links }
  val choices = eligible.filterNot { it.backupId in links }
  val paid = chosen.sumOf(ExpenseEntry::amountCents)
  val existing = bill.amountCents > 0
  val names = state.settings.accounts.associate { it.id to it.name }
  val reminders = listOf(null to "关闭", 0 to "当天", 1 to "提前 1 天", 3 to "提前 3 天", 7 to "提前 7 天")
  AppDialog(title = if (existing) "编辑信用卡账单" else "录入信用卡账单", size = AppDialogSize.Form,
    onDismissRequest = { if (!state.busy) onClose() }) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      ExpenseAccountChoice("信用卡", cards, accountId, !state.busy, optional = false) {
        accountId = it
        links = emptySet()
      }
      ExpenseToolDateField("账单日", statement, today, !state.busy, allowFuture = false,
        error = "请选择今天或更早的日期。".takeIf { statementDate == null }) { statement = it }
      ExpenseToolDateField("还款日", due, today, !state.busy, allowFuture = true,
        error = "还款日不能早于账单日。".takeIf { dueDate == null }) { due = it }
      ExpenseAmountField(amount, !state.busy) { amount = it }
      ExpenseChoice("还款提醒", reminder, reminders, !state.busy) { reminder = it }
      if (choices.isNotEmpty()) {
        ExpenseChoice("关联还款转账", null, choices.map { entry ->
          entry.backupId to "${entry.date} · ${names[entry.accountId].orEmpty()} · ¥${formatExpenseAmount(entry.amountCents)}"
        }, !state.busy) { links = links + it }
      }
      chosen.forEach { entry ->
        AppActionRow("转账 ¥${formatExpenseAmount(entry.amountCents)}", subtitle = "${entry.date} · 点按取消关联",
          enabled = !state.busy, onClick = { links = links - entry.backupId })
      }
      if (cents != null) {
        Text("已关联 ¥${formatExpenseAmount(paid)} · 待还 ¥${formatExpenseAmount((cents - paid).coerceAtLeast(0L))}",
          style = MaterialTheme.typography.bodyMedium)
      }
      state.error?.let { AppFeedbackBanner(it, type = AppFeedbackType.Error, onDismiss = ledger::clearFeedback) }
      ExpenseEditorButtons(onClose, state.busy, accountId != null && statementDate != null && dueDate != null && cents != null) {
        ledger.saveCreditBill(bill.copy(accountId = requireNotNull(accountId), statementDate = requireNotNull(statementDate),
          dueDate = requireNotNull(dueDate), amountCents = requireNotNull(cents), reminderDays = reminder,
          paymentIds = chosen.mapTo(LinkedHashSet(), ExpenseEntry::backupId)), onClose)
      }
      if (existing) {
        AppSecondaryButton("删除账单", { deleting = true }, Modifier.fillMaxWidth(), enabled = !state.busy, height = 40.dp)
      }
    }
  }
  if (deleting) {
    AppConfirmDialog("删除信用卡账单？", "关联的还款转账会保留在账户流水。", "删除",
      icon = Icons.Outlined.DeleteOutline, danger = true, onDismiss = { deleting = false }, onConfirm = {
        deleting = false
        ledger.removeCreditBill(bill.id, onClose)
      })
  }
}
