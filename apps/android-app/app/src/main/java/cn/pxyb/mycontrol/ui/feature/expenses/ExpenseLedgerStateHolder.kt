package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import cn.pxyb.mycontrol.data.ExpenseBackupTooLarge
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseImportPreview
import cn.pxyb.mycontrol.data.ExpenseLedgerException
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.ExpenseLedgerStore
import cn.pxyb.mycontrol.data.ExpenseStatementException
import cn.pxyb.mycontrol.data.InvalidExpenseBackup
import java.time.LocalDate
import java.time.YearMonth
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class ExpenseLedgerUiState(
  val snapshot: ExpenseLedgerSnapshot = ExpenseLedgerSnapshot(),
  val loaded: Boolean = false,
  val busy: Boolean = false,
  val error: String? = null,
  val fileBusy: Boolean = false,
  val fileError: String? = null,
  val message: String? = null,
  val importPreview: ExpenseImportPreview? = null,
  val excludedImports: Set<String> = emptySet(),
  val tool: ExpenseTool = ExpenseTool.Templates,
  val toolMonth: YearMonth = YearMonth.now(),
  val reportMonth: YearMonth = YearMonth.now(),
) {
  val entries get() = snapshot.entries
  val settings get() = snapshot.settings
}

internal class ExpenseLedgerStateHolder(
  scope: CoroutineScope,
  private val store: ExpenseLedgerStore,
  private val account: () -> String?,
  onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<ExpenseLedgerUiState>(scope, ExpenseLedgerUiState(), onSessionExpired) {
  fun openTool(tool: ExpenseTool, month: YearMonth) = mutableState.update { it.copy(tool = tool, toolMonth = month) }

  fun openMonthDetails(month: YearMonth) = mutableState.update { it.copy(reportMonth = month) }

  fun load() {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.read(accountId) } },
      success = { copy(snapshot = it, loaded = true, busy = false) },
      failure = { copy(busy = false, error = "账本读取失败，请重试。") },
    )
  }

  fun save(entry: ExpenseEntry, onSaved: () -> Unit) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.save(accountId, entry) } },
      success = { copy(snapshot = it, busy = false) },
      failure = { copy(busy = false, error = (it as? ExpenseLedgerException)?.message ?: "保存失败，请重试。") },
      afterSuccess = onSaved,
    )
  }

  fun delete(id: Long) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.delete(accountId, id) } },
      success = { copy(snapshot = it, busy = false) },
      failure = { copy(busy = false, error = (it as? ExpenseLedgerException)?.message ?: "删除失败，请重试。") },
    )
  }

  fun updateSettings(change: (ExpenseLedgerSettings) -> ExpenseLedgerSettings, onSaved: () -> Unit = {}) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.updateSettings(accountId, change) } },
      success = { copy(snapshot = it, busy = false) },
      failure = { copy(busy = false, error = (it as? ExpenseLedgerException)?.message ?: "账本设置保存失败，请重试。") },
      afterSuccess = onSaved,
    )
  }

  fun previewImport(source: Uri) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null, message = null, importPreview = null, excludedImports = emptySet()) },
      action = { withContext(Dispatchers.IO) { store.previewImport(accountId, source, LocalDate.now()) } },
      success = { copy(busy = false, importPreview = it) },
      failure = { copy(busy = false, error = (it as? ExpenseStatementException)?.message ?: "账单读取失败，请检查文件。") },
    )
  }

  fun setImportCategory(key: String, category: String) = mutableState.update { state ->
    if (state.busy) state
    else state.copy(importPreview = state.importPreview?.let { preview ->
      preview.copy(entries = preview.entries.map { if (it.sourceKey == key) it.copy(categoryId = category) else it })
    })
  }

  fun toggleImport(key: String) = mutableState.update {
    if (it.busy) it else it.copy(excludedImports = if (key in it.excludedImports) it.excludedImports - key else it.excludedImports + key)
  }

  fun confirmImport() {
    val accountId = account() ?: return
    val preview = mutableState.value
    val selected = preview.importPreview?.entries.orEmpty().filterNot { it.sourceKey in preview.excludedImports }
    if (selected.isEmpty()) return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null, message = null) },
      action = { withContext(Dispatchers.IO) { store.importExpenses(accountId, selected) } },
      success = {
        val text = if (it.skipped == 0) "已导入 ${it.added} 笔支出。"
          else "已导入 ${it.added} 笔，跳过 ${it.skipped} 笔已有记录。"
        copy(snapshot = it.snapshot, busy = false, importPreview = null, excludedImports = emptySet(), message = text)
      },
      failure = { copy(busy = false, error = (it as? ExpenseLedgerException)?.message ?: "导入失败，请重试。") },
    )
  }

  fun discardImport() = mutableState.update {
    if (it.busy) it else it.copy(importPreview = null, excludedImports = emptySet(), error = null)
  }

  fun exportBackup(target: Uri) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, fileBusy = true, error = null, fileError = null, message = null) },
      action = { withContext(Dispatchers.IO) { store.exportBackup(accountId, target) } },
      success = { count -> copy(busy = false, fileBusy = false, message = "已备份 ${count} 笔支出。") },
      failure = { error ->
        val detail = if (error is ExpenseBackupTooLarge) "账本超过 16 MB 的备份文件上限。" else "备份保存失败，请重试。"
        copy(busy = false, fileBusy = false, fileError = detail)
      },
    )
  }

  fun restoreBackup(source: Uri) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, fileBusy = true, error = null, fileError = null, message = null) },
      action = { withContext(Dispatchers.IO) { store.restoreBackup(accountId, source) } },
      success = { result ->
        val detail = when {
          result.added == 0 && result.skipped == 0 -> "备份中没有支出记录。"
          result.added == 0 -> "备份中的 ${result.skipped} 笔支出已在账本中。"
          result.skipped == 0 -> "已恢复 ${result.added} 笔支出。"
          else -> "已恢复 ${result.added} 笔支出，跳过 ${result.skipped} 笔已有记录。"
        }
        val message = buildList {
          add(detail)
          if (result.settingsChanged) add("已合并账本设置。")
          if (result.conflicts > 0) add("另有 ${result.conflicts} 笔退款或报销与本机原支出冲突，已跳过。")
        }.joinToString(" ")
        copy(snapshot = result.snapshot, busy = false, fileBusy = false, message = message)
      },
      failure = { error ->
        val detail = when (error) {
          is InvalidExpenseBackup -> "文件不是有效的 MY 记账备份，或版本不受支持。"
          is ExpenseBackupTooLarge -> "备份文件超过 16 MB，无法读取。"
          else -> "备份恢复失败，请检查文件后重试。"
        }
        copy(busy = false, fileBusy = false, fileError = detail)
      },
    )
  }

  fun clearFeedback() = mutableState.update { it.copy(error = null, fileError = null, message = null) }

  override fun clearPendingState(current: ExpenseLedgerUiState) = current.copy(busy = false, fileBusy = false)
}
