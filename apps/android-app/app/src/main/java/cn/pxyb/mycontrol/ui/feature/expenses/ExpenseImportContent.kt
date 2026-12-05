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
import cn.pxyb.mycontrol.data.matchStatementRefunds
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
  duplicatesOnly: Boolean,
  onDuplicatesOnly: (Boolean) -> Unit,
  onPickFile: () -> Unit,
) {
  val preview = state.importPreview
  if (preview == null) {
    item(key = "import-picker") {
      AppPanel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text("导入微信支付或支付宝账单", style = MaterialTheme.typography.titleMedium)
          Text("请选择下载并解压后的 CSV 或 XLSX 文件。导入前可核对支出、退款和疑似重复项。",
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

  val manualByAmount = state.entries.asSequence().filter { it.sourceKey == null && it.kind == ExpenseKind.Spending }
    .groupBy { it.date to it.amountCents }
  val candidates = preview.entries.associate { entry ->
    val incoming = entry.copy(accountId = state.importAccounts[entry.paymentMethod])
    val merchant = entry.note.substringBefore(" · ").trim()
    entry.sourceKey to manualByAmount[entry.date to entry.amountCents].orEmpty()
      .filter(incoming::canMatchExpense)
      .sortedByDescending { merchant.isNotBlank() && it.note.contains(merchant, ignoreCase = true) }
  }
  val possible = candidates.count { (_, rows) -> rows.isNotEmpty() }
  val unresolved = candidates.count { (key, rows) ->
    rows.isNotEmpty() && key !in state.excludedImports && key !in state.importMatches
  }
  val includedExpenses = preview.entries.filterNot { it.sourceKey in state.excludedImports }
  val incoming = includedExpenses.map {
    it.copy(backupId = state.importMatches[it.sourceKey].orEmpty())
  }
  val refunds = state.snapshot.matchStatementRefunds(preview.refunds, incoming)
  val selected = includedExpenses.size + refunds.count { (refund, _) -> refund.id !in state.excludedImports }
  val occupied = state.importMatches.filterKeys { it !in state.excludedImports }
    .filterValues(String::isNotEmpty).entries.associate { (source, id) -> id to source }
  val skipped = preview.skipped + preview.refunds.size - refunds.size
  item(key = "import-summary") {
    AppPanel {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${preview.provider}账单预览", style = MaterialTheme.typography.titleMedium)
        Text("支出 ${preview.entries.size} 笔 · 可关联退款 ${refunds.size} 笔 · 重复 ${preview.duplicates} 笔 · 跳过 $skipped 笔",
          style = MaterialTheme.typography.bodyMedium)
        Text("仅导入可通过单号关联原支出的退款。收入、未付款及无法核对的退款计入跳过。",
          style = MaterialTheme.typography.bodySmall)
        if (possible > 0) {
          AppActionRow(
            title = "只看疑似重复",
            subtitle = "$possible 笔疑似手记 · $unresolved 笔待确认",
            trailingContent = {
              AppSwitch(duplicatesOnly, onDuplicatesOnly, enabled = !state.busy,
                modifier = Modifier.semantics { contentDescription = "只看疑似重复" })
            },
          )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          AppSecondaryButton("取消", ledger::discardImport, Modifier.weight(1f), enabled = !state.busy)
          AppButton("导入 ${selected} 笔", ledger::confirmImport, Modifier.weight(1f),
            enabled = selected > 0 && unresolved == 0, loading = state.busy)
        }
      }
    }
  }
  if (state.settings.accounts.isNotEmpty()) {
    val groups = (preview.entries.map(ExpenseEntry::paymentMethod) + refunds.map { it.first.paymentMethod })
      .groupingBy { it }.eachCount()
    items(groups.entries.toList(), key = { "payment-${it.key}" }) { (group, count) ->
      ExpenseAccountChoice(
        "${group.ifBlank { "未注明付款方式" }} · $count 笔",
        state.settings.accounts, state.importAccounts[group], !state.busy,
      ) { ledger.setImportAccount(group, it) }
    }
  }
  val entries = if (duplicatesOnly && possible > 0) {
    preview.entries.filter { candidates[it.sourceKey].orEmpty().isNotEmpty() }
  } else preview.entries.sortedByDescending { candidates[it.sourceKey].orEmpty().isNotEmpty() }
  items(entries, key = { requireNotNull(it.sourceKey) }) { entry ->
    val key = requireNotNull(entry.sourceKey)
    val included = key !in state.excludedImports
    val chosenMatch = state.importMatches[key]
    val matches = candidates[key].orEmpty()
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
        if (matches.isNotEmpty()) {
          val available = matches.filter { occupied[it.backupId] == null || occupied[it.backupId] == key }
          ExpenseChoice("疑似已手记", chosenMatch, listOf("" to "作为新账目导入") + available.map {
            val label = it.note.ifBlank { categories.expenseCategoryLabel(it.categoryId) }
            val account = state.settings.accounts.firstOrNull { account -> account.id == it.accountId }?.name
            it.backupId to listOfNotNull(label, account).joinToString(" · ")
          }, included && !state.busy) { ledger.setImportMatch(key, it) }
        }
        if (chosenMatch.isNullOrEmpty()) {
          ExpenseCategoryChoice(categories, entry.categoryId, included && !state.busy) {
            ledger.setImportCategory(key, it)
          }
        }
      }
    }
  }
  if (!duplicatesOnly || possible == 0) {
    items(refunds, key = { (refund, _) -> "refund-${refund.id}" }) { (refund, purchase) ->
      AppPanel {
        AppActionRow(
          title = "退款 ${refund.date} · ¥${formatExpenseAmount(refund.amountCents)}",
          subtitle = "原支出 ${purchase.date} · ${purchase.note.ifBlank { categories.expenseCategoryLabel(purchase.categoryId) }}",
          trailingContent = {
            AppSwitch(refund.id !in state.excludedImports, { ledger.toggleImport(refund.id) }, enabled = !state.busy,
              modifier = Modifier.semantics { contentDescription = "导入这笔退款" })
          },
        )
      }
    }
  }
}
