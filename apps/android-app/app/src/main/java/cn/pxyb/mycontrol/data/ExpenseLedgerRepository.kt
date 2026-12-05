package cn.pxyb.mycontrol.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class CloudExpenseLedger(
  val snapshot: ExpenseLedgerSnapshot,
  val revision: Long,
  val migrations: Set<String>,
  val migration: ExpenseRestoreResult? = null,
)

internal class ExpenseLedgerRepository(
  private val api: PlatformApi,
  private val store: ExpenseLedgerStore,
  private val onSynchronized: (String, ExpenseLedgerSnapshot) -> Unit,
) {
  suspend fun load(account: String): CloudExpenseLedger = withAccount(account) {
    var cloud = fetch()
    val migrationId = store.migrationId() ?: return@withAccount cloud
    if (migrationId in cloud.migrations) return@withAccount cloud
    val legacy = store.readLegacy(account)
    if (legacy == ExpenseLedgerSnapshot()) return@withAccount cloud

    try {
      migrate(cloud, legacy, migrationId)
    } catch (error: ApiException) {
      if (error.status != 409) throw error
      cloud = fetch()
      if (migrationId in cloud.migrations) cloud else migrate(cloud, legacy, migrationId)
    }
  }.also { synchronized(account, it.snapshot) }

  suspend fun save(account: String, revision: Long, snapshot: ExpenseLedgerSnapshot): Long =
    withAccount(account) { write(revision, snapshot).getLong("revision") }.also { synchronized(account, snapshot) }

  suspend fun readForReminder(account: String): ExpenseLedgerSnapshot = withAccount(account) { fetch().snapshot }

  private suspend fun synchronized(account: String, snapshot: ExpenseLedgerSnapshot) = withContext(Dispatchers.IO) {
    runCatching { onSynchronized(account, snapshot) }
    Unit
  }

  private suspend fun fetch(): CloudExpenseLedger {
    val response = try {
      api.http.execute(CATEGORY_PATH)
    } catch (error: ApiException) {
      if (error.status != 404) throw error
      api.http.execute(PATH)
    }
    val data = response.json.getJSONObject("data")
    val snapshot = data.optJSONObject("ledger")?.let(::parseExpenseBackupDocument) ?: ExpenseLedgerSnapshot()
    val migrationIds = data.getJSONArray("migrations")
    return CloudExpenseLedger(
      snapshot, data.getLong("revision"),
      buildSet { for (i in 0 until migrationIds.length()) add(migrationIds.getString(i)) },
    )
  }

  private suspend fun migrate(
    cloud: CloudExpenseLedger,
    legacy: ExpenseLedgerSnapshot,
    migrationId: String,
  ): CloudExpenseLedger {
    val merged = cloud.snapshot.mergeBackup(legacy)
    val data = write(cloud.revision, merged.snapshot, migrationId)
    return CloudExpenseLedger(merged.snapshot, data.getLong("revision"), cloud.migrations + migrationId, merged)
  }

  private suspend fun write(
    revision: Long,
    snapshot: ExpenseLedgerSnapshot,
    migrationId: String? = null,
  ): JSONObject {
    val document = expenseBackupDocument(snapshot)
    val path = if (document.getInt("version") >= CATEGORY_BACKUP_VERSION) CATEGORY_PATH else PATH
    val body = JSONObject()
      .put("revision", revision)
      .put("ledger", document)
      .apply { if (migrationId != null) put("migrationId", migrationId) }
    return try {
      api.http.execute(path, "PUT", body).json.getJSONObject("data")
    } catch (error: ApiException) {
      if (path == CATEGORY_PATH && error.status == 404) {
        throw ExpenseLedgerException("请先升级服务端，再保存二级分类。")
      }
      throw error
    }
  }

  private suspend fun <T> withAccount(account: String, action: suspend () -> T): T =
    withContext(Dispatchers.IO) {
      api.withRequestMetadata(allowCache = false) {
        if (api.http.currentSession().accountScope != account) throw CancellationException("账号已切换。")
        action()
      }.value
    }

  private companion object {
    const val PATH = "/api/platform/v3/expense-ledgers/me"
    const val CATEGORY_PATH = "/api/platform/v4/expense-ledgers/me"
  }
}
