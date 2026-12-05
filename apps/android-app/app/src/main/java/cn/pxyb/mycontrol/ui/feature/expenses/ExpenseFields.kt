package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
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
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption

@Composable
internal fun <T> ExpenseChoice(
  label: String,
  value: T?,
  options: List<Pair<T, String>>,
  enabled: Boolean = true,
  modifier: Modifier = Modifier,
  externalLabel: Boolean = false,
  compact: Boolean = false,
  optionLeadingContent: (@Composable (AppSelectOption<T>) -> Unit)? = null,
  onSelect: (T) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  AppSelectField(
    label = label, value = value,
    options = options.map { (id, title) -> AppSelectOption(id, title) },
    onValueChange = onSelect, expanded = expanded, onExpandedChange = { expanded = it },
    enabled = enabled, modifier = modifier, externalLabel = externalLabel,
    compact = compact, singleLineValue = true,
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
  label: String = "分类",
  onSelect: (String) -> Unit,
) {
  val options = categories.filter { !it.archived || it.id == value }
  ExpenseChoice(
    label, value, options.map { it.id to it.label }, enabled, modifier, externalLabel,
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
  modifier: Modifier = Modifier,
  compact: Boolean = false,
  onSelect: (String?) -> Unit,
) {
  val choices = buildList {
    if (optional) add(null to "未关联账户")
    accounts.filter { (!it.archived || it.id == value) && it.id != excludeId }.forEach {
      add(it.id to if (it.archived) "${it.name} · 已归档" else it.name)
    }
  }
  ExpenseChoice(
    label, value, choices, enabled = enabled && choices.isNotEmpty(), modifier = modifier, compact = compact,
    optionLeadingContent = { option -> ExpenseAccountIcon(accounts.firstOrNull { it.id == option.value }) },
    onSelect = onSelect,
  )
}

@Composable
private fun ExpenseAccountIcon(account: ExpenseAccount?) {
  val name = account?.name.orEmpty()
  val size = Modifier.size(24.dp)
  val logo = when {
    name.startsWith("微信") || name in listOf("零钱", "零钱通") || name.equals("WeChat Pay", ignoreCase = true) ->
      R.drawable.expense_payment_wechat
    name.startsWith("支付宝") || name in listOf("余额宝", "花呗", "蚂蚁花呗") || name.equals("Alipay", ignoreCase = true) ->
      R.drawable.expense_payment_alipay
    else -> null
  }
  if (logo != null) {
    Image(painterResource(logo), contentDescription = null, modifier = size)
  } else {
    val icon = when (account?.type) {
      ExpenseAccountType.Cash -> Icons.Outlined.Payments
      ExpenseAccountType.DebitCard, ExpenseAccountType.CreditCard -> Icons.Outlined.CreditCard
      ExpenseAccountType.Wallet -> Icons.Outlined.AccountBalanceWallet
      null -> Icons.Outlined.RemoveCircleOutline
    }
    Icon(icon, contentDescription = null, modifier = size)
  }
}

@Composable
internal fun ExpenseInputError(message: String) {
  Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
