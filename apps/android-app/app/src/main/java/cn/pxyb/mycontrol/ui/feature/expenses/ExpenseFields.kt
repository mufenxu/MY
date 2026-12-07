package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.R
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAccountType
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.selectableExpenseCategories
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppPickerField
import cn.pxyb.mycontrol.ui.components.input.AppSelectField
import cn.pxyb.mycontrol.ui.components.input.AppSelectOption
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import cn.pxyb.mycontrol.ui.components.layout.adaptiveGridColumnCount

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
  label: String = "分类",
  allLabel: String? = null,
  showArchived: Boolean = false,
  onSelect: (String) -> Unit,
) {
  var picking by rememberSaveable { mutableStateOf(false) }
  val options = remember(categories, value, showArchived) {
    if (showArchived) categories else categories.selectableExpenseCategories(value)
  }
  val selected = options.firstOrNull { it.id == value }
  AppPickerField(
    label = label,
    value = selected?.let { categories.expenseCategoryLabel(it.id) } ?: allLabel.orEmpty(),
    placeholder = "请选择分类",
    enabled = enabled && (options.isNotEmpty() || allLabel != null),
    expanded = picking,
    onClick = { picking = true },
  )
  if (picking) {
    val groups = remember(options) { options.groupBy(ExpenseCategory::parentId) }
    var expandedId by rememberSaveable {
      mutableStateOf(selected?.let { it.parentId ?: it.id })
    }
    val pick: (String) -> Unit = {
      picking = false
      onSelect(it)
    }
    AppDialog(title = label, onDismissRequest = { picking = false }) {
      LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allLabel != null) {
          item(key = "all") {
            AppPanel(selected = value == null, enabled = enabled, onClick = { pick("") }) {
              AppActionRow(allLabel, modifier = Modifier.semantics { this.selected = value == null },
                trailingContent = null)
            }
          }
        }
        groups[null].orEmpty().forEach { root ->
          val children = groups[root.id].orEmpty()
          val expanded = expandedId == root.id
          val rootSelected = root.id == value
          item(key = root.id) {
            AppPanel(selected = rootSelected) {
              AppActionRow(
                title = root.label,
                modifier = Modifier.semantics { this.selected = rootSelected },
                subtitle = "已停用".takeIf { root.archived },
                enabled = enabled && (showArchived || !root.archived || rootSelected),
                onClick = { pick(root.id) },
                leadingContent = { ExpenseCategoryIcon(root.id, root.label, circular = true, selected = rootSelected) },
                trailingContent = {
                  if (children.isNotEmpty()) {
                    ExpenseCategoryExpandButton(root.label, expanded, enabled) {
                      expandedId = root.id.takeUnless { expanded }
                    }
                  } else if (rootSelected) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  }
                },
              )
              if (expanded && children.isNotEmpty()) {
                ExpenseSubcategoryGrid(children, ExpenseCategory::id, modifier = Modifier.selectableGroup()) { child ->
                  val childSelected = child.id == value
                  ExpenseSubcategoryTile(
                    title = child.label,
                    detail = "已停用".takeIf { child.archived || root.archived },
                    enabled = enabled,
                    selected = childSelected,
                    onClick = { pick(child.id) },
                  ) {
                    ExpenseCategoryIcon(child.id, child.label, root.id, circular = true, selected = childSelected)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun <T> ExpenseSubcategoryGrid(
  items: List<T>,
  itemKey: (T) -> Any,
  modifier: Modifier = Modifier,
  minCellWidth: Dp = 54.dp,
  content: @Composable (T) -> Unit,
) {
  BoxWithConstraints(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
    val spacing = 4.dp
    val columns = adaptiveGridColumnCount(maxWidth, LocalDensity.current.fontScale, minCellWidth, 5, spacing)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      items.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
          row.forEach { item ->
            key(itemKey(item)) {
              Box(Modifier.weight(1f)) { content(item) }
            }
          }
          repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
  }
}

@Composable
internal fun ExpenseSubcategoryTile(
  title: String,
  detail: String? = null,
  amount: String? = null,
  enabled: Boolean = true,
  selected: Boolean = false,
  onClick: (() -> Unit)? = null,
  icon: @Composable () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  AppPanel(
    modifier = Modifier.heightIn(min = 48.dp),
    containerColor = Color.Transparent,
    enabled = enabled,
    selected = selected,
    onClick = onClick,
  ) {
    Column(
      Modifier.fillMaxWidth().padding(vertical = 4.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      icon()
      Text(
        title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
        color = when {
          !enabled -> colors.onSurfaceVariant
          selected -> colors.primary
          else -> colors.onSurface
        },
        maxLines = 2, overflow = TextOverflow.Ellipsis,
      )
      amount?.let { Text(it, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
      detail?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
      }
    }
  }
}

@Composable
internal fun ExpenseCategoryExpandButton(label: String, expanded: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
  AppHeaderIconButton(
    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
    if (expanded) "收起${label}子分类" else "展开${label}子分类",
    onClick = onClick, enabled = enabled, useTopBarIcon = false,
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
