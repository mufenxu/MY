package cn.pxyb.mycontrol.ui.feature.expenses

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDueBill
import cn.pxyb.mycontrol.data.dueExpenseBills
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.hasNotificationListenerPermission
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.display.AppDivider
import cn.pxyb.mycontrol.ui.components.display.AppSwitchRow
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackBanner
import cn.pxyb.mycontrol.ui.components.feedback.AppFeedbackType
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.feedback.LocalAppFeedback
import cn.pxyb.mycontrol.ui.components.filter.AppFilterBar
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.layout.AppInsetPanel
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.AppSubPage
import cn.pxyb.mycontrol.ui.components.picker.AppTimePickerModal
import cn.pxyb.mycontrol.ui.theme.ColorTokens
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
  val context = LocalContext.current
  val feedback = LocalAppFeedback.current
  var listenerGranted by remember { mutableStateOf(hasNotificationListenerPermission(context)) }
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
    listenerGranted = hasNotificationListenerPermission(context)
    ledger.refreshCapturedExpenses()
  }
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
      ExpenseTool.Reminder -> {
        item(key = "auto-capture") {
          val capture = state.autoCapture
          AppPanel {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
              AppSwitchRow(
                title = "自动记账捕获",
                subtitle = "本地监听微信、支付宝及银行消费通知，弹出快捷入账提醒",
                checked = capture.enabled,
                onCheckedChange = { checked ->
                  ledger.updateAutoCapture(capture.copy(enabled = checked))
                },
                enabled = !state.busy,
              )
              AppInsetPanel(
                containerColor = if (listenerGranted) ColorTokens.Green.container else ColorTokens.Amber.container,
              ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text(
                    text = if (listenerGranted) "已获得系统「通知使用权」" else "尚未开启系统「通知使用权」",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (listenerGranted) ColorTokens.Green.foreground else ColorTokens.Amber.foreground,
                  )
                  Text(
                    text = if (listenerGranted) {
                      "解析完全在手机本地进行，不上传原始通知内容；命中消费后将发出带「一键入账」按钮的本地提醒。"
                    } else {
                      "需要在系统设置中允许「智控中心」读取通知，开启后返回此页会自动刷新状态。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (!listenerGranted) {
                    AppSecondaryButton(
                      text = "前往系统开启通知使用权",
                      height = 40.dp,
                      onClick = {
                        runCatching {
                          context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                          )
                        }.onFailure {
                          feedback.show("无法打开系统通知使用权设置，请在系统设置中手动开启。", true)
                        }
                      },
                      modifier = Modifier.fillMaxWidth(),
                    )
                  }
                }
              }
              if (capture.enabled) {
                AppDivider()
                AppSwitchRow(
                  title = "微信支付",
                  subtitle = "识别微信付款、收款与退款通知",
                  checked = capture.wechatEnabled,
                  onCheckedChange = { ledger.updateAutoCapture(capture.copy(wechatEnabled = it)) },
                  enabled = !state.busy,
                )
                AppSwitchRow(
                  title = "支付宝",
                  subtitle = "识别支付宝付款、花呗、退款与收款通知",
                  checked = capture.alipayEnabled,
                  onCheckedChange = { ledger.updateAutoCapture(capture.copy(alipayEnabled = it)) },
                  enabled = !state.busy,
                )
                AppSwitchRow(
                  title = "银行 App 与动账短信",
                  subtitle = "识别主流银行 App 与短信中的消费、入账及退款",
                  checked = capture.bankSmsEnabled,
                  onCheckedChange = { ledger.updateAutoCapture(capture.copy(bankSmsEnabled = it)) },
                  enabled = !state.busy,
                )
              }
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSecondaryButton(
                  text = "发送测试捕获通知",
                  height = 40.dp,
                  enabled = !state.busy,
                  onClick = {
                    val posted = ledger.triggerSampleCapture(context)
                    feedback.show(
                      if (posted) "已发送测试通知，可在通知栏一键入账或返回记账首页查看。"
                      else "已加入记账首页待确认列表（系统通知权限未开启时不会弹窗）。",
                      false,
                    )
                  },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
        item(key = "daily-reminder") {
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
