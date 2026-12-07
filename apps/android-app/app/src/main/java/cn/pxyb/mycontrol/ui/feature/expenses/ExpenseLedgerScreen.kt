package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAmountCalculation
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDraft
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.ExpenseSearchFilter
import cn.pxyb.mycontrol.data.calculateExpenseAmount
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseBudgetUsage
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseMonthTrend
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.data.parseSignedExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseTags
import cn.pxyb.mycontrol.data.selectableExpenseCategories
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
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount
import cn.pxyb.mycontrol.ui.theme.ColorTokens
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import cn.pxyb.mycontrol.ui.components.picker.AppDateField

private enum class ExpenseView(val label: String) {
  Details("明细"),
  Categories("分类汇总"),
}

internal enum class ExpenseLedgerPage(val title: String) {
  Home("记账"),
  Calendar("记账日历"),
  MonthDetails("月度明细"),
}

@Composable
internal fun ExpenseLedgerScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  contentPadding: PaddingValues,
  page: ExpenseLedgerPage,
  onBack: () -> Unit,
  onOpenTools: (ExpenseTool, YearMonth) -> Unit,
  onOpenCalendar: (YearMonth) -> Unit,
  onOpenMonthDetails: (YearMonth) -> Unit,
  onOpenAccounts: () -> Unit,
  onOpenSearch: (ExpenseSearchFilter) -> Unit,
  onOpenReview: (ExpenseReviewSection, YearMonth, String?) -> Unit,
  initialMonth: YearMonth? = null,
) {
  var draft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var selectedMonth by rememberSaveable { mutableStateOf(initialMonth?.toString()) }
  var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
  var view by rememberSaveable { mutableStateOf(ExpenseView.Details) }
  val listState = rememberLazyListState()
  val feedback = LocalAppFeedback.current
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val month = selectedMonth?.let(YearMonth::parse) ?: currentMonth
  var expandedCategory by rememberSaveable(month.toString()) { mutableStateOf<String?>(null) }
  val showCalendar = page == ExpenseLedgerPage.Calendar
  val showMonthDetails = page == ExpenseLedgerPage.MonthDetails
  val date = expenseCalendarDate(month, today, selectedDay?.let(LocalDate::parse))
  val recordDate = if (page == ExpenseLedgerPage.Home) today else date
  val canRecord = !state.busy && (state.recordDraft != null || !recordDate.isAfter(today))
  val recordLabel = if (state.recordDraft == null) "记一笔" else "继续草稿"
  val settings = state.settings
  val categories = remember(settings.categories) { settings.allCategories() }
  val accountNames = remember(settings.accounts) { settings.accounts.associate { it.id to it.name } }
  val months = remember(state.entries, settings.budgets, currentMonth, month) {
    val available = settings.budgets.mapTo(mutableSetOf(currentMonth, month)) { it.month }
    state.entries.filterNot { it.kind.accountOnly }.mapTo(available) { YearMonth.from(it.date) }.sortedDescending()
  }
  val summary = remember(state.entries, today, month) {
    expenseLedgerSummary(state.entries, today, month, null, "")
  }
  val dailyNet = remember(summary.entriesByDate) {
    summary.entriesByDate.mapValues { (_, entries) -> entries.sumOf(ExpenseEntry::netCents) }
  }
  val dailyCalendarSummaries = remember(summary.entriesByDate) {
    expenseCalendarDaySummaries(summary.entriesByDate)
  }
  val due = remember(settings, state.entries, today) { dueExpenseBills(settings, state.entries, today) }
  val budgets = remember(settings, summary, month) { expenseBudgetUsage(settings, summary, month) }
  val openEditor: (ExpenseEntry?) -> Unit = { entry ->
    ledger.clearFeedback()
    draft = if (entry == null) {
      state.recordDraft ?: ExpenseDraft(date = recordDate.toString(), recordId = newExpenseId())
    } else ExpenseDraft(original = entry)
  }
  fun selectMonth(next: YearMonth) {
    selectedMonth = next.takeUnless { it == currentMonth }?.toString()
    selectedDay = null
  }

  AppSubPage(
    title = page.title,
    contentPadding = contentPadding,
    onBack = onBack,
    listState = listState,
    refreshing = state.refreshing,
    onRefresh = (ledger::load).takeIf { state.loaded },
    actions = if (state.loaded) ({
      if (showCalendar) {
        if (month != currentMonth || date != today) {
          AppHeaderIconButton(
            Icons.Outlined.Today, "回到今天",
            onClick = {
              selectedMonth = null
              selectedDay = null
            },
            enabled = !state.busy,
          )
        }
      } else if (showMonthDetails) {
        AppHeaderIconButton(Icons.Outlined.Add, recordLabel, onClick = { openEditor(null) }, enabled = canRecord)
        ExpenseCsvExportAction(ledger, summary.entriesByDate.values.flatten(), "MY-月度明细-$month.csv", !state.busy)
      } else {
        AppHeaderIconButton(
          Icons.Outlined.CalendarMonth, ExpenseLedgerPage.Calendar.title,
          onClick = { onOpenCalendar(month) }, enabled = !state.busy,
        )
        AppHeaderIconButton(
          Icons.Outlined.Settings, "账本工具",
          onClick = { onOpenTools(ExpenseTool.Templates, month) }, enabled = !state.busy,
        )
      }
    }) else null,
  ) {
    if (!state.loaded && state.error == null) {
      item { AppLoadingState("正在读取账本") }
    }
    if (state.fileBusy) {
      item(key = "file-progress") { AppLoadingState("正在处理账本文件") }
    }
    (state.fileError ?: state.message)?.let { feedback ->
      item(key = "backup-feedback") {
        AppFeedbackBanner(
          message = feedback,
          type = if (state.fileError != null) AppFeedbackType.Error else AppFeedbackType.Success,
          onDismiss = ledger::clearFeedback,
        )
      }
    }
    state.error?.takeIf { !state.loaded || draft == null }?.let { error ->
      item(key = "error") {
        AppFeedbackBanner(
          message = error,
          type = AppFeedbackType.Error,
          onRetry = if (!state.loaded) ledger::load else null,
          showCloseButton = state.loaded,
          onDismiss = ledger::clearFeedback,
        )
      }
    }
    if (state.loaded && !showMonthDetails) {
      if (!showCalendar) {
        item(key = "home-month") {
          ExpenseHomeMonthSummary(
            month, currentMonth, today, summary, categories, enabled = !state.busy, onMonthChange = ::selectMonth,
          )
        }
        item(key = "home-actions") {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(
              recordLabel, onClick = { openEditor(null) }, modifier = Modifier.weight(1f),
              icon = Icons.Outlined.Add, enabled = canRecord,
            )
            AppSecondaryButton(
              "月度明细", onClick = { onOpenMonthDetails(month) }, modifier = Modifier.weight(1f),
              enabled = !state.busy,
            )
          }
        }
        item(key = "account-and-review") {
          AppGroupedCard {
            AppActionRow(
              title = "查账", icon = Icons.Outlined.Search, enabled = !state.busy,
              onClick = { onOpenSearch(ExpenseSearchFilter()) },
            )
            AppDivider(paddingStart = 52.dp)
            AppActionRow(
              title = "资金账户", icon = Icons.Outlined.AccountBalanceWallet,
              enabled = !state.busy, onClick = onOpenAccounts,
            )
          }
        }
      }
      if (showCalendar) {
        val dayEntries = summary.entriesByDate[date].orEmpty()
        item(key = "calendar") {
          ExpenseCalendarMonth(
            month = month,
            today = today,
            selectedDate = date,
            summary = summary,
            dailySummaries = dailyCalendarSummaries,
            enabled = !state.busy,
            onMonthChange = ::selectMonth,
            onDateChange = { selectedDay = it.toString() },
            onOpenDetails = { onOpenMonthDetails(month) },
          )
        }
        item(key = "calendar-record") {
          if (state.recordDraft != null) {
            AppButton(recordLabel, onClick = { openEditor(null) }, modifier = Modifier.fillMaxWidth(), enabled = canRecord)
          } else {
            ExpenseCalendarRecordButton(date, enabled = canRecord) { openEditor(null) }
          }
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
        AppGroupedCard {
          AppActionRow("筛选流水", icon = Icons.Outlined.Search, enabled = !state.busy,
            onClick = { onOpenSearch(ExpenseSearchFilter(month)) })
          AppDivider(paddingStart = 52.dp)
          AppActionRow("月底对账", enabled = !state.busy,
            onClick = { onOpenReview(ExpenseReviewSection.MonthEnd, month, null) })
        }
      }
      if (summary.categoryTotals.isNotEmpty()) {
        item(key = "trend") {
          val trend = remember(state.entries, month, today) { expenseMonthTrend(state.entries, month, today) }
          ExpenseMonthTrendPanel(month, trend, enabled = !state.busy) {
            onOpenSearch(ExpenseSearchFilter(from = it, through = it))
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
          )
        }
      } else if (view == ExpenseView.Categories && summary.categoryTotals.isNotEmpty()) {
        expenseCategorySummary(summary, categories, expandedCategory, onExpand = { expandedCategory = it }) {
          onOpenSearch(ExpenseSearchFilter(month).copy(categoryId = it))
        }
      } else {
        summary.entriesByDate.forEach { (entryDate, entries) ->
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
      ledger = ledger,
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
  ledger: ExpenseLedgerStateHolder,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)? = null,
  onSaved: (ExpenseEntry) -> Unit = {},
) {
  var pendingDelete by remember { mutableStateOf<ExpenseEntry?>(null) }
  var replacingDraft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var discardingDraft by remember { mutableStateOf(false) }
  val today = LocalDate.now()
  val orderedRoots = remember(state.entries, categories) {
    val active = categories.selectableExpenseCategories()
    val byId = active.associateBy(ExpenseCategory::id)
    val roots = active.filter { it.parentId == null }
    val recent = state.entries.asSequence().filter { it.kind == ExpenseKind.Spending }
      .mapNotNull { entry -> byId[entry.categoryId]?.let { byId[it.parentId ?: it.id] } }
      .distinct().take(8).toList()
    (recent + roots).distinctBy(ExpenseCategory::id)
  }
  val original = state.entries.firstOrNull { it.backupId == draft.parentBackupId }
    ?: draft.original?.takeIf { it.kind == ExpenseKind.Spending }
  val remaining = original?.let { purchase ->
    purchase.amountCents - state.entries.asSequence()
      .filter { it.parentBackupId == purchase.backupId && it.backupId != draft.original?.backupId }
      .sumOf(ExpenseEntry::amountCents)
  }
  val close = {
    ledger.clearFeedback()
    onClose()
  }
  val keep = { next: ExpenseDraft ->
    ledger.keepRecordDraft(next)
    onChange(next)
  }
  val isStaged = draft.recordId != null && draft.recordId == state.recordDraft?.recordId
  key(draft.original?.backupId, draft.parentBackupId, draft.recordId) {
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
      orderedRoots = orderedRoots,
      templates = state.settings.templates,
      accounts = state.settings.accounts,
      linkedPurchase = original,
      returnRemaining = remaining,
      busy = state.busy,
      error = state.error,
      onClearError = ledger::clearFeedback,
      onChange = keep,
      onClose = close,
      isStaged = isStaged,
      onDiscardDraft = { discardingDraft = true },
      onSave = { entry, tags ->
          ledger.saveRecord(entry, tags, draft.recordId) {
            close()
            onSaved(entry)
          }
      },
      onDelete = { pendingDelete = draft.original },
      onRepeat = { entry ->
        ledger.clearFeedback()
        val next = ExpenseDraft(
          amount = formatExpenseAmount(entry.amountCents),
          date = today.toString(),
          categoryId = entry.categoryId.takeIf { id -> categories.selectableExpenseCategories().any { it.id == id } },
          note = entry.note,
          legacyPaymentMethod = entry.paymentMethod,
          accountId = entry.accountId?.takeIf { id -> state.settings.accounts.any { it.id == id && !it.archived } },
          recordId = newExpenseId(),
        )
        if (state.recordDraft == null) keep(next) else replacingDraft = next
      },
      onTrackReceivable = onTrackReceivable?.let { track ->
          { entry -> close(); track(entry) }
      },
      onRegisterReturn = { purchase, kind ->
          ledger.clearFeedback()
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
        ledger.delete(entry.backupId)
      },
    )
  }
  replacingDraft?.let { next ->
    AppConfirmDialog(
      title = "替换未完成的草稿？",
      detail = "将用这笔支出生成新的草稿。",
      confirmLabel = "替换草稿",
      icon = Icons.Outlined.ContentCopy,
      onDismiss = { replacingDraft = null },
      onConfirm = { replacingDraft = null; keep(next) },
    )
  }
  if (discardingDraft) {
    AppConfirmDialog(
      title = "丢弃草稿？",
      detail = "本次填写的内容将被清除。",
      confirmLabel = "丢弃草稿", icon = Icons.Outlined.DeleteOutline, danger = true,
      onDismiss = { discardingDraft = false },
      onConfirm = {
        discardingDraft = false
        ledger.clearRecordDraft(draft.recordId)
        close()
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
  val parentId = categories.firstOrNull { it.id == entry.categoryId }?.parentId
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
    leadingContent = { ExpenseCategoryIcon(entry.categoryId, category, parentId) },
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
  orderedRoots: List<ExpenseCategory>,
  templates: List<ExpensePreset>,
  accounts: List<ExpenseAccount>,
  linkedPurchase: ExpenseEntry?,
  returnRemaining: Long?,
  busy: Boolean,
  error: String?,
  onClearError: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  isStaged: Boolean,
  onDiscardDraft: () -> Unit,
  onSave: (ExpenseEntry, Set<String>) -> Unit,
  onDelete: () -> Unit,
  onRepeat: (ExpenseEntry) -> Unit,
  onRegisterReturn: (ExpenseEntry, ExpenseKind) -> Unit,
  onTrackReceivable: ((ExpenseEntry) -> Unit)?,
) {
  var submitted by remember { mutableStateOf(false) }
  var replaceAmountOnDigit by remember { mutableStateOf(draft.amount.isNotBlank()) }
  var showCalculationError by remember { mutableStateOf(false) }
  var showOptions by remember { mutableStateOf(draft.original != null && draft.note.isNotBlank()) }
  val showTemplates = draft.original == null && draft.kind == ExpenseKind.Spending && templates.isNotEmpty()
  val transfers = draft.kind == ExpenseKind.Transfer
  val requiresAccount = draft.kind == ExpenseKind.Income || draft.kind.accountOnly
  val startingAccount = accounts.firstOrNull { it.id == draft.accountId }
  val targetAccount = accounts.firstOrNull { it.id == draft.targetAccountId }
  val activeAccounts = accounts.filterNot(ExpenseAccount::archived)
  val activeCategories = remember(categories) { categories.selectableExpenseCategories() }
  val recordKinds = if (draft.kind.isReturn) {
    listOf(ExpenseKind.Refund, ExpenseKind.Reimbursement)
  } else buildList {
    add(ExpenseKind.Spending)
    if (activeAccounts.isNotEmpty() || draft.kind == ExpenseKind.Income) add(ExpenseKind.Income)
    if (activeAccounts.size >= 2 || transfers) add(ExpenseKind.Transfer)
  }
  val calculation = remember(draft.amount) { calculateExpenseAmount(draft.amount) }
  val calculationError = (calculation as? ExpenseAmountCalculation.Error)?.message
  val amountCents = (calculation as? ExpenseAmountCalculation.Value)?.cents?.takeIf { it > 0 }
  fun updateAmount(amount: String, replaceOnDigit: Boolean = false) {
    replaceAmountOnDigit = replaceOnDigit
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
  val categoryId = if (draft.kind == ExpenseKind.Spending || draft.kind.isReturn) {
    draft.categoryId?.takeIf { id -> categories.any { it.id == id } }
  } else OTHER_EXPENSE_CATEGORY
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
        AppSecondaryButton(if (isStaged) "暂存" else "取消", onClose, Modifier.weight(1f), enabled = !busy)
        AppButton(
          text = "保存账目",
          onClick = {
            submitted = true
            if (calculation is ExpenseAmountCalculation.Value) {
              updateAmount(formatExpenseAmount(calculation.cents), replaceOnDigit = true)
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
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (draft.kind in recordKinds && recordKinds.size > 1) {
        AppSegmentedControl(recordKinds, draft.kind, { kind ->
          onChange(draft.copy(kind = kind, targetAccountId = null))
        }, ExpenseKind::label, enabled = enabled && draft.original == null)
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
        clearable = false,
        errorMessage = calculationError.takeIf { showCalculationError },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, showKeyboardOnFocus = false),
        enabled = enabled,
        textStyle = MaterialTheme.typography.displaySmall.copy(textAlign = TextAlign.Center),
      )
      if (draft.kind == ExpenseKind.Spending) {
        ExpenseRecordCategories(categories, orderedRoots, draft.categoryId, enabled) {
          onChange(draft.copy(categoryId = it))
        }
      }
      ExpenseAmountKeypad(draft.amount, enabled) { key ->
        if (key == "=") {
          if (calculation is ExpenseAmountCalculation.Value) {
            updateAmount(formatExpenseAmount(calculation.cents), replaceOnDigit = true)
          } else {
            showCalculationError = true
          }
        } else {
          val startingFresh = replaceAmountOnDigit && (key == "." || key.singleOrNull()?.isDigit() == true)
          val next = expenseAmountAfterKey(if (startingFresh) "" else draft.amount, key)
          if (next != draft.amount) updateAmount(next)
        }
      }
      val showAccounts = activeAccounts.isNotEmpty() || startingAccount != null || targetAccount != null
      val paired = showAccounts && (showTemplates || transfers)
      if (showTemplates || showAccounts) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (showTemplates) {
            ExpenseChoice(
              "常用模板", null, templates.map { it.id to it.name },
              enabled = enabled, modifier = Modifier.weight(1f), compact = paired,
            ) { id ->
              templates.firstOrNull { it.id == id }?.let { preset ->
                replaceAmountOnDigit = true
                showCalculationError = false
                onChange(draft.copy(
                  amount = formatExpenseAmount(preset.amountCents), note = preset.note,
                  categoryId = preset.categoryId.takeIf { id -> activeCategories.any { it.id == id } } ?: draft.categoryId,
                  legacyPaymentMethod = preset.paymentMethod,
                  accountId = preset.accountId?.takeIf { accountId -> activeAccounts.any { it.id == accountId } }
                    ?: draft.accountId,
                ))
              }
            }
          }
          if (showAccounts) {
            val label = when {
              transfers -> "转出账户"
              draft.kind == ExpenseKind.Spending -> "付款账户"
              draft.kind.accountOnly -> "资金账户"
              else -> "到账账户"
            }
            ExpenseAccountChoice(
              label, accounts, draft.accountId, enabled, optional = !requiresAccount,
              excludeId = draft.targetAccountId, modifier = Modifier.weight(1f), compact = paired,
            ) { onChange(draft.copy(accountId = it)) }
            if (transfers) {
              ExpenseAccountChoice(
                "转入账户", accounts, draft.targetAccountId, enabled, optional = false,
                excludeId = draft.accountId, modifier = Modifier.weight(1f), compact = paired,
              ) { onChange(draft.copy(targetAccountId = it)) }
            }
          }
        }
      }
      if (beforeOpening && !draft.kind.accountOnly) {
        Text("这笔早于期初日期，只计入历史流水。", style = MaterialTheme.typography.bodySmall)
      }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppDateField(
          label = "日期",
          value = draft.date,
          valueLabel = if (date == today) "今天" else draft.date,
          pickerTitle = "选择日期",
          onValueChange = { onChange(draft.copy(date = it)) },
          modifier = Modifier.weight(1f),
          enabled = enabled,
          today = today,
          daysCount = 1,
          pastDaysCount = ChronoUnit.DAYS.between(date ?: today, today).coerceIn(90L, 3650L).toInt(),
          compact = true,
        )
        AppSecondaryButton(if (showOptions) "收起选项" else "更多选项", { showOptions = !showOptions },
          modifier = Modifier.weight(1f), enabled = enabled)
      }
      if (showOptions) {
        AppTextField(
          value = draft.note,
          onValueChange = { onChange(draft.copy(note = it.take(EXPENSE_NOTE_MAX_LENGTH))) },
          label = "备注（选填）", enabled = enabled,
        )
        AppTextField(draft.tagText.orEmpty(), { onChange(draft.copy(tagText = it.take(240))) },
          label = "项目标签（选填）", placeholder = "例如：旅行，待报销", enabled = enabled)
        AppTextField(draft.date, { onChange(draft.copy(date = it.take(10))) },
          label = "手动输入日期", placeholder = "YYYY-MM-DD", enabled = enabled)
        if (isStaged) AppSecondaryButton("丢弃草稿", onDiscardDraft, enabled = enabled, height = 36.dp, compact = true)
      }
      draft.original?.let { record ->
        if (record.kind == ExpenseKind.Spending) {
          AppSecondaryButton("再记一笔", onClick = { onRepeat(record) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 40.dp)
        }
        if (record.kind == ExpenseKind.Spending && onTrackReceivable != null) {
          AppSecondaryButton("管理待收款", onClick = { onTrackReceivable(record) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 40.dp)
        }
        Row(
          Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (record.kind == ExpenseKind.Spending && (returnRemaining ?: 0) > 0) {
            AppSecondaryButton(
              "登记退款或报销", onClick = { onRegisterReturn(record, ExpenseKind.Refund) },
              enabled = enabled, modifier = Modifier.weight(1f), height = 40.dp,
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
}

@Composable
private fun ExpenseRecordCategories(
  categories: List<ExpenseCategory>,
  orderedRoots: List<ExpenseCategory>,
  selectedId: String?,
  enabled: Boolean,
  onSelect: (String) -> Unit,
) {
  val available = remember(categories, selectedId) { categories.selectableExpenseCategories(selectedId) }
  val selected = available.firstOrNull { it.id == selectedId }
  val rootId = selected?.parentId ?: selected?.id
  val selectedRoot = available.firstOrNull { it.id == rootId }
  val roots = if (selectedRoot != null && selectedRoot !in orderedRoots) {
    orderedRoots + selectedRoot
  } else {
    orderedRoots
  }
  val children = if (rootId == null) emptyList() else available.filter { it.parentId == rootId }
  BoxWithConstraints(Modifier.fillMaxWidth()) {
    val spacing = 4.dp
    val columns = adaptiveGridColumnCount(maxWidth, LocalDensity.current.fontScale, 60.dp, 4, spacing)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("分类", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      roots.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
          row.forEach { category ->
            key(category.id) {
              Box(Modifier.weight(1f)) {
                ExpenseSubcategoryTile(
                  title = category.label,
                  detail = "已停用".takeIf { category.archived },
                  selected = category.id == rootId,
                  enabled = enabled,
                  onClick = { onSelect(category.id) },
                ) {
                  ExpenseCategoryIcon(category.id, category.label, circular = true)
                }
              }
            }
          }
          repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
        if (children.isNotEmpty() && row.any { it.id == rootId }) {
          AppInsetPanel {
            ExpenseSubcategoryGrid(
              children, ExpenseCategory::id,
              modifier = Modifier.padding(top = 8.dp).selectableGroup(),
            ) { child ->
              ExpenseSubcategoryTile(
                title = child.label,
                detail = "已停用".takeIf { child.archived || selectedRoot?.archived == true },
                selected = child.id == selectedId,
                enabled = enabled,
                onClick = { onSelect(child.id) },
              ) {
                ExpenseCategoryIcon(child.id, child.label, child.parentId, circular = true)
              }
            }
          }
        }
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
