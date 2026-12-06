package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_NAME_MAX_LENGTH
import cn.pxyb.mycontrol.data.EXPENSE_NOTE_MAX_LENGTH
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseDueBill
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseFrequency
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpensePreset
import cn.pxyb.mycontrol.data.ExpenseRecurring
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.data.parseExpenseDate
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.picker.AppDatePickerModal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal typealias ChangeExpenseSettings = ((ExpenseLedgerSettings) -> ExpenseLedgerSettings, () -> Unit) -> Unit

private data class PresetDraft(
  val id: String = newExpenseId(),
  val name: String = "",
  val amount: String = "",
  val category: String? = null,
  val legacyPaymentMethod: String = "",
  val note: String = "",
  val startsOn: String = LocalDate.now().toString(),
  val frequency: ExpenseFrequency = ExpenseFrequency.Monthly,
  val enabled: Boolean = true,
  val accountId: String? = null,
)

@Composable
internal fun ExpensePresetManager(
  settings: ExpenseLedgerSettings,
  categories: List<ExpenseCategory>,
  busy: Boolean,
  recurring: Boolean,
  onChange: ChangeExpenseSettings,
) {
  var draft by remember { mutableStateOf<PresetDraft?>(null) }
  var deleting by remember { mutableStateOf<PresetDraft?>(null) }
  val current = draft
  val plans = settings.recurring.associateBy { it.preset.id }
  val presets = if (recurring) settings.recurring.map(ExpenseRecurring::preset) else settings.templates
  val noun = if (recurring) "周期账单" else "常用模板"
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (current == null) {
      AppButton("新建$noun", onClick = { draft = PresetDraft() }, enabled = !busy, modifier = Modifier.fillMaxWidth())
      if (presets.isEmpty()) {
        Text(if (recurring) "设定固定支出，到期后确认入账。" else "保存常用金额和分类，记账时一键填入。",
          style = MaterialTheme.typography.bodyMedium)
      }
    } else {
      val cents = parseExpenseCents(current.amount)
      val category = current.category
      val today = LocalDate.now()
      val start = parseExpenseDate(current.startsOn)
      val existingPlan = plans[current.id]
      val exists = presets.any { it.id == current.id }
      val dateValid = !recurring || (start != null && (start >= today || start == existingPlan?.startsOn))
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (exists) "编辑$noun" else "新建$noun", style = MaterialTheme.typography.titleMedium,
              modifier = Modifier.weight(1f))
            if (exists) {
              AppHeaderIconButton(
                Icons.Outlined.DeleteOutline, "删除$noun", onClick = { deleting = current },
                enabled = !busy, iconTint = MaterialTheme.colorScheme.error,
              )
            }
          }
          AppTextField(current.name, { draft = current.copy(name = it.take(EXPENSE_NAME_MAX_LENGTH)) },
            label = "名称", enabled = !busy)
          ExpenseAmountField(current.amount, !busy) { draft = current.copy(amount = it) }
          ExpenseCategoryChoice(categories, category, !busy) { draft = current.copy(category = it) }
          if (settings.accounts.isNotEmpty()) {
            ExpenseAccountChoice("付款账户", settings.accounts, current.accountId, !busy) {
              draft = current.copy(accountId = it)
            }
          }
          AppTextField(current.note, { draft = current.copy(note = it.take(EXPENSE_NOTE_MAX_LENGTH)) },
            label = "备注（选填）", enabled = !busy)
          if (recurring) {
            ExpenseChoice("频率", current.frequency, ExpenseFrequency.entries.map { it to it.label }, !busy) {
              draft = current.copy(frequency = it)
            }
            ExpenseToolDateField(
              "首次到期日", current.startsOn, today, !busy, allowFuture = true,
              error = "请选择今天或之后的日期。".takeUnless { dateValid },
            ) { draft = current.copy(startsOn = it) }
            ExpenseChoice("周期状态", current.enabled, listOf(true to "启用", false to "暂停"), !busy) {
              draft = current.copy(enabled = it)
            }
          }
          ExpenseEditorButtons(onCancel = { draft = null }, busy, current.name.isNotBlank() && cents != null &&
            category != null && dateValid, onSave = {
              val preset = ExpensePreset(
                current.id, current.name.trim(), requireNotNull(cents), requireNotNull(category),
                current.legacyPaymentMethod, current.note.trim(), current.accountId,
              )
              onChange({ latest ->
                if (recurring) {
                  requireNotNull(start)
                  val adjustedStart = if (existingPlan != null && existingPlan.frequency != current.frequency)
                    maxOf(start, today) else start
                  val updated = ExpenseRecurring(preset, adjustedStart, current.frequency, current.enabled)
                  val plansById = latest.recurring.associateBy { it.preset.id } + (preset.id to updated)
                  latest.copy(recurring = plansById.values.toList())
                } else {
                  val presetsById = latest.templates.associateBy(ExpensePreset::id) + (preset.id to preset)
                  latest.copy(templates = presetsById.values.toList())
                }
              }) { draft = null }
            })
        }
      }
    }
    presets.forEach { preset ->
      val plan = plans[preset.id].takeIf { recurring }
      AppPanel {
        AppActionRow(
          title = preset.name,
          subtitle = buildList {
            add(categories.expenseCategoryLabel(preset.categoryId))
            val accountLabel = settings.accounts.firstOrNull { it.id == preset.accountId }?.name
              ?: preset.paymentMethod.takeIf(String::isNotBlank)
            accountLabel?.let { add(it) }
            if (plan != null) add(if (plan.enabled) "${plan.frequency.label} · 首期 ${plan.startsOn}" else "已暂停")
          }.joinToString(" · "),
          enabled = !busy,
          onClick = {
            draft = PresetDraft(
              preset.id, preset.name, formatExpenseAmount(preset.amountCents), preset.categoryId,
              preset.paymentMethod, preset.note, (plan?.startsOn ?: LocalDate.now()).toString(),
              plan?.frequency ?: ExpenseFrequency.Monthly, plan?.enabled ?: true,
              preset.accountId,
            )
          },
          trailingContent = { ExpenseMoney(preset.amountCents) },
        )
      }
    }
  }
  deleting?.let { target ->
    AppConfirmDialog(
      "删除$noun？", target.name, "删除", onDismiss = { deleting = null },
      onConfirm = {
        deleting = null
        onChange({ settings ->
          if (recurring) settings.copy(recurring = settings.recurring.filterNot { it.preset.id == target.id })
          else settings.copy(templates = settings.templates.filterNot { it.id == target.id })
        }) { draft = null }
      }, icon = Icons.Outlined.DeleteOutline, danger = true,
    )
  }
}

@Composable
internal fun ExpenseBillEditor(
  bill: ExpenseDueBill,
  today: LocalDate,
  busy: Boolean,
  accounts: List<ExpenseAccount>,
  onCancel: () -> Unit,
  onSave: (ExpenseEntry) -> Unit,
  onSkip: () -> Unit,
) {
  val preset = bill.plan.preset
  var date by remember(bill.key) { mutableStateOf(bill.date.toString()) }
  var amount by remember(bill.key) { mutableStateOf(formatExpenseAmount(preset.amountCents)) }
  var note by remember(bill.key) { mutableStateOf(preset.note) }
  var accountId by remember(bill.key) {
    mutableStateOf(preset.accountId?.takeIf { id -> accounts.any { it.id == id && !it.archived } })
  }
  val paidOn = parseExpenseDate(date)?.takeIf { it <= today }
  val cents = parseExpenseCents(amount)
  AppPanel {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text("确认 ${preset.name}", style = MaterialTheme.typography.titleMedium)
      Text("本期应付日 ${bill.date}", style = MaterialTheme.typography.bodyMedium)
      ExpenseAmountField(amount, !busy) { amount = it }
      ExpenseToolDateField("实际付款日", date, today, !busy, allowFuture = false,
        error = "请输入今天或更早的日期。".takeIf { paidOn == null }) { date = it }
      if (accounts.isNotEmpty()) {
        ExpenseAccountChoice("付款账户", accounts, accountId, !busy) { accountId = it }
      }
      AppTextField(note, { note = it.take(EXPENSE_NOTE_MAX_LENGTH) }, label = "备注（选填）", enabled = !busy)
      ExpenseEditorButtons(onCancel, busy, cents != null && paidOn != null) {
        onSave(ExpenseEntry(requireNotNull(paidOn), requireNotNull(cents), preset.categoryId,
          note.trim().ifBlank { preset.name }, paymentMethod = preset.paymentMethod, sourceKey = bill.key, accountId = accountId))
      }
      AppSecondaryButton("跳过本期", onClick = onSkip, enabled = !busy, modifier = Modifier.fillMaxWidth(), height = 40.dp)
    }
  }
}

@Composable
internal fun ExpenseAmountField(value: String, enabled: Boolean, onChange: (String) -> Unit) {
  AppTextField(
    value, onChange, label = "金额（元）", placeholder = "0.00",
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = enabled,
    errorMessage = "请输入大于 0 的金额，最多两位小数。".takeIf { value.isNotBlank() && parseExpenseCents(value) == null },
  )
}

@Composable
internal fun ExpenseMoney(cents: Long) {
  Text("¥${formatExpenseAmount(cents)}", style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun ExpenseEditorButtons(onCancel: () -> Unit, busy: Boolean, valid: Boolean, onSave: () -> Unit) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    AppSecondaryButton("取消", onCancel, Modifier.weight(1f), enabled = !busy)
    AppButton("保存", onSave, Modifier.weight(1f), enabled = valid, loading = busy)
  }
}

@Composable
internal fun ExpenseToolDateField(
  label: String,
  value: String,
  today: LocalDate,
  enabled: Boolean,
  allowFuture: Boolean,
  error: String?,
  onChange: (String) -> Unit,
) {
  var choosing by remember { mutableStateOf(false) }
  AppTextField(
    value, onChange, label = label, placeholder = "YYYY-MM-DD", enabled = enabled, clearable = false,
    errorMessage = error,
    trailingIcon = {
      AppHeaderIconButton(Icons.Outlined.CalendarMonth, "选择日期", onClick = { choosing = true }, enabled = enabled)
    },
  )
  if (choosing) {
    val distance = ChronoUnit.DAYS.between(today, parseExpenseDate(value) ?: today)
    AppDatePickerModal(
      title = label, currentDate = value, onDismiss = { choosing = false }, onConfirm = onChange, today = today,
      daysCount = if (allowFuture) distance.coerceIn(365L, 3650L).toInt() + 1 else 1,
      pastDaysCount = (-distance).coerceIn(90L, 3650L).toInt(),
    )
  }
}
