package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDueBill
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.filter.AppFilterBar
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.picker.AppTimePickerModal
import java.time.LocalDate

internal enum class ExpenseTool(val label: String) {
  Templates("模板"), Budgets("预算"), Categories("分类"), Recurring("周期"), Import("导入"), Reminder("提醒"),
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
  var pickingReminderTime by remember { mutableStateOf(false) }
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
      AppFilterBar(
        items = ExpenseTool.entries,
        selectedItem = tool,
        onItemSelected = {
          if (!state.busy) {
            tool = it
            confirming = null
            ledger.clearFeedback()
            list.requestScrollToItem(0)
          }
        },
        labelProvider = ExpenseTool::label,
        contentPadding = PaddingValues(horizontal = 0.dp),
        itemKey = ExpenseTool::name,
      )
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
      ExpenseTool.Reminder -> item(key = "daily-reminder") {
        val reminder = state.dailyReminder
        AppPanel {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppSwitchRow(
              title = "每晚记账提醒",
              subtitle = "若当天还没有记账记录，将在设定时间推送一条本地提醒",
              checked = reminder.enabled,
              onCheckedChange = { checked ->
                ledger.updateDailyReminder(reminder.copy(enabled = checked))
              },
              enabled = !state.busy,
            )
            AppPickerField(
              label = "提醒时间",
              value = reminder.formattedTime,
              placeholder = "21:00",
              expanded = pickingReminderTime,
              enabled = !state.busy && reminder.enabled,
              onClick = { pickingReminderTime = true },
            )
            Text(
              "提醒由本机定时触发，点击通知可直接打开「记一笔」。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
  if (tool == ExpenseTool.Categories) categoryDraft?.let {
    ExpenseCategoryEditor(it, categories, state.busy, state.error, ledger::updateSettings) {
      categoryDraft = null
      ledger.clearFeedback()
    }
  }
  if (pickingReminderTime) {
    val reminder = state.dailyReminder
    AppTimePickerModal(
      title = "选择每日记账提醒时间",
      currentTime = reminder.formattedTime,
      minuteStep = 5,
      onDismiss = { pickingReminderTime = false },
      onConfirm = { chosen ->
        val parts = chosen.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: reminder.hour
        val m = parts.getOrNull(1)?.toIntOrNull() ?: reminder.minute
        ledger.updateDailyReminder(reminder.copy(hour = h, minute = m))
        pickingReminderTime = false
      },
    )
  }
}
