package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseBudgetUsage
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.expenseMonthTrend
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.ui.components.button.AppButton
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
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.picker.AppDatePickerModal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private data class ExpenseDraft(
  val original: ExpenseEntry? = null,
  val amount: String = original?.let { formatExpenseAmount(it.amountCents) }.orEmpty(),
  val date: String = (original?.date ?: LocalDate.now()).toString(),
  val categoryId: String? = original?.categoryId,
  val note: String = original?.note.orEmpty(),
  val paymentMethod: String = original?.paymentMethod.orEmpty(),
  val kind: ExpenseKind = original?.kind ?: ExpenseKind.Spending,
  val parentBackupId: String? = original?.parentBackupId,
  val sourceKey: String? = original?.sourceKey,
)

private enum class ExpenseView(val label: String) {
  Details("明细"),
  Categories("分类汇总"),
}

@Composable
internal fun ExpenseLedgerScreen(
  state: ExpenseLedgerUiState,
  contentPadding: PaddingValues,
  onBack: () -> Unit,
  onRetry: () -> Unit,
  onSave: (ExpenseEntry, () -> Unit) -> Unit,
  onDelete: (String) -> Unit,
  onExportBackup: (Uri) -> Unit,
  onRestoreBackup: (Uri) -> Unit,
  onClearFeedback: () -> Unit,
  onOpenTools: (ExpenseTool, YearMonth) -> Unit,
  onOpenMonthDetails: (YearMonth) -> Unit,
  reportMonth: YearMonth? = null,
) {
  var draft by remember { mutableStateOf<ExpenseDraft?>(null) }
  var pendingDelete by remember { mutableStateOf<ExpenseEntry?>(null) }
  var selectedMonth by rememberSaveable { mutableStateOf(reportMonth?.toString()) }
  var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
  var trendDateFilter by rememberSaveable { mutableStateOf<String?>(null) }
  var view by rememberSaveable { mutableStateOf(ExpenseView.Details) }
  var category by rememberSaveable { mutableStateOf<String?>(null) }
  var paymentFilter by rememberSaveable { mutableStateOf<String?>(null) }
  var noteQuery by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val month = selectedMonth?.let(YearMonth::parse) ?: currentMonth
  val showMonthDetails = reportMonth != null
  val trendDate = trendDateFilter?.let(LocalDate::parse)
  val date = expenseCalendarDate(month, today, selectedDay?.let(LocalDate::parse))
  val canRecord = !state.busy && !date.isAfter(today)
  val settings = state.settings
  val categories = remember(settings.categories) { settings.allCategories() }
  val paymentMethods = remember(state.entries, settings.templates, settings.recurring) {
    ledgerPaymentOptions(state.entries, settings)
  }
  val months = remember(state.entries, settings.budgets, currentMonth, month) {
    val available = settings.budgets.mapTo(mutableSetOf(currentMonth, month)) { it.month }
    state.entries.mapTo(available) { YearMonth.from(it.date) }.sortedDescending()
  }
  val summary = remember(state.entries, today, month, category, noteQuery, paymentFilter) {
    expenseLedgerSummary(state.entries, today, month, category, noteQuery, paymentFilter)
  }
  val dailyNet = remember(summary.entriesByDate) {
    summary.entriesByDate.mapValues { (_, entries) -> entries.sumOf(ExpenseEntry::netCents) }
  }
  val due = remember(settings, state.entries, today) { dueExpenseBills(settings, state.entries, today) }
  val budgets = remember(settings, summary, month) { expenseBudgetUsage(settings, summary, month) }
  val original = draft?.let { editing ->
    state.entries.firstOrNull { it.backupId == editing.parentBackupId }
      ?: editing.original?.takeIf { it.kind == ExpenseKind.Spending }
  }
  val returnRemaining = original?.let { purchase ->
    purchase.amountCents - state.entries.asSequence()
      .filter { it.parentBackupId == purchase.backupId && it.backupId != draft?.original?.backupId }
      .sumOf(ExpenseEntry::amountCents)
  }
  val closeEditor = {
    onClearFeedback()
    draft = null
  }
  val openEditor: (ExpenseEntry?) -> Unit = { entry ->
    onClearFeedback()
    draft = if (entry == null) ExpenseDraft(date = date.toString()) else ExpenseDraft(original = entry)
  }
  fun selectMonth(next: YearMonth) {
    selectedMonth = next.takeUnless { it == currentMonth }?.toString()
    selectedDay = null
    trendDateFilter = null
    category = null
    paymentFilter = null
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
      val entries = summary.entriesByDate[date].orEmpty()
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
      item(key = "calendar-day-title") {
        val heading = if (date == today) "${expenseDayLabel(date)} · 今天" else expenseDayLabel(date)
        ExpenseDayHeading(heading, dailyNet[date] ?: 0L)
      }
      if (entries.isEmpty()) {
        item(key = "calendar-empty-day") {
          AppPanel {
            Text(
              if (date.isAfter(today)) "到了这一天就可以记账" else "当天还没有账目",
              modifier = Modifier.padding(16.dp),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      items(entries, key = ExpenseEntry::backupId) { entry ->
        ExpenseLedgerEntry(entry, categories, enabled = !state.busy) { openEditor(entry) }
      }
      item(key = "calendar-record") {
        ExpenseCalendarRecordButton(date, enabled = canRecord) { openEditor(null) }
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
      if (summary.categoryTotals.isEmpty()) {
        item(key = "empty-month") {
          AppEmptyState(
            title = "这个月还没有支出",
            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
            actionText = if (canRecord) "记一笔" else null,
            onAction = if (canRecord) ({ openEditor(null) }) else null,
          )
        }
      } else if (view == ExpenseView.Categories) {
        item(key = "categories") {
          ExpenseCategorySummary(summary, categories) {
            category = it
            trendDateFilter = null
            paymentFilter = null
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
            if (paymentMethods.isNotEmpty()) {
              ExpenseChoice(
                "支付方式筛选", paymentFilter,
                listOf(null to "全部支付方式") + paymentMethods.map { it to it },
                onSelect = { paymentFilter = it },
              )
            }
          }
        }
        val detailDates = if (trendDate == null) summary.entriesByDate
          else summary.entriesByDate.filterKeys { it == trendDate }
        if (detailDates.isEmpty()) {
          item(key = "no-results") {
            AppEmptyState(title = "没有符合条件的支出")
          }
        }
        detailDates.forEach { (entryDate, entries) ->
          item(key = "day-$entryDate") {
            ExpenseDayHeading(expenseDayLabel(entryDate), dailyNet.getValue(entryDate))
          }
          items(entries, key = ExpenseEntry::backupId) { entry ->
            ExpenseLedgerEntry(entry, categories, enabled = !state.busy) { openEditor(entry) }
          }
        }
      }
    }
  }

  draft?.let { current ->
    key(current.original?.backupId, current.parentBackupId) {
      val title = when {
        current.original != null -> "编辑${current.kind.label}"
        current.kind != ExpenseKind.Spending -> "登记退款或报销"
        else -> "记一笔"
      }
      AppDialog(onDismissRequest = closeEditor, title = title, size = AppDialogSize.Form) {
        ExpenseEditor(
          draft = current,
          today = today,
          categories = categories,
          templates = settings.templates,
          paymentMethods = paymentMethods,
          linkedPurchase = original,
          returnRemaining = returnRemaining,
          busy = state.busy,
          error = state.error,
          onClearError = onClearFeedback,
          onChange = { draft = it },
          onClose = closeEditor,
          onSave = { entry ->
            onSave(entry) {
              selectMonth(YearMonth.from(entry.date))
              selectedDay = entry.date.toString()
              view = ExpenseView.Details
              closeEditor()
              listState.requestScrollToItem(0)
            }
          },
          onDelete = { pendingDelete = current.original },
          onRegisterReturn = { purchase, kind ->
            onClearFeedback()
            draft = ExpenseDraft(
              categoryId = purchase.categoryId, paymentMethod = purchase.paymentMethod,
              kind = kind, parentBackupId = purchase.backupId,
              amount = returnRemaining?.takeIf { it > 0 }?.let(::formatExpenseAmount).orEmpty(),
            )
          },
        )
      }
    }
  }

  pendingDelete?.let { entry ->
    AppConfirmDialog(
      title = "删除这笔${entry.kind.label}？",
      detail = "${entry.date} · ${categories.expenseCategoryLabel(entry.categoryId)} · ¥${formatExpenseAmount(entry.amountCents)}",
      confirmLabel = "删除",
      icon = Icons.Outlined.DeleteOutline,
      danger = true,
      onDismiss = { pendingDelete = null },
      onConfirm = {
        pendingDelete = null
        closeEditor()
        onDelete(entry.backupId)
      },
    )
  }
}

@Composable
private fun ExpenseDayHeading(label: String, cents: Long) {
  Row(
    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    Text("净支出 ¥${formatExpenseAmount(cents)}", style = MaterialTheme.typography.labelLarge)
  }
}

@Composable
private fun ExpenseLedgerEntry(entry: ExpenseEntry, categories: List<ExpenseCategory>, enabled: Boolean, onClick: () -> Unit) {
  val category = categories.expenseCategoryLabel(entry.categoryId)
  val name = entry.note.ifBlank { category }
  val isSpending = entry.kind == ExpenseKind.Spending
  AppPanel {
    AppActionRow(
      title = if (isSpending) name else "${entry.kind.label} · $name",
      subtitle = listOf(category.takeIf { name != category }, entry.paymentMethod.takeIf(String::isNotBlank))
        .filterNotNull().joinToString(" · ").ifBlank { null },
      enabled = enabled,
      onClick = onClick,
      leadingContent = { ExpenseCategoryIcon(entry.categoryId, category) },
      trailingContent = {
        val sign = if (isSpending) "−" else "+"
        Text("$sign¥${formatExpenseAmount(entry.amountCents)}", style = MaterialTheme.typography.titleSmall)
      },
    )
  }
}

@Composable
private fun ExpenseEditor(
  draft: ExpenseDraft,
  today: LocalDate,
  categories: List<ExpenseCategory>,
  templates: List<ExpensePreset>,
  paymentMethods: List<String>,
  linkedPurchase: ExpenseEntry?,
  returnRemaining: Long?,
  busy: Boolean,
  error: String?,
  onClearError: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onSave: (ExpenseEntry) -> Unit,
  onDelete: () -> Unit,
  onRegisterReturn: (ExpenseEntry, ExpenseKind) -> Unit,
) {
  var pickingDate by remember { mutableStateOf(false) }
  var submitted by remember { mutableStateOf(false) }
  val amountCents = remember(draft.amount) { parseExpenseCents(draft.amount) }
  val date = remember(draft.date, today) {
    parseExpenseDate(draft.date)?.takeIf { !it.isAfter(today) }
  }

  Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (draft.original == null && draft.kind == ExpenseKind.Spending && templates.isNotEmpty()) {
      ExpenseChoice("常用模板", null, templates.map { it.id to it.name }, enabled = !busy) { id ->
        templates.firstOrNull { it.id == id }?.let {
          onChange(draft.copy(
            amount = formatExpenseAmount(it.amountCents), categoryId = it.categoryId,
            note = it.note, paymentMethod = it.paymentMethod,
          ))
        }
      }
    }
    if (draft.kind != ExpenseKind.Spending && linkedPurchase != null) {
      Text("原支出 ${linkedPurchase.date} · ¥${formatExpenseAmount(linkedPurchase.amountCents)}",
        style = MaterialTheme.typography.bodyMedium)
      returnRemaining?.let {
        Text("最多可登记 ¥${formatExpenseAmount(it)}", style = MaterialTheme.typography.bodySmall)
      }
    }
    AppTextField(
      value = draft.amount,
      onValueChange = { onChange(draft.copy(amount = it)) },
      label = "金额（元）",
      placeholder = "0.00",
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      enabled = !busy,
      errorMessage = "请输入大于 0 的金额，最多两位小数。".takeIf { submitted && amountCents == null },
    )
    if (draft.kind == ExpenseKind.Spending) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ExpenseCategoryChoice(
          categories, draft.categoryId, !busy, modifier = Modifier.weight(1f), externalLabel = true,
        ) { onChange(draft.copy(categoryId = it)) }
        ExpensePaymentField(
          draft.paymentMethod, paymentMethods, !busy, modifier = Modifier.weight(1.25f), placeholder = "选择或输入",
        ) { onChange(draft.copy(paymentMethod = it)) }
      }
      if (submitted && draft.categoryId == null) {
        Text("请选择分类。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
      }
    } else if (draft.original == null) {
      val returnKinds = listOf(ExpenseKind.Refund, ExpenseKind.Reimbursement)
      AppSegmentedControl(returnKinds, draft.kind, { onChange(draft.copy(kind = it)) }, ExpenseKind::label, enabled = !busy)
    }
    AppTextField(
      value = draft.date,
      onValueChange = { onChange(draft.copy(date = it)) },
      label = "日期",
      placeholder = "YYYY-MM-DD",
      enabled = !busy,
      clearable = false,
      trailingIcon = {
        AppHeaderIconButton(
          Icons.Outlined.CalendarMonth,
          "选择日期",
          onClick = { pickingDate = true },
          enabled = !busy,
        )
      },
      errorMessage = "请输入今天或更早的日期，格式为 YYYY-MM-DD。".takeIf { submitted && date == null },
    )
    AppTextField(
      value = draft.note,
      onValueChange = { onChange(draft.copy(note = it.take(EXPENSE_NOTE_MAX_LENGTH))) },
      label = "备注（选填）",
      enabled = !busy,
    )
    if (error != null) {
      AppFeedbackBanner(message = error, type = AppFeedbackType.Error, onDismiss = onClearError)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      AppSecondaryButton("取消", onClose, Modifier.weight(1f), enabled = !busy)
      AppButton(
        text = "保存",
        onClick = {
          submitted = true
          val category = draft.categoryId
          if (amountCents != null && date != null && category != null) {
            onSave(
              ExpenseEntry(
                date,
                amountCents,
                category,
                draft.note.trim(),
                draft.original?.backupId.orEmpty(),
                draft.paymentMethod.trim(),
                draft.kind,
                draft.parentBackupId,
                draft.sourceKey,
              ),
            )
          }
        },
        modifier = Modifier.weight(1f),
        loading = busy,
      )
    }
    draft.original?.let { record ->
      Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (record.kind == ExpenseKind.Spending && (returnRemaining ?: 0) > 0) {
          AppSecondaryButton(
            "登记退款或报销", onClick = { onRegisterReturn(record, ExpenseKind.Refund) },
            enabled = !busy, modifier = Modifier.weight(1f),
          )
        }
        AppHeaderIconButton(
          Icons.Outlined.DeleteOutline, "删除这笔${record.kind.label}",
          onClick = onDelete, enabled = !busy, iconTint = MaterialTheme.colorScheme.error,
        )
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
