package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDueBill
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppSegmentedControl
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import java.time.LocalDate

internal enum class ExpenseTool(val label: String) {
  Templates("模板"), Budgets("预算"), Categories("分类"), Recurring("周期"), Import("导入"),
}

@Composable
internal fun ExpenseToolsScreen(
  state: ExpenseLedgerUiState,
  ledger: ExpenseLedgerStateHolder,
  padding: PaddingValues,
  onBack: () -> Unit,
) {
  var tool by rememberSaveable(state.tool) { mutableStateOf(state.tool) }
  var confirming by remember { mutableStateOf<ExpenseDueBill?>(null) }
  var categoryDraft by remember { mutableStateOf<ExpenseCategory?>(null) }
  var expandedCategory by rememberSaveable { mutableStateOf<String?>(null) }
  var duplicatesOnly by rememberSaveable(state.importPreview != null) { mutableStateOf(false) }
  val list = rememberLazyListState()
  val categories = remember(state.settings.categories) { state.settings.allCategories() }
  val today = LocalDate.now()
  val bills = remember(state.snapshot, today, state.recurringDueMonth) {
    dueExpenseBills(state.settings, state.entries, today)
      .filter { state.recurringDueMonth == null || java.time.YearMonth.from(it.date) == state.recurringDueMonth }
  }
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    uri?.let(ledger::previewImport)
  }

  AppSubPage(title = "账本工具", onBack = onBack, contentPadding = padding, listState = list, actions = {
    if (state.loaded) {
      ExpenseBackupAction(today, !state.busy, onExport = {
        list.requestScrollToItem(0)
        ledger.exportBackup(it)
      }, onRestore = {
        list.requestScrollToItem(0)
        ledger.restoreBackup(it)
      })
    }
  }) {
    item(key = "tools") {
      AppSegmentedControl(ExpenseTool.entries, tool, {
        tool = it
        confirming = null
        ledger.clearFeedback()
        list.requestScrollToItem(0)
      }, ExpenseTool::label, enabled = !state.busy)
    }
    if (state.fileBusy) item(key = "tool-file-progress") { AppLoadingState("正在处理账本文件") }
    (state.fileError ?: state.error ?: state.message)?.let { feedback ->
      item(key = "tool-feedback") {
        AppFeedbackBanner(
          feedback, type = if (state.error == null && state.fileError == null) AppFeedbackType.Success else AppFeedbackType.Error,
          onDismiss = ledger::clearFeedback,
        )
      }
    }
    if (!state.loaded) {
      item { AppLoadingState("正在读取账本") }
    } else when (tool) {
      ExpenseTool.Templates -> item(key = "templates") {
        ExpensePresetManager(state.settings, categories, state.busy, false, ledger::updateSettings)
      }
      ExpenseTool.Budgets -> item(key = "budgets") {
        ExpenseBudgetManager(state, categories, ledger::updateSettings)
      }
      ExpenseTool.Categories -> expenseCategoryManager(categories, state.busy, expandedCategory,
        onExpand = { expandedCategory = it }, onEdit = { ledger.clearFeedback(); categoryDraft = it })
      ExpenseTool.Recurring -> {
        confirming?.let { bill ->
          item(key = "confirm-${bill.key}") {
            ExpenseBillEditor(
              bill, today, state.busy, state.settings.accounts, onCancel = { confirming = null },
              onSave = { entry -> ledger.save(entry) { confirming = null } },
              onSkip = {
                ledger.updateSettings({ it.copy(skippedBills = it.skippedBills + bill.key) }) { confirming = null }
              },
            )
          }
        }
        items(bills, key = ExpenseDueBill::key) { bill ->
          AppPanel {
            val preset = bill.plan.preset
            AppActionRow(
              "待确认 · ${preset.name}",
              subtitle = "${bill.date} · ${categories.expenseCategoryLabel(preset.categoryId)}",
              enabled = !state.busy,
              onClick = { confirming = bill; list.requestScrollToItem(0) },
              trailingContent = { ExpenseMoney(preset.amountCents) },
            )
          }
        }
        item(key = "recurring-plans") {
          ExpensePresetManager(state.settings, categories, state.busy, true, ledger::updateSettings)
        }
      }
      ExpenseTool.Import -> expenseImportContent(state, categories, ledger, duplicatesOnly, {
        duplicatesOnly = it
        list.requestScrollToItem(0)
      }) {
        list.requestScrollToItem(0)
        picker.launch(
          arrayOf("text/csv", "text/plain", "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"),
        )
      }
    }
  }
  if (tool == ExpenseTool.Categories) categoryDraft?.let {
    ExpenseCategoryEditor(it, categories, state.busy, state.error, ledger::updateSettings) {
      categoryDraft = null
      ledger.clearFeedback()
    }
  }
}
