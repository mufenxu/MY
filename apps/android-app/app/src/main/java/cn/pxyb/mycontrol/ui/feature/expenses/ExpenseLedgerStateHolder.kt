package cn.pxyb.mycontrol.ui.feature.expenses

import androidx.compose.runtime.Immutable
import android.content.Context
import android.net.Uri
import cn.pxyb.mycontrol.AlertNotifier
import cn.pxyb.mycontrol.cancelExpenseCaptureNotification
import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.data.ExpenseAccount
import cn.pxyb.mycontrol.data.ExpenseAutoCaptureConfig
import cn.pxyb.mycontrol.data.ExpenseBackupTooLarge
import cn.pxyb.mycontrol.data.ExpenseBalanceCheck
import cn.pxyb.mycontrol.data.ExpenseCaptureCandidate
import cn.pxyb.mycontrol.data.ExpenseCreditBill
import cn.pxyb.mycontrol.data.ExpenseDailyReminderConfig
import cn.pxyb.mycontrol.data.ExpenseDraft
import cn.pxyb.mycontrol.data.ExpenseEntry
import cn.pxyb.mycontrol.data.ExpenseImportPreview
import cn.pxyb.mycontrol.data.ExpenseKind
import cn.pxyb.mycontrol.data.ExpenseLedgerException
import cn.pxyb.mycontrol.data.ExpenseLedgerRepository
import cn.pxyb.mycontrol.data.ExpenseLedgerSettings
import cn.pxyb.mycontrol.data.ExpenseLedgerSnapshot
import cn.pxyb.mycontrol.data.ExpenseLedgerStore
import cn.pxyb.mycontrol.data.ExpenseReceivable
import cn.pxyb.mycontrol.data.ExpenseSearchFilter
import cn.pxyb.mycontrol.data.ExpenseStatementException
import cn.pxyb.mycontrol.data.InvalidExpenseBackup
import cn.pxyb.mycontrol.data.adjustAccountBalance
import cn.pxyb.mycontrol.data.assignUnlinkedExpenses
import cn.pxyb.mycontrol.data.importExpenses
import cn.pxyb.mycontrol.data.matchStatementRefunds
import cn.pxyb.mycontrol.data.mergeBackup
import cn.pxyb.mycontrol.data.removeExpense
import cn.pxyb.mycontrol.data.removeCreditBill
import cn.pxyb.mycontrol.data.removeReceivable
import cn.pxyb.mycontrol.data.sampleExpenseCaptureCandidate
import cn.pxyb.mycontrol.data.saveAccount
import cn.pxyb.mycontrol.data.saveBalanceCheck
import cn.pxyb.mycontrol.data.saveCreditBill
import cn.pxyb.mycontrol.data.saveExpense
import cn.pxyb.mycontrol.data.withExpenseCategoryDefinitions
import cn.pxyb.mycontrol.data.saveReceivable
import java.time.LocalDate
import java.time.YearMonth
import cn.pxyb.mycontrol.ui.state.FeatureStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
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
  val importAccounts: Map<String, String> = emptyMap(),
  val importMatches: Map<String, String> = emptyMap(),
  val selectedAccountId: String? = null,
  val unlinkedMonth: YearMonth? = null,
  val tool: ExpenseTool = ExpenseTool.Templates,
  val toolMonth: YearMonth = YearMonth.now(),
  val calendarMonth: YearMonth = YearMonth.now(),
  val reportMonth: YearMonth = YearMonth.now(),
  val recurringDueMonth: YearMonth? = null,
  val reviewSection: ExpenseReviewSection = ExpenseReviewSection.Search,
  val reviewMonth: YearMonth = YearMonth.now(),
  val reviewExpenseId: String? = null,
  val reviewAccountId: String? = null,
  val searchFilter: ExpenseSearchFilter = ExpenseSearchFilter(),
  val recordDraft: ExpenseDraft? = null,
  val lastAccountId: String? = null,
  val dailyReminder: ExpenseDailyReminderConfig = ExpenseDailyReminderConfig(),
  val autoCapture: ExpenseAutoCaptureConfig = ExpenseAutoCaptureConfig(),
  val capturedExpenses: List<ExpenseCaptureCandidate> = emptyList(),
  val pendingCaptureId: String? = null,
  val pendingOpenRecord: Boolean = false,
  val pendingDeleteEntry: ExpenseEntry? = null,
) {
  val entries get() = snapshot.entries.let { list ->
    val hiddenId = pendingDeleteEntry?.backupId
    if (hiddenId.isNullOrEmpty()) list else list.filterNot { it.backupId == hiddenId }
  }
  val settings get() = snapshot.settings
}

internal class ExpenseLedgerStateHolder(
  scope: CoroutineScope,
  private val store: ExpenseLedgerStore,
  private val repository: ExpenseLedgerRepository,
  private val account: () -> String?,
  onSessionExpired: (String) -> Unit,
) : FeatureStateHolder<ExpenseLedgerUiState>(scope, ExpenseLedgerUiState(), onSessionExpired) {
  private var pendingDeleteJob: Job? = null

  fun requestOpenRecord() = mutableState.update { it.copy(pendingOpenRecord = true) }

  fun consumeOpenRecord() = mutableState.update { it.copy(pendingOpenRecord = false) }

  fun requestOpenCapture(captureId: String?) {
    if (captureId.isNullOrBlank()) {
      requestOpenRecord()
    } else {
      mutableState.update { it.copy(pendingCaptureId = captureId) }
    }
  }

  fun consumeOpenCapture() = mutableState.update { it.copy(pendingCaptureId = null) }

  fun updateDailyReminder(config: ExpenseDailyReminderConfig) {
    val accountId = account() ?: return
    store.writeDailyReminder(accountId, config)
    mutableState.update { it.copy(dailyReminder = config) }
  }

  fun updateAutoCapture(config: ExpenseAutoCaptureConfig) {
    val accountId = account() ?: return
    store.writeAutoCaptureConfig(accountId, config)
    mutableState.update { it.copy(autoCapture = config) }
  }

  fun refreshCapturedExpenses() {
    val accountId = account() ?: return
    val items = store.readCapturedExpenses(accountId)
    val config = store.readAutoCaptureConfig(accountId)
    mutableState.update { it.copy(capturedExpenses = items, autoCapture = config) }
  }

  fun dismissCapturedExpense(context: Context, captureId: String) {
    val accountId = account() ?: return
    val remaining = store.removeCapturedExpense(accountId, captureId)
    cancelExpenseCaptureNotification(context, accountId, captureId)
    mutableState.update { it.copy(capturedExpenses = remaining) }
  }

  fun approveCapturedExpense(context: Context, candidate: ExpenseCaptureCandidate, defaultAccountId: String?, onSaved: () -> Unit = {}) {
    val accountId = account() ?: return
    val validAccountId = defaultAccountId?.takeIf { id ->
      mutableState.value.settings.accounts.any { it.id == id && !it.archived }
    }
    val entry = candidate.toExpenseEntry(validAccountId)
    editLedger("一键入账失败，请检查网络后重试。", {
      val remaining = store.removeCapturedExpense(accountId, candidate.id)
      cancelExpenseCaptureNotification(context, accountId, candidate.id)
      mutableState.update { it.copy(capturedExpenses = remaining, message = "已快速入账：${candidate.note}") }
      onSaved()
    }) { saveExpense(entry) }
  }

  fun triggerSampleCapture(context: Context): Boolean {
    val accountId = account() ?: return false
    val sample = sampleExpenseCaptureCandidate()
    store.appendCapturedExpense(accountId, sample)
    val updated = store.readCapturedExpenses(accountId)
    mutableState.update { it.copy(capturedExpenses = updated) }
    return AlertNotifier(context).apply { setAccount(accountId) }.notifyExpenseCapture(sample)
  }

  fun stageDelete(entry: ExpenseEntry) {
    if (entry.backupId.isBlank() || mutableState.value.busy) return
    val previous = mutableState.value.pendingDeleteEntry
    pendingDeleteJob?.cancel()
    pendingDeleteJob = null
    if (previous != null && previous.backupId != entry.backupId) {
      delete(previous.backupId)
    }
    mutableState.update { it.copy(pendingDeleteEntry = entry, error = null) }
    pendingDeleteJob = scope.launch {
      delay(5_000L)
      flushPendingDelete()
    }
  }

  fun undoPendingDelete() {
    pendingDeleteJob?.cancel()
    pendingDeleteJob = null
    mutableState.update { it.copy(pendingDeleteEntry = null) }
  }

  fun flushPendingDelete() {
    val entry = mutableState.value.pendingDeleteEntry ?: return
    pendingDeleteJob?.cancel()
    pendingDeleteJob = null
    mutableState.update { it.copy(pendingDeleteEntry = null) }
    delete(entry.backupId)
  }
  fun openTool(tool: ExpenseTool, month: YearMonth, onlyDueInMonth: Boolean = false) =
    mutableState.update { it.copy(tool = tool, toolMonth = month, recurringDueMonth = month.takeIf { onlyDueInMonth }) }

  fun openCalendar(month: YearMonth) = mutableState.update { it.copy(calendarMonth = month) }

  fun openMonthDetails(month: YearMonth) = mutableState.update { it.copy(reportMonth = month) }

  fun openReview(
    section: ExpenseReviewSection, month: YearMonth, expenseId: String? = null, accountId: String? = null,
    filter: ExpenseSearchFilter = ExpenseSearchFilter(),
  ) = mutableState.update {
    it.copy(reviewSection = section, reviewMonth = month, reviewExpenseId = expenseId, reviewAccountId = accountId,
      searchFilter = filter, error = null, fileError = null, message = null)
  }

  fun openAccountDetails(id: String?, month: YearMonth? = null) =
    mutableState.update { it.copy(selectedAccountId = id, unlinkedMonth = month, error = null) }

  fun load() {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy },
      start = { copy(busy = true, refreshing = loaded, error = null) },
      action = {
        val local = withContext(Dispatchers.IO) {
          ExpenseLocalState(
            draft = store.readRecordDraft(accountId),
            lastAccountId = store.readLastAccountId(accountId),
            dailyReminder = store.readDailyReminder(accountId),
            autoCapture = store.readAutoCaptureConfig(accountId),
            capturedExpenses = store.readCapturedExpenses(accountId),
          )
        }
        mutableState.update {
          it.copy(
            recordDraft = it.recordDraft ?: local.draft,
            lastAccountId = local.lastAccountId,
            dailyReminder = local.dailyReminder,
            autoCapture = local.autoCapture,
            capturedExpenses = local.capturedExpenses,
          )
        }
        repository.load(accountId)
      },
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

  fun saveRecord(entry: ExpenseEntry, tags: Set<String>, recordId: String?, onSaved: () -> Unit) =
    editLedger("保存失败，请检查网络后重试。", {
      clearRecordDraft(recordId)
      val accountId = account()
      if (accountId != null && !entry.accountId.isNullOrBlank()) {
        store.writeLastAccountId(accountId, entry.accountId)
        mutableState.update { it.copy(lastAccountId = entry.accountId) }
      }
      val captureId = entry.sourceKey?.removePrefix("capture:")?.takeIf {
        entry.sourceKey.startsWith("capture:") && it.isNotBlank()
      }
      if (accountId != null && captureId != null) {
        val remaining = store.removeCapturedExpense(accountId, captureId)
        mutableState.update { it.copy(capturedExpenses = remaining) }
      }
      onSaved()
    }) { saveExpense(entry, tags, newRecordId = recordId) }

  fun keepRecordDraft(draft: ExpenseDraft) {
    val accountId = account() ?: return
    if (draft.recordId == null) return
    store.writeRecordDraft(accountId, draft)
    mutableState.update { it.copy(recordDraft = draft) }
  }

  fun clearRecordDraft(recordId: String?) {
    val accountId = account() ?: return
    if (recordId == null || mutableState.value.recordDraft?.recordId != recordId) return
    store.writeRecordDraft(accountId, null)
    mutableState.update { it.copy(recordDraft = null) }
  }

  fun saveReceivable(item: ExpenseReceivable, onSaved: () -> Unit) =
    editLedger("待收款保存失败。", onSaved) { saveReceivable(item) }

  fun removeReceivable(id: String, onSaved: () -> Unit) =
    editLedger("待收款移除失败。", onSaved) { removeReceivable(id) }

  fun saveCreditBill(bill: ExpenseCreditBill, onSaved: () -> Unit) =
    editLedger("信用卡账单保存失败。", onSaved) { saveCreditBill(bill) }

  fun removeCreditBill(id: String, onSaved: () -> Unit) =
    editLedger("信用卡账单删除失败。", onSaved) { removeCreditBill(id) }

  fun saveBalanceCheck(check: ExpenseBalanceCheck, onSaved: () -> Unit) =
    editLedger("余额核对保存失败。", onSaved) { saveBalanceCheck(check) }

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
        val next = compute { transform().withExpenseCategoryDefinitions() }
        next to persist(accountId, next)
      },
      success = { (next, savedRevision) -> copy(snapshot = next, revision = savedRevision, busy = false) },
      failure = { copy(busy = false, error = it.ledgerMessage(failureMessage)) },
      afterSuccess = onSaved,
    )
  }

  fun previewImport(source: Uri) {
    val accountId = account() ?: return
    launchAction(
      isBusy = { busy || !loaded },
      start = {
        copy(busy = true, error = null, message = null, importPreview = null,
          excludedImports = emptySet(), importAccounts = emptyMap(), importMatches = emptyMap())
      },
      action = {
        val snapshot = mutableState.value.snapshot
        withContext(Dispatchers.IO) {
          val preview = store.previewImport(snapshot, source, LocalDate.now())
          val active = snapshot.settings.accounts.filterNot(ExpenseAccount::archived).mapTo(HashSet(), ExpenseAccount::id)
          val mapping = store.readImportAccounts(accountId, preview.provider).filterValues { it in active }
          val ids = snapshot.entries.mapTo(HashSet(), ExpenseEntry::backupId)
          val refunds = preview.refunds.filterNot { it.id in ids }
          preview.copy(refunds = refunds, duplicates = preview.duplicates + preview.refunds.size - refunds.size) to mapping
        }
      },
      success = { (preview, mapping) -> copy(busy = false, importPreview = preview, importAccounts = mapping) },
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

  fun setImportAccount(group: String, id: String?) = mutableState.update { state ->
    if (state.busy) return@update state
    val affected = state.importPreview?.entries.orEmpty().filter { it.paymentMethod == group }.mapNotNull(ExpenseEntry::sourceKey)
    state.copy(
      importAccounts = if (id == null) state.importAccounts - group else state.importAccounts + (group to id),
      importMatches = state.importMatches - affected.toSet(),
    )
  }

  fun setImportMatch(source: String, id: String) = mutableState.update { state ->
    if (state.busy) state else state.copy(importMatches = (if (id.isEmpty()) state.importMatches
      else state.importMatches.filterValues { it != id }) + (source to id))
  }

  fun confirmImport() {
    val accountId = account() ?: return
    val preview = mutableState.value
    val statement = preview.importPreview ?: return
    val selected = statement.entries
      .filterNot { it.sourceKey in preview.excludedImports }
      .map { it.copy(accountId = preview.importAccounts[it.paymentMethod]) }
    val refunds = statement.refunds.filterNot { it.id in preview.excludedImports }
    if (selected.isEmpty() && refunds.isEmpty()) return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, error = null, message = null) },
      action = {
        val result = compute {
          val expenses = importExpenses(selected, preview.importMatches)
          val imported = expenses.snapshot.matchStatementRefunds(refunds).map { (refund, purchase) ->
            val accountId = preview.importAccounts[refund.paymentMethod]
              ?.takeIf { id -> settings.accounts.any { it.id == id && !it.archived } }
            ExpenseEntry(
              refund.date, refund.amountCents, purchase.categoryId, refund.note, refund.id, purchase.paymentMethod,
              kind = ExpenseKind.Refund, parentBackupId = purchase.backupId, accountId = accountId,
            )
          }
          val next = expenses.snapshot.copy(entries = (imported + expenses.snapshot.entries).sortedByDescending(ExpenseEntry::date))
            .withExpenseCategoryDefinitions()
          expenses.copy(snapshot = next) to imported.size
        }
        val savedRevision = persist(accountId, result.first.snapshot)
        val groups = (selected.map(ExpenseEntry::paymentMethod) + refunds.map { it.paymentMethod }).toSet()
        withContext(Dispatchers.IO) {
          runCatching { store.rememberImportAccounts(accountId, statement.provider, groups, preview.importAccounts) }
        }
        result to savedRevision
      },
      success = { (outcome, savedRevision) ->
        val (result, importedRefunds) = outcome
        val text = buildList {
          add("新增支出 ${result.added} 笔")
          if (result.matched > 0) add("匹配手记 ${result.matched} 笔")
          if (result.skipped > 0) add("跳过已有账目 ${result.skipped} 笔")
          if (importedRefunds > 0) add("登记退款 ${importedRefunds} 笔")
          if (refunds.size > importedRefunds) add("未能关联或已登记的退款 ${refunds.size - importedRefunds} 笔")
        }.joinToString("，", postfix = "。")
        copy(snapshot = result.snapshot, revision = savedRevision, busy = false,
          importPreview = null, excludedImports = emptySet(), importAccounts = emptyMap(), importMatches = emptyMap(), message = text)
      },
      failure = { copy(busy = false, error = it.ledgerMessage("导入失败，请检查网络后重试。")) },
    )
  }

  fun discardImport() = mutableState.update {
    if (it.busy) it else it.copy(importPreview = null, excludedImports = emptySet(),
      importAccounts = emptyMap(), importMatches = emptyMap(), error = null)
  }

  fun exportCsv(target: Uri, entries: List<ExpenseEntry>) {
    if (account() == null || entries.isEmpty()) return
    launchAction(
      isBusy = { busy || !loaded },
      start = { copy(busy = true, fileBusy = true, fileError = null, message = null) },
      action = {
        val snapshot = mutableState.value.snapshot
        withContext(Dispatchers.IO) { store.exportCsv(snapshot, entries, target) }
      },
      success = { count -> copy(busy = false, fileBusy = false, message = "已导出 ${count} 笔账目。") },
      failure = { copy(busy = false, fileBusy = false, fileError = "CSV 导出失败，请重新选择保存位置。") },
    )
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

  override fun clearPendingState(current: ExpenseLedgerUiState): ExpenseLedgerUiState {
    pendingDeleteJob?.cancel()
    pendingDeleteJob = null
    return current.copy(busy = false, fileBusy = false, refreshing = false, pendingDeleteEntry = null)
  }
}

private data class ExpenseLocalState(
  val draft: ExpenseDraft?,
  val lastAccountId: String?,
  val dailyReminder: ExpenseDailyReminderConfig,
  val autoCapture: ExpenseAutoCaptureConfig,
  val capturedExpenses: List<ExpenseCaptureCandidate>,
)

private fun Throwable.ledgerMessage(fallback: String): String = when {
  this is ExpenseLedgerException -> message ?: fallback
  this is ApiException && status == 413 -> "账本超过 16 MB 的云端存储上限。"
  this is ApiException && code == "EXPENSE_LEDGER_UPGRADE_REQUIRED" -> "此账本已使用新版功能，请更新 MY App。"
  this is ApiException && status == 409 -> "云端账本已更新，请刷新后重试。"
  this is ApiException && (status == 404 || status == 503) -> "云端账本暂不可用，请稍后重试。"
  else -> fallback
}
