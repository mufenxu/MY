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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import cn.pxyb.mycontrol.data.expenseLedgerSummary
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppEmptyState
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.input.AppSearchBar
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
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
  val category: ExpenseCategory? = original?.category,
  val note: String = original?.note.orEmpty(),
)

private val categoryOptions = ExpenseCategory.entries.map { AppSelectOption(it, it.label) }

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
  onDelete: (Long) -> Unit,
  onExportBackup: (Uri) -> Unit,
  onRestoreBackup: (Uri) -> Unit,
  onClearFeedback: () -> Unit,
) {
  var draft by remember { mutableStateOf<ExpenseDraft?>(ExpenseDraft()) }
  var pendingDelete by remember { mutableStateOf<ExpenseEntry?>(null) }
  var selectedMonth by rememberSaveable { mutableStateOf<String?>(null) }
  var view by rememberSaveable { mutableStateOf(ExpenseView.Details) }
  var category by rememberSaveable { mutableStateOf<ExpenseCategory?>(null) }
  var noteQuery by remember { mutableStateOf("") }
  val listState = rememberLazyListState()
  val today = LocalDate.now()
  val currentMonth = YearMonth.from(today)
  val month = selectedMonth?.let(YearMonth::parse) ?: currentMonth
  val months = remember(state.entries, currentMonth, month) {
    state.entries.mapTo(mutableSetOf(currentMonth, month)) { YearMonth.from(it.date) }.sortedDescending()
  }
  val summary = remember(state.entries, today, month, category, noteQuery) {
    expenseLedgerSummary(state.entries, today, month, category, noteQuery)
  }
  val closeEditor = {
    onClearFeedback()
    draft = null
    listState.requestScrollToItem(0)
  }
  val openEditor: (ExpenseEntry?) -> Unit = { entry ->
    onClearFeedback()
    draft = ExpenseDraft(original = entry)
    listState.requestScrollToItem(0)
  }

  AppSubPage(
    title = "记账",
    contentPadding = contentPadding,
    onBack = onBack,
    listState = listState,
    actions = {
      if (state.loaded) {
        if (draft == null) {
          AppHeaderIconButton(Icons.Outlined.Add, "记一笔", onClick = { openEditor(null) }, enabled = !state.busy)
        }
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
    if (state.loaded) {
      draft?.let { current ->
        item(key = "editor-${current.original?.id ?: 0}") {
          ExpenseEditor(
            draft = current,
            today = today,
            busy = state.busy,
            error = state.error,
            onClearError = onClearFeedback,
            onChange = { draft = it },
            onClose = closeEditor,
            onSave = { entry ->
              onSave(entry) {
                selectedMonth = YearMonth.from(entry.date).takeUnless { it == currentMonth }?.toString()
                view = ExpenseView.Details
                category = null
                noteQuery = ""
                closeEditor()
              }
            },
            onDelete = { pendingDelete = current.original },
          )
        }
      }
      item(key = "summary") {
        ExpenseMonthSummary(month, months, currentMonth, summary, enabled = !state.busy, onMonthChange = {
          selectedMonth = it.takeUnless { it == currentMonth }?.toString()
          category = null
          noteQuery = ""
        })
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
            actionText = if (draft == null && !state.busy) "记一笔" else null,
            onAction = if (draft == null && !state.busy) ({ openEditor(null) }) else null,
          )
        }
      } else if (view == ExpenseView.Categories) {
        item(key = "categories") {
          ExpenseCategorySummary(summary) {
            category = it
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
            category?.let { filter ->
              AppSecondaryButton("${filter.label} · 清除筛选", onClick = { category = null })
            }
          }
        }
        if (summary.entriesByDate.isEmpty()) {
          item(key = "no-results") {
            AppEmptyState(title = "没有符合条件的支出")
          }
        }
        summary.entriesByDate.forEach { (date, entries) ->
          item(key = "day-$date") {
            Text(
              "$date · 合计 ¥${formatExpenseAmount(entries.sumOf(ExpenseEntry::amountCents))}",
              style = MaterialTheme.typography.titleSmall,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
          }
          items(entries, key = ExpenseEntry::id) { entry ->
            AppPanel {
              AppActionRow(
                title = entry.category.label,
                subtitle = entry.note.takeIf { it.isNotBlank() },
                enabled = !state.busy,
                onClick = { openEditor(entry) },
                trailingContent = {
                  Text("¥${formatExpenseAmount(entry.amountCents)}", style = MaterialTheme.typography.titleSmall)
                },
              )
            }
          }
        }
      }
    }
  }

  pendingDelete?.let { entry ->
    AppConfirmDialog(
      title = "删除这笔支出？",
      detail = "${entry.date} · ${entry.category.label} · ¥${formatExpenseAmount(entry.amountCents)}",
      confirmLabel = "删除",
      icon = Icons.Outlined.DeleteOutline,
      danger = true,
      onDismiss = { pendingDelete = null },
      onConfirm = {
        pendingDelete = null
        closeEditor()
        onDelete(entry.id)
      },
    )
  }
}

@Composable
private fun ExpenseEditor(
  draft: ExpenseDraft,
  today: LocalDate,
  busy: Boolean,
  error: String?,
  onClearError: () -> Unit,
  onChange: (ExpenseDraft) -> Unit,
  onClose: () -> Unit,
  onSave: (ExpenseEntry) -> Unit,
  onDelete: () -> Unit,
) {
  var pickingCategory by remember { mutableStateOf(false) }
  var pickingDate by remember { mutableStateOf(false) }
  var submitted by remember { mutableStateOf(false) }
  val amountCents = remember(draft.amount) { parseExpenseCents(draft.amount) }
  val date = remember(draft.date, today) {
    runCatching { LocalDate.parse(draft.date.trim()) }.getOrNull()
      ?.takeIf { it.year > 0 && !it.isAfter(today) }
  }

  AppPanel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
          if (draft.original == null) "记一笔" else "编辑支出",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.weight(1f),
        )
        if (draft.original != null) {
          AppHeaderIconButton(
            Icons.Outlined.DeleteOutline,
            "删除这笔支出",
            onClick = onDelete,
            enabled = !busy,
            iconTint = MaterialTheme.colorScheme.error,
          )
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
      AppSelectField(
        label = "分类",
        value = draft.category,
        options = categoryOptions,
        onValueChange = { onChange(draft.copy(category = it)) },
        expanded = pickingCategory,
        onExpandedChange = { pickingCategory = it },
        enabled = !busy,
      )
      if (submitted && draft.category == null) {
        Text("请选择分类。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
            val category = draft.category
            if (amountCents != null && date != null && category != null) {
              onSave(
                ExpenseEntry(
                  draft.original?.id ?: 0L,
                  date,
                  amountCents,
                  category,
                  draft.note.trim(),
                  draft.original?.backupId.orEmpty(),
                ),
              )
            }
          },
          modifier = Modifier.weight(1f),
          loading = busy,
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
