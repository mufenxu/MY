package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseBalanceCheck
import cn.pxyb.mycontrol.data.balanceOf
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.parseSignedExpenseCents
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
import java.time.YearMonth

internal fun LazyListScope.expenseMonthReview(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  month: YearMonth,
  onMonthChange: (YearMonth) -> Unit,
  onOpenUnlinked: (YearMonth) -> Unit,
  onOpenRecurring: (YearMonth) -> Unit,
  onOpenAccount: (String) -> Unit,
) {
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val cutoff = minOf(month.atEndOfMonth(), today)
  val allChecks = state.settings.tracking?.balanceChecks.orEmpty()
  val checks = allChecks.filter { it.month == month }.associateBy(ExpenseBalanceCheck::accountId)
  val unlinked = state.entries.count { YearMonth.from(it.date) == month && it.accountId == null }
  val bills = dueExpenseBills(state.settings, state.entries, cutoff).count { YearMonth.from(it.date) == month }
  val months = (state.entries.map { YearMonth.from(it.date) } + allChecks.map(ExpenseBalanceCheck::month) + listOf(currentMonth, month))
    .filter { it <= currentMonth }.distinct().sortedDescending()
  item(key = "month-review-controls") {
    AppPanel {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExpenseChoice("对账月份", month, months.map { it to it.toString() }, !state.busy, onSelect = onMonthChange)
        AppActionRow("未关联账户", subtitle = "$unlinked 笔", enabled = !state.busy && unlinked > 0,
          onClick = { onOpenUnlinked(month) })
        AppActionRow("待确认周期账单", subtitle = "$bills 笔", enabled = !state.busy && bills > 0,
          onClick = { onOpenRecurring(month) })
      }
    }
  }
  val accounts = state.settings.accounts.filter { it.openingDate <= cutoff && (!it.archived || it.id in checks) }
  if (accounts.isEmpty()) item { AppEmptyState(title = "这个月没有待核对的资金账户") }
  items(accounts, key = ExpenseAccount::id) { account ->
    val check = checks[account.id]
    val balance = remember(state.snapshot, account, cutoff, check) { state.snapshot.balanceOf(account, check?.date ?: cutoff) }
    val difference = check?.let { it.actualCents - balance }
    var editing by remember(month, account.id) { mutableStateOf(false) }
    AppPanel {
      AppActionRow(account.name,
        subtitle = "${check?.date ?: cutoff} · 账面 ¥${formatExpenseAmount(balance)}",
        enabled = !state.busy, onClick = { ledger.clearFeedback(); editing = true }, trailingContent = {
          Text(when (difference) {
            null -> "待核对"
            0L -> "已对平"
            else -> "差额 ¥${formatExpenseAmount(difference)}"
          })
        })
    }
    if (editing) ExpenseBalanceCheckForm(account, check, cutoff, state, ledger, onClose = {
      ledger.clearFeedback()
      editing = false
    }, onOpenAccount = { editing = false; onOpenAccount(account.id) })
  }
}

@Composable
private fun ExpenseBalanceCheckForm(
  account: ExpenseAccount,
  check: ExpenseBalanceCheck?,
  cutoff: LocalDate,
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  onClose: () -> Unit,
  onOpenAccount: () -> Unit,
) {
  var dateText by remember(account.id, check, cutoff) { mutableStateOf((check?.date ?: cutoff).toString()) }
  var input by remember(account.id, check, cutoff) { mutableStateOf(check?.actualCents?.let(::formatExpenseAmount).orEmpty()) }
  var adjusting by remember(account.id, cutoff) { mutableStateOf(false) }
  val firstDay = maxOf(account.openingDate, YearMonth.from(cutoff).atDay(1))
  val date = parseExpenseDate(dateText)?.takeIf { it in firstDay..cutoff }
  val actual = parseSignedExpenseCents(input)
  val balance = date?.let { state.snapshot.balanceOf(account, it) }
  val difference = if (actual != null && balance != null) actual - balance else null
  AppDialog(title = "核对 ${account.name}", size = AppDialogSize.Form, onDismissRequest = { if (!state.busy) onClose() }) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      ExpenseToolDateField("对账日期", dateText, cutoff, !state.busy, allowFuture = false,
        error = "请选择本月的有效日期。".takeIf { date == null }) { dateText = it }
      balance?.let { Text("当日账面余额 ¥${formatExpenseAmount(it)}", style = MaterialTheme.typography.bodyMedium) }
      AccountBalanceField("该日实际余额（元）", input, !state.busy) { input = it }
      difference?.let {
        Text(if (it == 0L) "账面与实际余额一致。" else "实际与账面相差 ¥${formatExpenseAmount(it)}")
      }
      state.error?.let { AppFeedbackBanner(it, type = AppFeedbackType.Error, onDismiss = ledger::clearFeedback) }
      ExpenseEditorButtons(onClose, state.busy, actual != null && date != null) {
        ledger.saveBalanceCheck(ExpenseBalanceCheck(account.id, requireNotNull(date), requireNotNull(actual)), onClose)
      }
      AppSecondaryButton("查看流水", onOpenAccount, Modifier.fillMaxWidth(), enabled = !state.busy, height = 40.dp)
      if (!account.archived && check != null && date == check.date && actual == check.actualCents && difference != 0L) {
        AppSecondaryButton("按已核对余额调账", { adjusting = true }, Modifier.fillMaxWidth(), enabled = !state.busy, height = 40.dp)
      }
    }
  }
  if (adjusting && check != null) {
    AppConfirmDialog("确认调账？", "将以 ${check.date} 的实际余额为准记录一笔余额调整。", "调账",
      icon = Icons.Outlined.AccountBalanceWallet, onDismiss = { adjusting = false }, onConfirm = {
        adjusting = false
        ledger.adjustAccount(account.id, check.date, check.actualCents, "月底对账调整", onClose)
      })
  }
}
