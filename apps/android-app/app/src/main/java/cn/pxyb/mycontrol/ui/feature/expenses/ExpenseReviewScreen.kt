package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseCreditBill
import cn.pxyb.mycontrol.data.ExpenseDraft
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseReceivable
import cn.pxyb.mycontrol.data.ExpenseReceivableKind
import cn.pxyb.mycontrol.data.ExpenseSearchFilter
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.receivablePaid
import cn.pxyb.mycontrol.data.searchExpenses
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSearchBar
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import java.time.YearMonth
import java.time.LocalDate

internal enum class ExpenseReviewSection(val label: String) {
  Search("查账"), Receivables("待收款"), Credit("信用卡账单"), MonthEnd("月底对账"),
}

@Composable
internal fun ExpenseReviewScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  padding: PaddingValues,
  onBack: () -> Unit,
  onOpenUnlinked: (YearMonth) -> Unit,
  onOpenRecurring: (YearMonth) -> Unit,
  onOpenAccount: (String) -> Unit,
) {
  val initialSection = rememberSaveable { state.reviewSection }
  val creditAccountId = rememberSaveable { state.reviewAccountId.orEmpty() }
  var section by rememberSaveable { mutableStateOf(initialSection) }
  var query by rememberSaveable { mutableStateOf(state.searchFilter.query) }
  var tag by rememberSaveable { mutableStateOf(state.searchFilter.tag) }
  var categoryId by rememberSaveable { mutableStateOf(state.searchFilter.categoryId) }
  var accountId by rememberSaveable { mutableStateOf(state.searchFilter.accountId) }
  var kind by rememberSaveable { mutableStateOf(state.searchFilter.kind) }
  var fromText by rememberSaveable { mutableStateOf(state.searchFilter.from?.toString().orEmpty()) }
  var throughText by rememberSaveable { mutableStateOf(state.searchFilter.through?.toString().orEmpty()) }
  var filtersOpen by rememberSaveable { mutableStateOf(false) }
  var monthText by rememberSaveable { mutableStateOf(minOf(state.reviewMonth, YearMonth.now()).toString()) }
  var receivableId by rememberSaveable { mutableStateOf(state.reviewExpenseId) }
  var draft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var creditBill by remember { mutableStateOf<ExpenseCreditBill?>(null) }
  val month = YearMonth.parse(monthText)
  val list = rememberLazyListState()
  val snapshot = state.snapshot
  val tracking = state.settings.tracking
  val categories = remember(state.settings.categories) { state.settings.allCategories() }
  val tags = remember(tracking?.tags) { tracking?.tags.orEmpty().values.flatten().distinct().sorted() }
  val from = parseExpenseDate(fromText.trim())
  val through = parseExpenseDate(throughText.trim())
  val reversed = from != null && through != null && from > through
  val datesValid = !reversed && (fromText.isBlank() || from != null) && (throughText.isBlank() || through != null)
  val filter = ExpenseSearchFilter(query, tag, categoryId, accountId, kind, from, through)
  val search = remember(snapshot, filter, section, datesValid) {
    if (section == ExpenseReviewSection.Search && datesValid) snapshot.searchExpenses(filter) else emptyList()
  }
  val searchTabs = initialSection in listOf(ExpenseReviewSection.Search, ExpenseReviewSection.Receivables)
  val creditName = state.settings.accounts.firstOrNull { it.id == creditAccountId }?.name
  val track: (ExpenseEntry) -> Unit = {
    receivableId = it.backupId
    section = ExpenseReviewSection.Receivables
  }
  AppSubPage(
    title = if (initialSection == ExpenseReviewSection.Credit && creditName != null) "$creditName · 信用卡账单"
      else initialSection.label,
    contentPadding = padding,
    onBack = onBack,
    listState = list,
    refreshing = state.refreshing,
    onRefresh = ledger::load,
    actions = {
      if (state.loaded && section == ExpenseReviewSection.Search) {
        ExpenseCsvExportAction(ledger, search, "MY-查账结果-${LocalDate.now()}.csv", !state.busy)
      }
    },
  ) {
    if (searchTabs) {
      item(key = "section") {
        AppSegmentedControl(listOf(ExpenseReviewSection.Search, ExpenseReviewSection.Receivables), section, {
          section = it
          ledger.clearFeedback()
          list.requestScrollToItem(0)
        }, ExpenseReviewSection::label, enabled = !state.busy)
      }
    }
    if (state.fileBusy) item(key = "csv-progress") { AppLoadingState("正在导出账目") }
    (state.fileError ?: state.message)?.let { message ->
      item(key = "csv-feedback") {
        AppFeedbackBanner(message,
          type = if (state.fileError == null) AppFeedbackType.Success else AppFeedbackType.Error,
          onDismiss = ledger::clearFeedback)
      }
    }
    if (state.error != null && draft == null && receivableId == null && creditBill == null) {
      item(key = "review-error") {
        AppFeedbackBanner(state.error, type = AppFeedbackType.Error,
          onRetry = if (!state.loaded) ledger::load else null, onDismiss = ledger::clearFeedback)
      }
    }
    if (!state.loaded) {
      if (state.error == null) item { AppLoadingState("正在读取账本") }
    } else when (section) {
      ExpenseReviewSection.Search -> {
        item(key = "search") {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSearchBar(query, { query = it }, placeholder = "搜索备注、分类、账户或标签")
            val active = listOf(tag, categoryId, accountId, kind).count { it != null } +
              if (fromText.isNotBlank() || throughText.isNotBlank()) 1 else 0
            val filterLabel = if (filtersOpen) "收起筛选" else if (active > 0) "筛选 · 已选 $active 项" else "筛选"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              AppSecondaryButton(filterLabel, { filtersOpen = !filtersOpen }, Modifier.weight(1f), height = 36.dp, compact = true)
              if (active > 0) {
                AppSecondaryButton("清除筛选", {
                  tag = null
                  categoryId = null
                  accountId = null
                  kind = null
                  fromText = ""
                  throughText = ""
                }, Modifier.weight(1f), height = 36.dp, compact = true)
              }
            }
            if (filtersOpen) {
              AppTextField(fromText, { fromText = it.take(10) }, label = "开始日期（含）", placeholder = "YYYY-MM-DD",
                errorMessage = "请输入有效日期。".takeIf { fromText.isNotBlank() && from == null })
              AppTextField(throughText, { throughText = it.take(10) }, label = "结束日期（含）", placeholder = "YYYY-MM-DD",
                errorMessage = when {
                  reversed -> "结束日期不能早于开始日期。"
                  throughText.isNotBlank() && through == null -> "请输入有效日期。"
                  else -> null
                })
              ExpenseChoice("类型", kind, listOf(null to "全部类型") + ExpenseKind.entries.map {
                it to when (it) {
                  ExpenseKind.BalanceIncrease -> "余额调增"
                  ExpenseKind.BalanceDecrease -> "余额调减"
                  else -> it.label
                }
              }, !state.busy) { kind = it }
              ExpenseCategoryChoice(categories, categoryId, !state.busy, allLabel = "全部分类", showArchived = true) {
                categoryId = it.ifEmpty { null }
              }
              if (state.settings.accounts.isNotEmpty() || accountId != null) {
                ExpenseChoice("账户", accountId,
                  listOf(null to "全部账户", "" to "未关联账户") + state.settings.accounts.map { it.id to it.name },
                  !state.busy) { accountId = it }
              }
              if (tags.isNotEmpty() || tag != null) {
                ExpenseChoice("项目标签", tag, listOf(null to "全部标签") + tags.map { it to it }, !state.busy) { tag = it }
              }
            } else if (fromText.isNotBlank() || throughText.isNotBlank()) {
              Text("${fromText.ifBlank { "不限起始" }} 至 ${throughText.ifBlank { "不限结束" }}",
                style = MaterialTheme.typography.bodySmall)
            }
            Text("${search.size} 笔 · 净支出 ¥${formatExpenseAmount(search.sumOf(ExpenseEntry::netCents))}",
              style = MaterialTheme.typography.bodySmall)
          }
        }
        if (search.isEmpty()) item {
          AppEmptyState(title = if (datesValid) "没有符合条件的账目" else "请检查日期范围")
        }
        items(search, key = ExpenseEntry::backupId) { entry ->
          val entryTags = tracking?.tags?.get(entry.backupId).orEmpty()
          val category = categories.firstOrNull { it.id == entry.categoryId }
            ?.takeIf { entry.kind == ExpenseKind.Spending || entry.kind.isReturn }
          val categoryLabel = category?.let { categories.expenseCategoryLabel(it.id) }
          val title = entry.note.ifBlank { categoryLabel ?: entry.kind.label }
          AppPanel {
            AppActionRow(title,
              subtitle = (listOfNotNull(entry.date.toString(), entry.kind.label, categoryLabel?.takeUnless { it == title }) +
                entryTags).joinToString(" · "),
              enabled = !state.busy, onClick = { ledger.clearFeedback(); draft = ExpenseDraft(original = entry) },
              leadingContent = category?.let { { ExpenseCategoryIcon(it.id, it.label, it.parentId) } },
              trailingContent = { ExpenseMoney(entry.amountCents) })
          }
        }
      }
      ExpenseReviewSection.Receivables -> expenseReceivableList(state, onOpen = { entry ->
        ledger.clearFeedback()
        receivableId = entry
      }, onSearch = { section = ExpenseReviewSection.Search })
      ExpenseReviewSection.Credit -> expenseCreditBills(state, creditAccountId) {
        ledger.clearFeedback()
        creditBill = it
      }
      ExpenseReviewSection.MonthEnd -> expenseMonthReview(state, ledger, month, { monthText = it.toString() },
        onOpenUnlinked, onOpenRecurring, onOpenAccount)
    }
  }

  if (state.loaded && section == ExpenseReviewSection.Credit) creditBill?.let {
    ExpenseCreditBillForm(it, state, ledger) { ledger.clearFeedback(); creditBill = null }
  }

  if (state.loaded && section == ExpenseReviewSection.Receivables) {
    val id = receivableId
    val expense = state.entries.firstOrNull { it.backupId == id && it.kind == ExpenseKind.Spending }
    if (expense != null) {
      val existing = tracking?.receivables?.firstOrNull { it.expenseId == id }
      ExpenseReceivableForm(expense, existing, state, ledger, onClose = {
        ledger.clearFeedback()
        receivableId = null
      }) { remaining ->
        receivableId = null
        draft = ExpenseDraft(
          amount = formatExpenseAmount(remaining), categoryId = expense.categoryId,
          legacyPaymentMethod = expense.paymentMethod, accountId = expense.accountId,
          kind = ExpenseKind.Reimbursement, parentBackupId = expense.backupId,
        )
      }
    }
  }
  draft?.let {
    ExpenseRecordDialog(it, state, categories, ledger,
      onChange = { next -> draft = next }, onClose = { draft = null }, onTrackReceivable = track)
  }
}

private fun LazyListScope.expenseReceivableList(
  state: ExpenseLedgerUiState,
  onOpen: (String) -> Unit,
  onSearch: () -> Unit,
) {
  val snapshot = state.snapshot
  val receivables = state.settings.tracking?.receivables.orEmpty()
  val paidByExpense = snapshot.entries.filter { it.kind == ExpenseKind.Reimbursement }
    .groupingBy(ExpenseEntry::parentBackupId).fold(0L) { total, entry -> total + entry.amountCents }
  val originals = snapshot.entries.associateBy(ExpenseEntry::backupId)
  if (receivables.isEmpty()) item {
    AppEmptyState(title = "还没有待收款", detail = "在支出详情中标记待报销或代垫。",
      actionText = "查找原支出", onAction = onSearch)
  }
  items(
    receivables.sortedBy { (paidByExpense[it.expenseId] ?: 0L) >= it.expectedCents },
    key = ExpenseReceivable::expenseId,
    contentType = { "receivable" },
  ) { item ->
    val paid = paidByExpense[item.expenseId] ?: 0L
    val remaining = (item.expectedCents - paid).coerceAtLeast(0L)
    val name = item.note.ifBlank { originals[item.expenseId]?.note?.takeIf(String::isNotBlank) ?: item.kind.label }
    AppPanel {
      AppActionRow(name, subtitle = "${item.kind.label} · 已收 ¥${formatExpenseAmount(paid)}",
        enabled = !state.busy, onClick = { onOpen(item.expenseId) }, trailingContent = {
          Text(if (remaining == 0L) "已收齐" else "待收 ¥${formatExpenseAmount(remaining)}")
        })
    }
  }
}

@Composable
private fun ExpenseReceivableForm(
  expense: ExpenseEntry,
  existing: ExpenseReceivable?,
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  onClose: () -> Unit,
  onReceive: (Long) -> Unit,
) {
  var kind by remember(expense.backupId) { mutableStateOf(existing?.kind ?: ExpenseReceivableKind.Reimbursement) }
  var amount by remember(expense.backupId) {
    mutableStateOf(formatExpenseAmount(existing?.expectedCents ?: expense.amountCents))
  }
  var note by remember(expense.backupId) { mutableStateOf(existing?.note.orEmpty()) }
  var removing by remember(expense.backupId) { mutableStateOf(false) }
  val cents = parseExpenseCents(amount)
  val alreadyPaid = existing?.let(state.snapshot::receivablePaid) ?: 0L
  val room = expense.amountCents - state.entries.filter { it.parentBackupId == expense.backupId }.sumOf(ExpenseEntry::amountCents)
  val remaining = ((existing?.expectedCents ?: 0L) - alreadyPaid).coerceIn(0L, room.coerceAtLeast(0L))

  AppDialog(title = "管理待收款", size = AppDialogSize.Form, onDismissRequest = { if (!state.busy) onClose() }) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("原支出 ${expense.date} · ¥${formatExpenseAmount(expense.amountCents)}", style = MaterialTheme.typography.bodyMedium)
      ExpenseChoice("类型", kind, ExpenseReceivableKind.entries.map { it to it.label }, !state.busy) { kind = it }
      ExpenseAmountField(amount, !state.busy) { amount = it }
      AppTextField(note, { note = it.take(80) }, label = "对象或事由（选填）", enabled = !state.busy)
      if (existing != null) {
        Text("已收 ¥${formatExpenseAmount(alreadyPaid)} · 剩余 ¥${formatExpenseAmount((existing.expectedCents - alreadyPaid).coerceAtLeast(0L))}")
        if (remaining > 0L) {
          AppSecondaryButton("登记一笔到账", enabled = !state.busy, modifier = Modifier.fillMaxWidth(), height = 40.dp,
            onClick = { onReceive(remaining) })
        }
      }
      state.error?.let { AppFeedbackBanner(it, type = AppFeedbackType.Error, onDismiss = ledger::clearFeedback) }
      ExpenseEditorButtons(onClose, state.busy, cents != null && cents <= expense.amountCents) {
        ledger.saveReceivable(ExpenseReceivable(expense.backupId, kind, requireNotNull(cents), note.trim()), onClose)
      }
      if (existing != null) {
        AppSecondaryButton("移除待收标记", { removing = true }, Modifier.fillMaxWidth(), enabled = !state.busy, height = 40.dp)
      }
    }
  }
  if (removing) {
    AppConfirmDialog("移除待收标记？", "已登记的支出和到账流水会保留。", "移除",
      icon = Icons.Outlined.DeleteOutline, onDismiss = { removing = false }, onConfirm = {
        removing = false
        ledger.removeReceivable(expense.backupId, onClose)
      })
  }
}
