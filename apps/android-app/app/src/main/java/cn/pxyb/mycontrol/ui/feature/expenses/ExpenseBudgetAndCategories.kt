package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.EXPENSE_NAME_MAX_LENGTH
import cn.pxyb.mycontrol.data.OTHER_EXPENSE_CATEGORY
import cn.pxyb.mycontrol.data.ExpenseBudget
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseLedgerException
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.data.newExpenseId
import cn.pxyb.mycontrol.data.parseExpenseCents
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.dialog.AppConfirmDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import java.time.YearMonth

@Composable
internal fun ExpenseCategoryManager(
  categories: List<ExpenseCategory>,
  busy: Boolean,
  onChange: ChangeExpenseSettings,
) {
  var draft by remember { mutableStateOf<ExpenseCategory?>(null) }
  val current = draft
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (current == null) {
      AppButton("新增分类", onClick = { draft = ExpenseCategory(newExpenseId(), "") },
        enabled = !busy, modifier = Modifier.fillMaxWidth())
    } else {
      val name = current.label.trim()
      val duplicate = name.isNotBlank() && categories.any { it.id != current.id && it.label.equals(name, true) }
      val existing = categories.firstOrNull { it.id == current.id }
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(if (existing == null) "新增分类" else "编辑分类", style = MaterialTheme.typography.titleMedium)
          AppTextField(current.label, { draft = current.copy(label = it.take(EXPENSE_NAME_MAX_LENGTH)) },
            label = "分类名称", enabled = !busy, errorMessage = "已存在同名分类。".takeIf { duplicate })
          ExpenseEditorButtons({ draft = null }, busy, name.isNotBlank() && !duplicate) {
            onChange({ latest ->
              if (latest.allCategories().any { it.id != current.id && it.label.equals(name, true) }) {
                throw ExpenseLedgerException("已存在同名分类。")
              }
              latest.copy(categories = latest.categories.filterNot { it.id == current.id } + current.copy(label = name))
            }) { draft = null }
          }
          if (existing != null && existing.id != OTHER_EXPENSE_CATEGORY) {
            AppSecondaryButton(
              if (existing.archived) "恢复分类" else "停用分类",
              onClick = {
                onChange({ latest ->
                  latest.copy(categories = latest.categories.filterNot { it.id == current.id } +
                    existing.copy(archived = !existing.archived))
                }) { draft = null }
              },
              enabled = !busy, modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    }
    categories.forEach { category ->
      AppPanel {
        AppActionRow(
          category.label,
          subtitle = "已停用".takeIf { category.archived },
          enabled = !busy,
          onClick = { draft = category },
          leadingContent = { ExpenseCategoryIcon(category.id, category.label) },
        )
      }
    }
  }
}

private data class BudgetDraft(val original: ExpenseBudget?, val categoryId: String?, val amount: String)

@Composable
internal fun ExpenseBudgetManager(state: ExpenseLedgerUiState, categories: List<ExpenseCategory>, onChange: ChangeExpenseSettings) {
  var month by remember(state.toolMonth) { mutableStateOf(state.toolMonth) }
  var draft by remember { mutableStateOf<BudgetDraft?>(null) }
  var deleting by remember { mutableStateOf<ExpenseBudget?>(null) }
  val current = draft
  val busy = state.busy
  val settings = state.settings
  val availableMonths = remember(state.snapshot, month) {
    val present = YearMonth.now()
    val found = (0L..12L).mapTo(mutableSetOf(month)) { present.plusMonths(it) }
    state.entries.mapTo(found) { YearMonth.from(it.date) }
    settings.budgets.mapTo(found) { it.month }
    found.sortedDescending()
  }
  val monthBudgets = settings.budgets.filter { it.month == month }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    ExpenseChoice("预算月份", month, availableMonths.map { it to "${it.year}年${it.monthValue}月" }, !busy) {
      month = it
      draft = null
    }
    AppPanel {
      Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("预算提醒", style = MaterialTheme.typography.titleSmall)
          Text("用到预算的 80% 时在账本内提示。", style = MaterialTheme.typography.bodySmall)
        }
        AppSwitch(
          checked = settings.budgetWarnings,
          onCheckedChange = { enabled -> onChange({ it.copy(budgetWarnings = enabled) }) {} },
          enabled = !busy,
          modifier = Modifier.semantics { contentDescription = "预算提醒" },
        )
      }
    }
    if (current == null) {
      AppButton("设置月预算", onClick = { draft = BudgetDraft(null, null, "") },
        enabled = !busy, modifier = Modifier.fillMaxWidth())
    } else {
      val cents = parseExpenseCents(current.amount)
      val duplicate = monthBudgets.any { it.categoryId == current.categoryId && it != current.original }
      val options = listOf(null to "整月总预算") +
        categories.filter { !it.archived || it.id == current.categoryId }.map { it.id to it.label }
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("月预算额度", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            current.original?.let {
              AppHeaderIconButton(Icons.Outlined.DeleteOutline, "删除预算", onClick = { deleting = it },
                enabled = !busy, iconTint = MaterialTheme.colorScheme.error)
            }
          }
          ExpenseChoice("预算范围", current.categoryId, options, !busy) { draft = current.copy(categoryId = it) }
          ExpenseAmountField(current.amount, !busy) { draft = current.copy(amount = it) }
          if (duplicate) ExpenseInputError("这个月已有该范围的预算，请直接编辑已有预算。")
          ExpenseEditorButtons({ draft = null }, busy, !duplicate && cents != null) {
            val budget = ExpenseBudget(month, current.categoryId, requireNotNull(cents))
            onChange({ latest ->
              val updated = latest.budgets.filterNot { it == current.original }
              if (updated.any { it.month == month && it.categoryId == current.categoryId }) {
                throw ExpenseLedgerException("这个月已有该范围的预算。")
              }
              latest.copy(budgets = updated + budget)
            }) { draft = null }
          }
        }
      }
    }
    monthBudgets.forEach { budget ->
      AppPanel {
        AppActionRow(budget.categoryId?.let(categories::expenseCategoryLabel) ?: "整月总预算",
          enabled = !busy,
          onClick = { draft = BudgetDraft(budget, budget.categoryId, formatExpenseAmount(budget.amountCents)) },
          trailingContent = { ExpenseMoney(budget.amountCents) })
      }
    }
  }
  deleting?.let { budget ->
    AppConfirmDialog("删除这条预算？", "将移除此月份的预算额度。", "删除", icon = Icons.Outlined.DeleteOutline,
      danger = true, onDismiss = { deleting = null }, onConfirm = {
        deleting = null
        onChange({ it.copy(budgets = it.budgets.filterNot { row -> row == budget }) }) { draft = null }
      })
  }
}
