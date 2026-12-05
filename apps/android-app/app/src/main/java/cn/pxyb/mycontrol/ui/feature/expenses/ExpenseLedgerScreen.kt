package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAmountCalculation
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.calculateExpenseAmount
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseBudgetUsage
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseMonthTrend
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.parseSignedExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseTags
import cn.pxyb.mycontrol.data.validExpenseTags
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.dialog.AppDialogSize
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppGroupedCard
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSearchBar
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.picker.AppDatePickerModal
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal data class ExpenseDraft(
  val original: ExpenseEntry? = null,
  val amount: String = original?.let { formatExpenseAmount(it.amountCents) }.orEmpty(),
  val date: String = (original?.date ?: LocalDate.now()).toString(),
  val categoryId: String? = original?.categoryId,
  val note: String = original?.note.orEmpty(),
  val legacyPaymentMethod: String = original?.paymentMethod.orEmpty(),
  val kind: ExpenseKind = original?.kind ?: ExpenseKind.Spending,
  val parentBackupId: String? = original?.parentBackupId,
  val sourceKey: String? = original?.sourceKey,
  val accountId: String? = original?.accountId,
  val targetAccountId: String? = original?.targetAccountId,
  val tagText: String? = null,
)

private enum class ExpenseView(val label: String) {
  Details("明细"),
  Categories("分类汇总"),
}

private enum class ExpenseHomeView(val label: String) {
  Timeline("最近流水"),
  Calendar("记账日历"),
}

@Composable
internal fun ExpenseLedgerScreen(
  state: ExpenseLedgerUiState,
  contentPadding: PaddingValues,
  onBack: () -> Unit,
  onRetry: () -> Unit,
  onSave: (ExpenseEntry, Set<String>, () -> Unit) -> Unit,
  onDelete: (String) -> Unit,
  onExportBackup: (Uri) -> Unit,
  onRestoreBackup: (Uri) -> Unit,
  onClearFeedback: () -> Unit,
  onOpenTools: (ExpenseTool, YearMonth) -> Unit,
  onOpenMonthDetails: (YearMonth) -> Unit,
  onOpenAccounts: () -> Unit,
  onOpenReview: (ExpenseReviewSection, YearMonth, String?) -> Unit,
  reportMonth: YearMonth? = null,
) {
  var draft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var selectedMonth by rememberSaveable { mutableStateOf(reportMonth?.toString()) }
  var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
  var trendDateFilter by rememberSaveable { mutableStateOf<String?>(null) }
  var view by rememberSaveable { mutableStateOf(ExpenseView.Details) }
  var homeView by rememberSaveable { mutableStateOf(ExpenseHomeView.Timeline) }
  var category by rememberSaveable { mutableStateOf<String?>(null) }
  var accountFilter by rememberSaveable { mutableStateOf<String?>(null) }
  var noteQuery by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val feedback = LocalAppFeedback.current
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val month = selectedMonth?.let(YearMonth::parse) ?: currentMonth
  val showMonthDetails = reportMonth != null
  val trendDate = trendDateFilter?.let(LocalDate::parse)
  val date = expenseCalendarDate(month, today, selectedDay?.let(LocalDate::parse))
  val recordDate = if (showMonthDetails || homeView == ExpenseHomeView.Calendar) date else today
  val canRecord = !state.busy && !recordDate.isAfter(today)
  val settings = state.settings
  val categories = remember(settings.categories) { settings.allCategories() }
  val accountNames = remember(settings.accounts) { settings.accounts.associate { it.id to it.name } }
  val months = remember(state.entries, settings.budgets, currentMonth, month) {
    val available = settings.budgets.mapTo(mutableSetOf(currentMonth, month)) { it.month }
    state.entries.filterNot { it.kind.accountOnly }.mapTo(available) { YearMonth.from(it.date) }.sortedDescending()
  }
  val summary = remember(state.entries, today, month, category, noteQuery, accountFilter) {
    expenseLedgerSummary(state.entries, today, month, category, noteQuery, accountFilter)
  }
  val dailyNet = remember(summary.entriesByDate) {
    summary.entriesByDate.mapValues { (_, entries) -> entries.sumOf(ExpenseEntry::netCents) }
  }
  val due = remember(settings, state.entries, today) { dueExpenseBills(settings, state.entries, today) }
  val budgets = remember(settings, summary, month) { expenseBudgetUsage(settings, summary, month) }
  val openEditor: (ExpenseEntry?) -> Unit = { entry ->
    onClearFeedback()
    draft = if (entry == null) ExpenseDraft(date = recordDate.toString()) else ExpenseDraft(original = entry)
  }
  fun selectMonth(next: YearMonth) {
    selectedMonth = next.takeUnless { it == currentMonth }?.toString()
    selectedDay = null
    trendDateFilter = null
    category = null
    accountFilter = null
    noteQuery = ""
  }

  AppSubPage(
    title = if (showMonthDetails) "月度明细" else "记账",
    contentPadding = contentPadding,
    onBack = onBack,
    listState = listState,
    refreshing = state.refreshing,
    onRefresh = onRetry.takeIf { state.loaded },
    actions = {
      if (state.loaded) {
        AppHeaderIconButton(Icons.Outlined.Add, "记一笔", onClick = { openEditor(null) }, enabled = canRecord)
        AppHeaderIconButton(
          Icons.Outlined.Settings, "账本工具",
          onClick = { onOpenTools(ExpenseTool.Templates, month) }, enabled = !state.busy,
        )
        ExpenseBackupAction(
          today = today,
          enabled = !state.busy,
          onExport = {
            listState.requestScrollToItem(0)
            onExportBackup(it)
          },
          onRestore = {
            listState.requestScrollToItem(0)
            onRestoreBackup(it)
          },
        )
      }
    },
  ) {
    if (!state.loaded && state.error == null) {
      item { AppLoadingState("正在读取账本") }
    }
    if (state.fileBusy) {
      item(key = "backup-progress") { AppLoadingState("正在处理账本文件") }
    }
    (state.fileError ?: state.message)?.let { feedback ->
      item(key = "backup-feedback") {
        AppFeedbackBanner(
          message = feedback,
          type = if (state.fileError != null) AppFeedbackType.Error else AppFeedbackType.Success,
          onDismiss = onClearFeedback,
        )
      }
    }
    state.error?.takeIf { !state.loaded || draft == null }?.let { error ->
      item(key = "error") {
        AppFeedbackBanner(
          message = error,
          type = AppFeedbackType.Error,
          onRetry = if (!state.loaded) onRetry else null,
          showCloseButton = state.loaded,
          onDismiss = onClearFeedback,
        )
      }
    }
    if (state.loaded && !showMonthDetails) {
      if (homeView == ExpenseHomeView.Timeline) {
        item(key = "home-month") {
          ExpenseHomeMonthSummary(
            month, currentMonth, today, summary, categories, enabled = !state.busy, onMonthChange = ::selectMonth,
          )
        }
        item(key = "home-actions") {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(
              "记一笔", onClick = { openEditor(null) }, modifier = Modifier.weight(1f),
              icon = Icons.Outlined.Add, enabled = canRecord,
            )
            AppSecondaryButton(
              "月度明细", onClick = { onOpenMonthDetails(month) }, modifier = Modifier.weight(1f),
              enabled = !state.busy,
            )
          }
        }
      }
      item(key = "home-view") {
        AppSegmentedControl(
          ExpenseHomeView.entries, homeView, { homeView = it; listState.requestScrollToItem(0) },
          ExpenseHomeView::label, enabled = !state.busy,
        )
      }
      if (homeView == ExpenseHomeView.Calendar) {
        val dayEntries = summary.entriesByDate[date].orEmpty()
        item(key = "calendar") {
          ExpenseCalendarMonth(
            month, today, date, dailyNet, enabled = !state.busy,
            onMonthChange = ::selectMonth,
            onDateChange = { selectedDay = it.toString() },
          )
        }
        item(key = "calendar-month-total") {
          ExpenseCalendarMonthTotal(summary.monthCents, enabled = !state.busy) { onOpenMonthDetails(month) }
        }
        item(key = "calendar-record") {
          ExpenseCalendarRecordButton(date, enabled = canRecord) { openEditor(null) }
        }
        item(key = "calendar-day-title") {
          ExpenseDayHeading(date, today, dailyNet[date] ?: 0L)
        }
        if (dayEntries.isEmpty()) {
          item(key = "calendar-empty-day") {
            AppEmptyState(title = if (date.isAfter(today)) "到了这一天就可以记账" else "当天还没有账目")
          }
        }
        items(dayEntries, key = ExpenseEntry::backupId) { entry ->
          AppPanel {
            ExpenseLedgerEntry(entry, categories, accountNames, enabled = !state.busy) { openEditor(entry) }
          }
        }
      } else {
        val recentEntries = summary.entriesByDate.entries.sortedByDescending { it.key }.asSequence()
          .flatMap { it.value.asSequence() }.take(8).groupBy(ExpenseEntry::date)
        if (recentEntries.isEmpty()) {
          item(key = "home-empty") {
            AppEmptyState(title = "这个月还没有账目", icon = Icons.AutoMirrored.Outlined.ReceiptLong)
          }
        }
        recentEntries.forEach { (entryDate, entries) ->
          item(key = "recent-$entryDate") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              ExpenseDayHeading(entryDate, today, dailyNet.getValue(entryDate))
              AppGroupedCard {
                entries.forEachIndexed { index, entry ->
                  key(entry.backupId) {
                    if (index > 0) AppDivider(paddingStart = 68.dp)
                    ExpenseLedgerEntry(entry, categories, accountNames, enabled = !state.busy) { openEditor(entry) }
                  }
                }
              }
            }
          }
        }
      }
      item(key = "account-and-review") {
        AppGroupedCard {
          AppActionRow(
            title = "资金账户",
            subtitle = "尚未添加账户".takeIf { settings.accounts.isEmpty() },
            icon = Icons.Outlined.AccountBalanceWallet, enabled = !state.busy, onClick = onOpenAccounts,
          )
          AppDivider(paddingStart = 52.dp)
          AppActionRow(
            title = "查账与对账",
            icon = Icons.Outlined.Search, enabled = !state.busy,
            onClick = { onOpenReview(ExpenseReviewSection.Search, month, null) },
          )
        }
      }
    }
    if (state.loaded && due.isNotEmpty()) {
      item(key = "due-bills") {
        AppPanel {
          AppActionRow(
            title = "周期账单 · ${due.size} 笔待确认",
            subtitle = "${due.first().date} · ${due.first().plan.preset.name}",
            enabled = !state.busy,
            onClick = { onOpenTools(ExpenseTool.Recurring, month) },
          )
        }
      }
    }
    if (state.loaded && showMonthDetails) {
      item(key = "summary") {
        ExpenseMonthSummary(month, months, currentMonth, summary, enabled = !state.busy, onMonthChange = ::selectMonth)
      }
      item(key = "month-review") {
        AppPanel {
          AppActionRow("月底对账", enabled = !state.busy,
            onClick = { onOpenReview(ExpenseReviewSection.MonthEnd, month, null) })
        }
      }
      if (summary.categoryTotals.isNotEmpty()) {
        item(key = "trend") {
          val trend = remember(state.entries, month, today) { expenseMonthTrend(state.entries, month, today) }
          ExpenseMonthTrendPanel(month, trend, enabled = !state.busy) {
            trendDateFilter = it.toString()
            view = ExpenseView.Details
          }
        }
      }
      if (budgets.isNotEmpty()) {
        item(key = "budgets") {
          ExpenseBudgetSummary(budgets, categories, settings.budgetWarnings) { onOpenTools(ExpenseTool.Budgets, month) }
        }
      }
      if (summary.categoryTotals.isNotEmpty()) {
        item(key = "view") {
          AppSegmentedControl(ExpenseView.entries, view, { view = it }, ExpenseView::label)
        }
      }
      if (summary.categoryTotals.isEmpty() && summary.monthIncomeCents == 0L) {
        item(key = "empty-month") {
          AppEmptyState(
            title = "这个月还没有账目",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            actionText = if (canRecord) "记一笔" else null,
            onAction = if (canRecord) ({ openEditor(null) }) else null,
          )
        }
      } else if (view == ExpenseView.Categories && summary.categoryTotals.isNotEmpty()) {
        item(key = "categories") {
          ExpenseCategorySummary(summary, categories) {
            category = it
            trendDateFilter = null
            accountFilter = null
            noteQuery = ""
            view = ExpenseView.Details
          }
        }
      } else {
        item(key = "filters") {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSearchBar(
              query = noteQuery,
              onQueryChange = { noteQuery = it },
              placeholder = "搜索这个月的备注",
            )
            trendDate?.let {
              AppSecondaryButton("${expenseDayLabel(it)} · 显示整月", onClick = { trendDateFilter = null })
            }
            category?.let { filter ->
              AppSecondaryButton("${categories.expenseCategoryLabel(filter)} · 清除筛选", onClick = { category = null })
            }
            if (settings.accounts.isNotEmpty()) {
              ExpenseChoice(
                "账户筛选", accountFilter,
                listOf(null to "全部账户", "" to "未关联账户") + settings.accounts.map {
                  it.id to if (it.archived) "${it.name} · 已归档" else it.name
                },
                onSelect = { accountFilter = it },
              )
            }
          }
        }
        val detailDates = if (trendDate == null) summary.entriesByDate
          else summary.entriesByDate.filterKeys { it == trendDate }
        if (detailDates.isEmpty()) {
          item(key = "no-results") {
            AppEmptyState(title = "没有符合条件的账目")
          }
        }
        detailDates.forEach { (entryDate, entries) ->
          item(key = "day-$entryDate") {
            ExpenseDayHeading(entryDate, today, dailyNet.getValue(entryDate))
          }
          items(entries, key = ExpenseEntry::backupId) { entry ->
            AppPanel {
              ExpenseLedgerEntry(entry, categories, accountNames, enabled = !state.busy) { openEditor(entry) }
            }
          }
        }
      }
    }
  }

  draft?.let { current ->
    ExpenseRecordDialog(
      draft = current,
      state = state,
      categories = categories,
      onSave = onSave,
      onDelete = onDelete,
      onClearFeedback = onClearFeedback,
      onChange = { draft = it },
      onClose = { draft = null },
      onTrackReceivable = { entry -> onOpenReview(ExpenseReviewSection.Receivables, YearMonth.from(entry.date), entry.backupId) },
      onSaved = { entry ->
        if (entry.kind == ExpenseKind.Transfer) feedback.show("已记录转账，可在资金账户查看。", false)
        selectMonth(YearMonth.from(entry.date))
        selectedDay = entry.date.toString()
        view = ExpenseView.Details
        listState.requestScrollToItem(0)
      },
    )
  }
}

@Composable
internal fun ExpenseRecordDialog(
  draft: ExpenseDraft,
  state: ExpenseLedgerUiState,
  categories: List<ExpenseCategory>,
  onSave: (ExpenseEntry, Set<String>, () -> Unit) -> Unit,
  onDelete: (String) -> Unit,
  onClearFeedback: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)? = null,
  onSaved: (ExpenseEntry) -> Unit = {},
) {
  var pendingDelete by remember { mutableStateOf<ExpenseEntry?>(null) }
  val today = LocalDate.now()
  val original = state.entries.firstOrNull { it.backupId == draft.parentBackupId }
    ?: draft.original?.takeIf { it.kind == ExpenseKind.Spending }
  val remaining = original?.let { purchase ->
    purchase.amountCents - state.entries.asSequence()
      .filter { it.parentBackupId == purchase.backupId && it.backupId != draft.original?.backupId }
      .sumOf(ExpenseEntry::amountCents)
  }
  val close = {
    onClearFeedback()
    onClose()
  }
  key(draft.original?.backupId, draft.parentBackupId) {
    val title = when {
      draft.original != null -> "编辑${draft.kind.label}"
      draft.kind.isReturn -> "登记退款或报销"
      else -> "记一笔"
    }
    ExpenseEditor(
      title = title,
      draft = draft.copy(tagText = draft.tagText
          ?: state.settings.tracking?.tags?.get(draft.original?.backupId)?.joinToString("，").orEmpty()),
      today = today,
      categories = categories,
      templates = state.settings.templates,
      accounts = state.settings.accounts,
      linkedPurchase = original,
      returnRemaining = remaining,
      busy = state.busy,
      error = state.error,
      onClearError = onClearFeedback,
      onChange = onChange,
      onClose = close,
      onSave = { entry, tags ->
          onSave(entry, tags) {
            close()
            onSaved(entry)
          }
      },
      onDelete = { pendingDelete = draft.original },
      onTrackReceivable = onTrackReceivable?.let { track ->
          { entry -> close(); track(entry) }
      },
      onRegisterReturn = { purchase, kind ->
          onClearFeedback()
          onChange(ExpenseDraft(
            categoryId = purchase.categoryId, legacyPaymentMethod = purchase.paymentMethod,
            kind = kind, parentBackupId = purchase.backupId, accountId = purchase.accountId,
            amount = remaining?.takeIf { it > 0 }?.let(::formatExpenseAmount).orEmpty(),
          ))
      },
    )
  }
  pendingDelete?.let { entry ->
    val description = entry.note.ifBlank { entry.kind.label }
    AppConfirmDialog(
      title = "删除这笔${entry.kind.label}？",
      detail = "${entry.date} · $description · ¥${formatExpenseAmount(entry.amountCents)}",
      confirmLabel = "删除",
      icon = Icons.Outlined.DeleteOutline,
      danger = true,
      onDismiss = { pendingDelete = null },
      onConfirm = {
        pendingDelete = null
        close()
        onDelete(entry.backupId)
      },
    )
  }
}

@Composable
private fun ExpenseDayHeading(date: LocalDate, today: LocalDate, cents: Long) {
  val label = if (date == today) "今天 · ${expenseDayLabel(date)}" else expenseDayLabel(date)
  Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
    Text("净支出 ¥${formatExpenseAmount(cents)}", style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun ExpenseLedgerEntry(
  entry: ExpenseEntry, categories: List<ExpenseCategory>, accountNames: Map<String, String>,
  enabled: Boolean, onClick: () -> Unit,
) {
  val category = categories.expenseCategoryLabel(entry.categoryId)
  val name = entry.note.ifBlank { if (entry.kind == ExpenseKind.Income) entry.kind.label else category }
  val account = entry.accountId?.let(accountNames::get)
    ?: entry.paymentMethod.takeIf(String::isNotBlank)
    ?: "未关联账户".takeIf { accountNames.isNotEmpty() }
  val isSpending = entry.kind == ExpenseKind.Spending
  AppActionRow(
    title = if (isSpending || name == entry.kind.label) name else "${entry.kind.label} · $name",
    subtitle = listOf(category.takeIf { name != category && entry.kind != ExpenseKind.Income }, account)
      .filterNotNull().joinToString(" · ").ifBlank { null },
    enabled = enabled,
    onClick = onClick,
    leadingContent = { ExpenseCategoryIcon(entry.categoryId, category) },
    trailingContent = {
      val sign = if (isSpending) "−" else "+"
      Text("$sign¥${formatExpenseAmount(entry.amountCents)}", style = MaterialTheme.typography.titleSmall,
        color = if (isSpending) MaterialTheme.colorScheme.onSurface else ColorTokens.Teal.foreground)
    },
  )
}

@Composable
private fun ExpenseEditor(
  title: String,
  draft: ExpenseDraft,
  today: LocalDate,
  categories: List<ExpenseCategory>,
  templates: List<ExpensePreset>,
  accounts: List<ExpenseAccount>,
  linkedPurchase: ExpenseEntry?,
  returnRemaining: Long?,
  busy: Boolean,
  error: String?,
  onClearError: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onSave: (ExpenseEntry, Set<String>) -> Unit,
  onDelete: () -> Unit,
  onRegisterReturn: (ExpenseEntry, ExpenseKind) -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)?,
) {
  var pickingDate by remember { mutableStateOf(false) }
  var submitted by remember { mutableStateOf(false) }
  var resultJustCalculated by remember { mutableStateOf(false) }
  var showCalculationError by remember { mutableStateOf(false) }
  val quickRecord = draft.original == null && !draft.kind.isReturn
  val showTemplates = quickRecord && draft.kind == ExpenseKind.Spending && templates.isNotEmpty()
  val transfers = draft.kind == ExpenseKind.Transfer
  val requiresAccount = draft.kind == ExpenseKind.Income || draft.kind.accountOnly
  val startingAccount = accounts.firstOrNull { it.id == draft.accountId }
  val targetAccount = accounts.firstOrNull { it.id == draft.targetAccountId }
  val activeAccounts = accounts.filterNot(ExpenseAccount::archived)
  val availableCategories = remember(categories, draft.categoryId) {
    categories.filter { !it.archived || it.id == draft.categoryId }
  }
  val recordKinds = buildList {
    add(ExpenseKind.Spending)
    if (activeAccounts.isNotEmpty()) add(ExpenseKind.Income)
    if (activeAccounts.size >= 2) add(ExpenseKind.Transfer)
  }
  val calculation = remember(draft.amount, quickRecord) {
    if (quickRecord) calculateExpenseAmount(draft.amount) else null
  }
  val calculationError = (calculation as? ExpenseAmountCalculation.Error)?.message
  val amountCents = remember(draft.amount, calculation, quickRecord) {
    if (quickRecord) (calculation as? ExpenseAmountCalculation.Value)?.cents?.takeIf { it > 0 }
    else parseExpenseCents(draft.amount)
  }
  fun updateAmount(amount: String, calculated: Boolean = false) {
    resultJustCalculated = calculated
    showCalculationError = false
    onChange(draft.copy(amount = amount))
  }
  val tags = remember(draft.tagText) { parseExpenseTags(draft.tagText.orEmpty()) }
  val date = remember(draft.date, today) {
    parseExpenseDate(draft.date)?.takeIf { !it.isAfter(today) }
  }

  val requiredAccountsPresent = (!requiresAccount || startingAccount != null) &&
    (!transfers || (targetAccount != null && startingAccount?.id != targetAccount.id))
  val beforeOpening = date != null && (listOfNotNull(startingAccount, targetAccount)
    .any { date < it.openingDate })
  val accountDateValid = !draft.kind.accountOnly || !beforeOpening
  val categoryId = if (draft.kind == ExpenseKind.Spending || draft.kind.isReturn) draft.categoryId else OTHER_EXPENSE_CATEGORY
  val validationError = when {
    amountCents == null -> calculationError?.takeIf { draft.amount.isNotBlank() }
      ?: "请输入大于 0 的金额，最多两位小数。"
    categoryId == null -> "请选择分类。"
    !requiredAccountsPresent -> if (transfers) "请选择两个不同的账户。" else "请选择资金账户。"
    date == null -> "请输入今天或更早的日期，格式为 YYYY-MM-DD。"
    !accountDateValid -> "日期不能早于所选账户的期初日期。"
    !validExpenseTags(tags) -> "每笔最多 10 个标签，每个不超过 20 字。"
    else -> null
  }

  AppDialog(
    onDismissRequest = { if (!busy) onClose() },
    title = title,
    size = AppDialogSize.Compact,
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
    footer = {
      if (error != null) {
        AppFeedbackBanner(message = error, type = AppFeedbackType.Error, onDismiss = onClearError)
      }
      if (submitted && validationError != null) ExpenseInputError(validationError)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppSecondaryButton("取消", onClose, Modifier.weight(1f), enabled = !busy)
        AppButton(
          text = "保存账目",
          onClick = {
            submitted = true
            if (calculation is ExpenseAmountCalculation.Value) {
              updateAmount(formatExpenseAmount(calculation.cents), calculated = true)
            }
            if (validationError == null && amountCents != null && date != null && categoryId != null) {
              onSave(
                ExpenseEntry(
                  date,
                  amountCents,
                  categoryId,
                  draft.note.trim(),
                  draft.original?.backupId.orEmpty(),
                  if (draft.kind == ExpenseKind.Spending || draft.kind.isReturn) draft.legacyPaymentMethod else "",
                  draft.kind,
                  draft.parentBackupId,
                  draft.sourceKey,
                  draft.accountId,
                  draft.targetAccountId,
                ),
                tags,
              )
            }
          },
          modifier = Modifier.weight(2f),
          loading = busy,
        )
      }
    },
  ) {
    val enabled = !busy
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (draft.original == null && !draft.kind.isReturn && recordKinds.size > 1) {
        AppSegmentedControl(recordKinds, draft.kind, { kind ->
          onChange(draft.copy(kind = kind, targetAccountId = null))
        }, ExpenseKind::label, enabled = enabled)
      }
      if (draft.kind.isReturn && linkedPurchase != null) {
        Text("原支出 ${linkedPurchase.date} · ¥${formatExpenseAmount(linkedPurchase.amountCents)}",
          style = MaterialTheme.typography.bodyMedium)
        returnRemaining?.let {
          Text("最多可登记 ¥${formatExpenseAmount(it)}", style = MaterialTheme.typography.bodySmall)
        }
      }
      AppTextField(
        value = draft.amount,
        onValueChange = { updateAmount(it) },
        label = when (draft.kind) {
          ExpenseKind.BalanceIncrease -> "增加金额（元）"
          ExpenseKind.BalanceDecrease -> "减少金额（元）"
          else -> "金额（元）"
        },
        placeholder = "0.00",
        clearable = !quickRecord,
        errorMessage = calculationError.takeIf { showCalculationError },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, showKeyboardOnFocus = !quickRecord),
        enabled = enabled,
        textStyle = if (quickRecord) MaterialTheme.typography.displaySmall.copy(textAlign = TextAlign.Center)
        else MaterialTheme.typography.bodyLarge,
      )
      if (draft.kind == ExpenseKind.Spending) {
        if (quickRecord) {
          ExpenseQuickCategories(availableCategories, draft.categoryId, enabled) { onChange(draft.copy(categoryId = it)) }
        } else {
          ExpenseCategoryChoice(categories, draft.categoryId, enabled) { onChange(draft.copy(categoryId = it)) }
        }
      } else if (draft.original == null && draft.kind.isReturn) {
        val returnKinds = listOf(ExpenseKind.Refund, ExpenseKind.Reimbursement)
        AppSegmentedControl(returnKinds, draft.kind, { onChange(draft.copy(kind = it)) }, ExpenseKind::label,
          enabled = enabled)
      }
      if (quickRecord) {
        ExpenseAmountKeypad(draft.amount, enabled) { key ->
          if (key == "=") {
            if (calculation is ExpenseAmountCalculation.Value) {
              updateAmount(formatExpenseAmount(calculation.cents), calculated = true)
            } else {
              showCalculationError = true
            }
          } else {
            val startingFresh = resultJustCalculated && (key == "." || key.singleOrNull()?.isDigit() == true)
            val next = expenseAmountAfterKey(if (startingFresh) "" else draft.amount, key)
            if (next != draft.amount) updateAmount(next)
          }
        }
        if (draft.kind == ExpenseKind.Spending && availableCategories.size > 8) {
          ExpenseCategoryChoice(categories, draft.categoryId, enabled) { onChange(draft.copy(categoryId = it)) }
        }
      }
      if (showTemplates || accounts.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (showTemplates) {
            ExpenseChoice(
              "常用模板", null, templates.map { it.id to it.name }, enabled = enabled, modifier = Modifier.weight(1f),
            ) { id ->
              templates.firstOrNull { it.id == id }?.let { preset ->
                resultJustCalculated = false
                showCalculationError = false
                onChange(draft.copy(
                  amount = formatExpenseAmount(preset.amountCents), categoryId = preset.categoryId,
                  note = preset.note, legacyPaymentMethod = preset.paymentMethod,
                  accountId = preset.accountId?.takeIf { accountId -> activeAccounts.any { it.id == accountId } }
                    ?: draft.accountId,
                ))
              }
            }
          }
          if (accounts.isNotEmpty()) {
            val label = when {
              transfers -> "转出账户"
              draft.kind == ExpenseKind.Spending -> "付款账户"
              draft.kind.accountOnly -> "资金账户"
              else -> "到账账户"
            }
            ExpenseAccountChoice(
              label, accounts, draft.accountId, enabled, optional = !requiresAccount,
              excludeId = draft.targetAccountId, modifier = Modifier.weight(1f),
            ) {
              onChange(draft.copy(accountId = it))
            }
          }
        }
      }
      if (accounts.isNotEmpty()) {
        if (transfers) {
          ExpenseAccountChoice("转入账户", accounts, draft.targetAccountId, enabled,
            optional = false, excludeId = draft.accountId) {
            onChange(draft.copy(targetAccountId = it))
          }
        }
        if (beforeOpening && !draft.kind.accountOnly) {
          Text("这笔早于期初日期，只计入历史流水。", style = MaterialTheme.typography.bodySmall)
        }
      }
      AppTextField(
        value = draft.date,
        onValueChange = { onChange(draft.copy(date = it)) },
        label = "日期",
        placeholder = "YYYY-MM-DD",
        enabled = enabled,
        clearable = false,
        trailingIcon = {
          AppHeaderIconButton(
            Icons.Outlined.CalendarMonth,
            "选择日期",
            onClick = { pickingDate = true },
            enabled = enabled,
          )
        },
      )
      AppTextField(
        value = draft.note,
        onValueChange = { onChange(draft.copy(note = it.take(EXPENSE_NOTE_MAX_LENGTH))) },
        label = "备注（选填）",
        enabled = enabled,
      )
      AppTextField(draft.tagText.orEmpty(), { onChange(draft.copy(tagText = it.take(240))) },
        label = "项目标签（选填）", placeholder = "例如：旅行，待报销", enabled = enabled)
      draft.original?.let { record ->
        if (record.kind == ExpenseKind.Spending && onTrackReceivable != null) {
          AppSecondaryButton("管理待收款", onClick = { onTrackReceivable(record) },
            enabled = enabled, modifier = Modifier.fillMaxWidth())
        }
        Row(
          Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (record.kind == ExpenseKind.Spending && (returnRemaining ?: 0) > 0) {
            AppSecondaryButton(
              "登记退款或报销", onClick = { onRegisterReturn(record, ExpenseKind.Refund) },
              enabled = enabled, modifier = Modifier.weight(1f),
            )
          }
          AppHeaderIconButton(
            Icons.Outlined.DeleteOutline, "删除这笔${record.kind.label}",
            onClick = onDelete, enabled = enabled, iconTint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
  if (pickingDate) {
    AppDatePickerModal(
      currentDate = draft.date,
      onDismiss = { pickingDate = false },
      onConfirm = { onChange(draft.copy(date = it)) },
      today = today,
      daysCount = 1,
      pastDaysCount = ChronoUnit.DAYS.between(date ?: today, today).coerceIn(90L, 3650L).toInt(),
    )
  }
}

@Composable
private fun ExpenseQuickCategories(
  categories: List<ExpenseCategory>,
  selectedId: String?,
  enabled: Boolean,
  onSelect: (String) -> Unit,
) {
  val quick = remember(categories, selectedId) {
    val first = categories.take(8)
    val selected = categories.firstOrNull { it.id == selectedId }
    if (selected != null && selected !in first) first.dropLast(1) + selected else first
  }
  val columns = if (quick.size > 6) 4 else 3
  Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("分类", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    quick.chunked(columns).forEach { row ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        row.forEach { category ->
          AppPanel(
            modifier = Modifier.weight(1f),
            selected = category.id == selectedId,
            enabled = enabled,
            onClick = { onSelect(category.id) },
          ) {
            Column(
              Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(4.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
              ExpenseCategoryIcon(category.id, category.label)
              Text(category.label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            }
          }
        }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

private const val EXPENSE_OPERATORS = "+-−×÷*/"

private fun expenseAmountAfterKey(amount: String, key: String): String {
  val expression = amount.trim()
  when (key) {
    "清空" -> return ""
    "⌫" -> return expression.dropLast(1)
  }
  val symbol = key.singleOrNull()
  val next = if (symbol != null && symbol in EXPENSE_OPERATORS) {
    val prefix = expression.trimEnd { it in EXPENSE_OPERATORS || it.isWhitespace() }
    if (prefix.isEmpty() && key != "−") return amount
    prefix + key
  } else {
    val operandStart = expression.indexOfLast { it in EXPENSE_OPERATORS } + 1
    val operand = expression.substring(operandStart).trim()
    val digits = when {
      key == "." && operand.isEmpty() -> "0."
      operand == "0" && key != "." -> key
      else -> operand + key
    }
    if (parseSignedExpenseCents(digits) == null) return amount
    expression.take(operandStart) + digits
  }
  return next.takeIf { it.length <= EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH } ?: amount
}

private val expenseKeypadRows = listOf(
  listOf("7", "8", "9", "÷"),
  listOf("4", "5", "6", "×"),
  listOf("1", "2", "3", "−"),
  listOf(".", "0", "⌫", "+"),
  listOf("清空", "="),
)

private val expenseKeyDescriptions = mapOf("÷" to "除", "×" to "乘", "−" to "减", "+" to "加", "⌫" to "退格", "=" to "等于")

@Composable
private fun ExpenseAmountKeypad(amount: String, enabled: Boolean, onKeyPress: (String) -> Unit) {
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    expenseKeypadRows.forEach { row ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        row.forEach { key ->
          val description = expenseKeyDescriptions[key]
          val needsAmount = key == "⌫" || key == "清空" || key == "="
          AppSecondaryButton(
            text = key,
            onClick = { onKeyPress(key) },
            modifier = Modifier.weight(if (key == "=") 2f else 1f)
              .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description }),
            enabled = enabled && (!needsAmount || amount.isNotEmpty()),
            compact = true,
          )
        }
      }
    }
  }
}
