package cn.pxyb.mycontrol.ui.feature.expenses

import android.net.Uri
import cn.pxyb.mycontrol.data.ExpenseBackupTooLarge
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseLedgerStore
import cn.pxyb.mycontrol.data.InvalidExpenseBackup
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal data class ExpenseLedgerUiState(
  val entries: List<ExpenseEntry> = emptyList(),
  val loaded: Boolean = false,
  val busy: Boolean = false,
  val error: String? = null,
  val fileBusy: Boolean = false,
  val fileError: String? = null,
  val message: String? = null,
)

internal class ExpenseLedgerStateHolder(
  scope: CoroutineScope,
  private val store: ExpenseLedgerStore,
  private val account: () -> String?,
  onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<ExpenseLedgerUiState>(scope, ExpenseLedgerUiState(), onSessionExpired) {
  fun load() {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.read(accountId) } },
      success = { copy(entries = it, loaded = true, busy = false) },
      failure = { copy(busy = false, error = "账本读取失败，请重试。") },
    )
  }

  fun save(entry: ExpenseEntry, onSaved: () -> Unit) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.save(accountId, entry) } },
      success = { saved ->
        val updated = (entries.filterNot { it.id == saved.id } + saved)
          .sortedWith(compareByDescending(ExpenseEntry::date).thenByDescending(ExpenseEntry::id))
        copy(entries = updated, busy = false)
      },
      failure = { copy(busy = false, error = "保存失败，请重试。") },
      afterSuccess = onSaved,
    )
  }

  fun delete(id: Long) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null) },
      action = { withContext(Dispatchers.IO) { store.delete(accountId, id) } },
      success = { copy(entries = entries.filterNot { it.id == id }, busy = false) },
      failure = { copy(busy = false, error = "删除失败，请重试。") },
    )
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
        copy(entries = result.entries, busy = false, fileBusy = false, message = detail)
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
