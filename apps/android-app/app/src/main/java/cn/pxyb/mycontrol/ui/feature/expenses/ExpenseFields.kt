package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.data.EXPENSE_PAYMENT_MAX_LENGTH
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.defaultExpensePayments
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton

@Composable
internal fun <T> ExpenseChoice(
  label: String,
  value: T?,
  options: List<Pair<T, String>>,
  enabled: Boolean = true,
  modifier: Modifier = Modifier,
  externalLabel: Boolean = false,
  optionLeadingContent: (@Composable (AppSelectOption<T>) -> Unit)? = null,
  onSelect: (T) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  AppSelectField(
    label = label, value = value,
    options = options.map { (id, title) -> AppSelectOption(id, title) },
    onValueChange = onSelect, expanded = expanded, onExpandedChange = { expanded = it },
    enabled = enabled, modifier = modifier, externalLabel = externalLabel,
    optionLeadingContent = optionLeadingContent,
  )
}

@Composable
internal fun ExpenseCategoryChoice(
  categories: List<ExpenseCategory>,
  value: String?,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  externalLabel: Boolean = false,
  onSelect: (String) -> Unit,
) {
  val options = categories.filter { !it.archived || it.id == value }
  ExpenseChoice(
    "分类", value, options.map { it.id to it.label }, enabled, modifier, externalLabel,
    optionLeadingContent = { ExpenseCategoryIcon(it.value, it.label) }, onSelect = onSelect,
  )
}

@Composable
internal fun ExpenseAccountChoice(
  label: String,
  accounts: List<ExpenseAccount>,
  value: String?,
  enabled: Boolean,
  optional: Boolean = true,
  excludeId: String? = null,
  onSelect: (String?) -> Unit,
) {
  val choices = buildList {
    if (optional) add(null to "未关联账户")
    accounts.filter { (!it.archived || it.id == value) && it.id != excludeId }.forEach {
      add(it.id to if (it.archived) "${it.name} · 已归档" else it.name)
    }
  }
  ExpenseChoice(label, value, choices, enabled = enabled && choices.isNotEmpty(), onSelect = onSelect)
}

internal fun ledgerPaymentOptions(entries: List<ExpenseEntry>, settings: ExpenseLedgerSettings): List<String> =
  (defaultExpensePayments + entries.map(ExpenseEntry::paymentMethod) +
    settings.templates.map { it.paymentMethod } + settings.recurring.map { it.preset.paymentMethod })
    .filter(String::isNotBlank).distinct()

@Composable
internal fun ExpensePaymentField(
  value: String,
  suggestions: List<String>,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  placeholder: String = "选择或输入支付方式",
  onChange: (String) -> Unit,
) {
  var picking by remember { mutableStateOf(false) }
  AppTextField(
    value = value,
    modifier = modifier,
    onValueChange = { onChange(it.take(EXPENSE_PAYMENT_MAX_LENGTH)) },
    label = "支付方式（选填）",
    placeholder = placeholder,
    enabled = enabled,
    trailingIcon = {
      AppHeaderIconButton(Icons.Outlined.ExpandMore, "选择支付方式", onClick = { picking = true }, enabled = enabled)
    },
  )
  if (picking) {
    AppDialog(title = "支付方式", onDismissRequest = { picking = false }) {
      Column(
        Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        (listOf("") + suggestions).forEach { method ->
          val name = method.trim()
          val logo = when {
            name.startsWith("微信") || name in listOf("零钱", "零钱通") || name.equals("WeChat Pay", ignoreCase = true) ->
              R.drawable.expense_payment_wechat
            name.startsWith("支付宝") || name in listOf("余额宝", "花呗", "蚂蚁花呗") || name.equals("Alipay", ignoreCase = true) ->
              R.drawable.expense_payment_alipay
            else -> null
          }
          val icon = when {
            logo != null -> null
            name.isEmpty() -> Icons.Outlined.RemoveCircleOutline
            name.startsWith("现金") -> Icons.Outlined.Payments
            "银行" in name || "借记卡" in name || "信用卡" in name || "储蓄卡" in name -> Icons.Outlined.CreditCard
            else -> Icons.Outlined.AccountBalanceWallet
          }
          AppActionRow(
            title = method.ifBlank { "留空" },
            icon = icon,
            leadingContent = logo?.let { resource ->
              @Composable {
                Image(painterResource(resource), contentDescription = null, modifier = Modifier.size(24.dp))
              }
            },
            onClick = { picking = false; onChange(method) },
          )
        }
      }
    }
  }
}

@Composable
internal fun ExpenseInputError(message: String) {
  Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
