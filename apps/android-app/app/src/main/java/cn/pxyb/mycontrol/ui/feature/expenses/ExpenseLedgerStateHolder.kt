package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseBackupTooLarge
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseImportPreview
import cn.pxyb.mycontrol.data.ExpenseLedgerException
import cn.pxyb.mycontrol.data.ExpenseLedgerRepository
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.ExpenseLedgerStore
import cn.pxyb.mycontrol.data.ExpenseStatementException
import cn.pxyb.mycontrol.data.InvalidExpenseBackup
import cn.pxyb.mycontrol.data.adjustAccountBalance
import cn.pxyb.mycontrol.data.assignUnlinkedExpenses
import cn.pxyb.mycontrol.data.importExpenses
import cn.pxyb.mycontrol.data.mergeBackup
import cn.pxyb.mycontrol.data.removeExpense
import cn.pxyb.mycontrol.data.saveAccount
import cn.pxyb.mycontrol.data.saveExpense
import java.time.LocalDate
import java.time.YearMonth
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class ExpenseLedgerUiState(
  val snapshot: ExpenseLedgerSnapshot = ExpenseLedgerSnapshot(),
  val revision: Long = 0,
  val loaded: Boolean = false,
  val busy: Boolean = false,
  val refreshing: Boolean = false,
  val error: String? = null,
  val fileBusy: Boolean = false,
  val fileError: String? = null,
  val message: String? = null,
  val importPreview: ExpenseImportPreview? = null,
  val excludedImports: Set<String> = emptySet(),
  val importAccountId: String? = null,
  val selectedAccountId: String? = null,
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
  private val repository: ExpenseLedgerRepository,
  private val account: () -> String?,
  onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<ExpenseLedgerUiState>(scope, ExpenseLedgerUiState(), onSessionExpired) {
  fun openTool(tool: ExpenseTool, month: YearMonth) = mutableState.update { it.copy(tool = tool, toolMonth = month) }

  fun openMonthDetails(month: YearMonth) = mutableState.update { it.copy(reportMonth = month) }

  fun openAccountDetails(id: String?) = mutableState.update { it.copy(selectedAccountId = id, error = null) }

  fun load() {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy },
      start = { copy(busy = true, refreshing = loaded, error = null) },
      action = { repository.load(accountId) },
      success = { cloud ->
        val migration = cloud.migration
        val migrationMessage = when {
          migration == null -> null
          migration.conflicts > 0 -> "已同步 ${migration.added} 笔旧账目，${migration.conflicts} 笔冲突记录保留在旧账本。"
          migration.added > 0 || migration.settingsChanged -> "已同步本机旧账本。"
          else -> null
        }
        copy(snapshot = cloud.snapshot, revision = cloud.revision, loaded = true, busy = false, refreshing = false,
          message = migrationMessage ?: message)
      },
      failure = { copy(busy = false, refreshing = false, error = it.ledgerMessage("账本读取失败，请检查网络后重试。")) },
    )
  }

  fun save(entry: ExpenseEntry, onSaved: () -> Unit) =
    editLedger("保存失败，请检查网络后重试。", onSaved) { saveExpense(entry) }

  fun delete(id: String) = editLedger("删除失败，请检查网络后重试。") { removeExpense(id) }

  fun updateSettings(change: (ExpenseLedgerSettings) -> ExpenseLedgerSettings, onSaved: () -> Unit = {}) =
    editLedger("账本设置保存失败，请检查网络后重试。", onSaved) { copy(settings = change(settings)) }

  fun saveAccount(account: ExpenseAccount, onSaved: () -> Unit = {}) =
    editLedger("账户保存失败，请检查网络后重试。", onSaved) { saveAccount(account) }

  fun adjustAccount(id: String, date: LocalDate, cents: Long, note: String, onSaved: () -> Unit) =
    editLedger("调账保存失败，请检查网络后重试。", onSaved) { adjustAccountBalance(id, date, cents, note) }

  fun assignUnlinked(ids: Set<String>, accountId: String, onSaved: () -> Unit) =
    editLedger("账户关联失败，请检查网络后重试。", onSaved) { assignUnlinkedExpenses(ids, accountId) }

  private fun editLedger(
    failureMessage: String,
    onSaved: () -> Unit = {},
    transform: ExpenseLedgerSnapshot.() -> ExpenseLedgerSnapshot,
  ) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = {
        val next = compute(transform)
        next to persist(accountId, next)
      },
      success = { (next, savedRevision) -> copy(snapshot = next, revision = savedRevision, busy = false) },
      failure = { copy(busy = false, error = it.ledgerMessage(failureMessage)) },
      afterSuccess = onSaved,
    )
  }

  fun previewImport(source: Uri) {
    if (account() == null) return
    launchAction(
      isBusy = { busy || !loaded },
      start = {
        copy(busy = true, error = null, message = null, importPreview = null,
          excludedImports = emptySet(), importAccountId = null)
      },
      action = { withContext(Dispatchers.IO) { store.previewImport(mutableState.value.snapshot, source, LocalDate.now()) } },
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

  fun setImportAccount(id: String?) = mutableState.update { if (it.busy) it else it.copy(importAccountId = id) }

  fun confirmImport() {
    val accountId = account() ?: return
    val preview = mutableState.value
    val selected = preview.importPreview?.entries.orEmpty()
      .filterNot { it.sourceKey in preview.excludedImports }
      .map { it.copy(accountId = preview.importAccountId) }
    if (selected.isEmpty()) return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null, message = null) },
      action = {
        val result = compute { importExpenses(selected) }
        result to persist(accountId, result.snapshot)
      },
      success = { (result, savedRevision) ->
        val text = if (result.skipped == 0) "已导入 ${result.added} 笔支出。"
          else "已导入 ${result.added} 笔，跳过 ${result.skipped} 笔已有记录。"
        copy(snapshot = result.snapshot, revision = savedRevision, busy = false,
          importPreview = null, excludedImports = emptySet(), importAccountId = null, message = text)
      },
      failure = { copy(busy = false, error = it.ledgerMessage("导入失败，请检查网络后重试。")) },
    )
  }

  fun discardImport() = mutableState.update {
    if (it.busy) it else it.copy(importPreview = null, excludedImports = emptySet(), importAccountId = null, error = null)
  }

  fun exportBackup(target: Uri) {
    if (account() == null) return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, fileBusy = true, error = null, fileError = null, message = null) },
      action = {
        val snapshot = mutableState.value.snapshot
        withContext(Dispatchers.IO) { store.exportBackup(snapshot, target) }
      },
      success = { count -> copy(busy = false, fileBusy = false, message = "已备份 ${count} 笔账目。") },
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
      action = {
        val backup = withContext(Dispatchers.IO) { store.openBackup(source) }
        val result = compute { mergeBackup(backup) }
        result to persist(accountId, result.snapshot)
      },
      success = { (result, savedRevision) ->
        val detail = when {
          result.added == 0 && result.skipped == 0 -> "备份中没有可恢复的账目。"
          result.added == 0 -> "备份中的 ${result.skipped} 笔账目已在账本中。"
          result.skipped == 0 -> "已恢复 ${result.added} 笔账目。"
          else -> "已恢复 ${result.added} 笔账目，跳过 ${result.skipped} 笔已有记录。"
        }
        val message = buildList {
          add(detail)
          if (result.settingsChanged) add("已合并账本设置。")
          if (result.conflicts > 0) add("另有 ${result.conflicts} 笔账目与云端账本冲突，已跳过。")
        }.joinToString(" ")
        copy(snapshot = result.snapshot, revision = savedRevision, busy = false, fileBusy = false, message = message)
      },
      failure = { error ->
        val detail = when (error) {
          is InvalidExpenseBackup -> "文件不是有效的 MY 记账备份，或版本不受支持。"
          is ExpenseBackupTooLarge -> "备份文件超过 16 MB，无法读取。"
          else -> error.ledgerMessage("备份恢复失败，请检查文件和网络后重试。")
        }
        copy(busy = false, fileBusy = false, fileError = detail)
      },
    )
  }

  fun clearFeedback() = mutableState.update { it.copy(error = null, fileError = null, message = null) }

  private suspend fun <T> compute(transform: ExpenseLedgerSnapshot.() -> T): T {
    val snapshot = mutableState.value.snapshot
    return withContext(Dispatchers.Default) { snapshot.transform() }
  }

  private suspend fun persist(accountId: String, snapshot: ExpenseLedgerSnapshot): Long {
    try {
      return repository.save(accountId, mutableState.value.revision, snapshot)
    } catch (error: ApiException) {
      if (error.status != 409) throw error
      val cloud = repository.load(accountId)
      mutableState.update { it.copy(snapshot = cloud.snapshot, revision = cloud.revision) }
      throw ExpenseLedgerException("云端账本已更新，请核对最新内容后重试。")
    }
  }

  override fun clearPendingState(current: ExpenseLedgerUiState) =
    current.copy(busy = false, fileBusy = false, refreshing = false)
}

private fun Throwable.ledgerMessage(fallback: String): String = when {
  this is ExpenseLedgerException -> message ?: fallback
  this is ApiException && status == 413 -> "账本超过 16 MB 的云端存储上限。"
  this is ApiException && code == "EXPENSE_LEDGER_UPGRADE_REQUIRED" -> "此账本已启用资金账户，请更新 MY App。"
  this is ApiException && status == 409 -> "云端账本已更新，请刷新后重试。"
  this is ApiException && (status == 404 || status == 503) -> "云端账本暂不可用，请稍后重试。"
  else -> fallback
}
