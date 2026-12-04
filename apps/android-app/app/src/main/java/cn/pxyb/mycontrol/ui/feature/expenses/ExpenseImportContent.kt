package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cn.pxyb.mycontrol.data.ExpenseCategory
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.canMatchExpense
import cn.pxyb.mycontrol.data.expenseCategoryLabel
import cn.pxyb.mycontrol.data.formatExpenseAmount
import cn.pxyb.mycontrol.ui.components.button.AppButton
import cn.pxyb.mycontrol.ui.components.button.AppSecondaryButton
import cn.pxyb.mycontrol.ui.components.display.AppActionRow
import cn.pxyb.mycontrol.ui.components.feedback.AppLoadingState
import cn.pxyb.mycontrol.ui.components.input.AppSwitch
import cn.pxyb.mycontrol.ui.components.layout.AppPanel

internal fun LazyListScope.expenseImportContent(
  state: ExpenseLedgerUiState,
  categories: List<ExpenseCategory>,
  ledger: ExpenseLedgerStateHolder,
  onPickFile: () -> Unit,
) {
  val preview = state.importPreview
  if (preview == null) {
    item(key = "import-picker") {
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("导入微信支付或支付宝账单", style = MaterialTheme.typography.titleMedium)
          Text("请选择下载并解压后的 CSV 或 XLSX 文件。预览可调整分类、勾选支出并查看重复项。",
            style = MaterialTheme.typography.bodyMedium)
          if (state.busy) {
            AppLoadingState("正在读取账单")
          } else {
            AppButton("选择账单文件", onPickFile, Modifier.fillMaxWidth())
          }
        }
      }
    }
    return
  }

  val selected = preview.entries.count { it.sourceKey !in state.excludedImports }
  val manualByAmount = state.entries.asSequence().filter { it.sourceKey == null && it.kind == ExpenseKind.Spending }
    .groupBy { it.date to it.amountCents }
  item(key = "import-summary") {
    AppPanel {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${preview.provider}账单预览", style = MaterialTheme.typography.titleMedium)
        Text("可导入 ${preview.entries.size} 笔 · 重复 ${preview.duplicates} 笔 · 跳过 ${preview.skipped} 笔",
          style = MaterialTheme.typography.bodyMedium)
        Text("收入、退款、未付款及缺少有效金额或单号的记录计入跳过。",
          style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          AppSecondaryButton("取消", ledger::discardImport, Modifier.weight(1f), enabled = !state.busy)
          AppButton("导入 ${selected} 笔", ledger::confirmImport, Modifier.weight(1f),
            enabled = selected > 0, loading = state.busy)
        }
      }
    }
  }
  if (state.settings.accounts.isNotEmpty()) {
    items(preview.entries.groupingBy(ExpenseEntry::paymentMethod).eachCount().entries.toList(), key = { "payment-${it.key}" }) { (group, count) ->
      ExpenseAccountChoice(
        "${group.ifBlank { "未注明付款方式" }} · $count 笔",
        state.settings.accounts, state.importAccounts[group], !state.busy,
      ) { ledger.setImportAccount(group, it) }
    }
  }
  items(preview.entries, key = { requireNotNull(it.sourceKey) }) { entry ->
    val key = requireNotNull(entry.sourceKey)
    val included = key !in state.excludedImports
    val chosenAccount = state.importAccounts[entry.paymentMethod]
    val chosenMatch = state.importMatches[key]
    val occupied = state.importMatches.asSequence().filter { it.key != key && it.key !in state.excludedImports }
      .map { it.value }.toSet()
    val incoming = entry.copy(accountId = chosenAccount)
    val merchant = entry.note.substringBefore(" · ").trim()
    val candidates = manualByAmount[entry.date to entry.amountCents].orEmpty()
      .filter { it.backupId !in occupied && incoming.canMatchExpense(it) }
      .sortedByDescending { merchant.isNotBlank() && it.note.contains(merchant, ignoreCase = true) }
    AppPanel {
      Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppActionRow(
          title = "${entry.date} · ¥${formatExpenseAmount(entry.amountCents)}",
          subtitle = listOf(entry.note, entry.paymentMethod).filter(String::isNotBlank).joinToString(" · "),
          trailingContent = {
            AppSwitch(
              included, { ledger.toggleImport(key) }, enabled = !state.busy,
              modifier = Modifier.semantics { contentDescription = "导入这笔支出" },
            )
          },
        )
        if (candidates.isNotEmpty()) {
          ExpenseChoice("疑似已手记", chosenMatch, listOf(null to "作为新账目导入") + candidates.map {
            it.backupId to it.note.ifBlank { categories.expenseCategoryLabel(it.categoryId) }
          }, included && !state.busy) { ledger.setImportMatch(key, it) }
        }
        if (chosenMatch == null) {
          ExpenseCategoryChoice(categories, entry.categoryId, included && !state.busy) {
            ledger.setImportCategory(key, it)
          }
        }
      }
    }
  }
}
