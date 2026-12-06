package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.stateDescription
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
import cn.pxyb.mycontrol.ui.components.dialog.AppDialog
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.input.AppTextField
import cn.pxyb.mycontrol.ui.components.layout.AppHeaderIconButton
import cn.pxyb.mycontrol.ui.components.layout.AppPanel
import java.time.YearMonth

internal fun LazyListScope.expenseCategoryManager(
  categories: List<ExpenseCategory>,
  busy: Boolean,
  expandedId: String?,
  onExpand: (String?) -> Unit,
  onEdit: (ExpenseCategory) -> Unit,
) {
  item(key = "new-category") {
    AppButton("新增一级分类", onClick = { onEdit(ExpenseCategory(newExpenseId(), "")) },
      enabled = !busy, modifier = Modifier.fillMaxWidth())
  }
  val groups = categories.groupBy(ExpenseCategory::parentId)
  groups[null].orEmpty().forEach { root ->
    val children = groups[root.id].orEmpty()
    val expanded = root.id == expandedId
    item(key = root.id) {
      AppPanel {
        AppActionRow(
          root.label,
          modifier = Modifier.semantics { stateDescription = if (expanded) "已展开" else "已折叠" },
          subtitle = if (root.archived) "已停用" else "${children.size} 个子分类",
          enabled = !busy,
          onClick = { onExpand(root.id.takeUnless { expanded }) },
          leadingContent = { ExpenseCategoryIcon(root.id, root.label, circular = true) },
          trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
              AppHeaderIconButton(
                Icons.Outlined.MoreVert, "管理${root.label}", onClick = { onEdit(root) },
                enabled = !busy, useTopBarIcon = false,
              )
              Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
        )
        if (expanded) {
          ExpenseSubcategoryGrid(children + listOf(null), { it?.id ?: "add" }) { child ->
            if (child != null) {
              ExpenseSubcategoryTile(
                title = child.label,
                detail = "已停用".takeIf { child.archived || root.archived },
                enabled = !busy,
                onClick = { onEdit(child) },
              ) {
                ExpenseCategoryIcon(child.id, child.label, root.id, circular = true)
              }
            } else {
              ExpenseSubcategoryTile(
                title = "添加", enabled = !busy && !root.archived,
                onClick = { onEdit(ExpenseCategory(newExpenseId(), "", parentId = root.id)) },
              ) {
                val colors = MaterialTheme.colorScheme
                Box(
                  Modifier.size(44.dp).border(1.dp, colors.outlineVariant, CircleShape),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(Icons.Outlined.Add, contentDescription = null, tint = colors.onSurfaceVariant)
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
internal fun ExpenseCategoryEditor(
  draft: ExpenseCategory,
  categories: List<ExpenseCategory>,
  busy: Boolean,
  error: String?,
  onChange: ChangeExpenseSettings,
  onDismiss: () -> Unit,
) {
  var label by remember(draft) { mutableStateOf(draft.label) }
  val name = label.trim()
  val existing = categories.firstOrNull { it.id == draft.id }
  val parent = categories.firstOrNull { it.id == draft.parentId }
  fun hasDuplicate(rows: List<ExpenseCategory>) = rows.any {
    it.id != draft.id && it.parentId == draft.parentId && it.label.equals(name, ignoreCase = true)
  }
  val duplicate = name.isNotBlank() && hasDuplicate(categories)
  AppDialog(
    title = when {
      existing != null -> "编辑分类"
      parent != null -> "新增子分类"
      else -> "新增一级分类"
    },
    subtitle = parent?.let { "所属分类 · ${it.label}" },
    onDismissRequest = onDismiss,
  ) {
    Column(
      Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      AppTextField(label, { label = it.take(EXPENSE_NAME_MAX_LENGTH) }, label = "分类名称",
        enabled = !busy, errorMessage = "同组已存在这个名称。".takeIf { duplicate })
      error?.let { ExpenseInputError(it) }
      if (existing != null && existing.id != OTHER_EXPENSE_CATEGORY && existing.parentId == null &&
        !existing.archived && categories.any { it.parentId == existing.id }
      ) {
        Text("停用后，子分类也会从新记账的选择中隐藏。", style = MaterialTheme.typography.bodySmall)
      }
      ExpenseEditorButtons(onDismiss, busy, name.isNotBlank() && !duplicate) {
        onChange({ latest ->
          val current = latest.allCategories()
          if (hasDuplicate(current)) throw ExpenseLedgerException("同组已存在这个名称。")
          val parent = current.firstOrNull { it.id == draft.parentId }
          if (draft.parentId != null && (parent == null || parent.parentId != null || (parent.archived && existing == null))) {
            throw ExpenseLedgerException("所属分类已变化，请重新打开分类管理。")
          }
          latest.copy(categories = latest.categories.filterNot { it.id == draft.id } + draft.copy(label = name))
        }, onDismiss)
      }
      if (existing != null && existing.id != OTHER_EXPENSE_CATEGORY) {
        AppSecondaryButton(
          if (existing.archived) "恢复分类" else "停用分类",
          onClick = {
            onChange({ latest ->
              latest.copy(categories = latest.categories.filterNot { it.id == existing.id } +
                existing.copy(archived = !existing.archived))
            }, onDismiss)
          },
          enabled = !busy, modifier = Modifier.fillMaxWidth(), height = 40.dp,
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
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text("月预算额度", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            current.original?.let {
              AppHeaderIconButton(Icons.Outlined.DeleteOutline, "删除预算", onClick = { deleting = it },
                enabled = !busy, iconTint = MaterialTheme.colorScheme.error)
            }
          }
          ExpenseCategoryChoice(categories, current.categoryId, !busy, label = "预算范围", allLabel = "整月总预算") {
            draft = current.copy(categoryId = it.ifEmpty { null })
          }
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
