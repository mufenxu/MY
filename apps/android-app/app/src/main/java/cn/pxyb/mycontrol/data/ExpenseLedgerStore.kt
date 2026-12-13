package cn.pxyb.mycontrol.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject

private const val BACKUP_INDEX = "CREATE UNIQUE INDEX expenses_by_account_backup ON expenses (account, backup_id)"
private const val SOURCE_INDEX = "CREATE UNIQUE INDEX expenses_by_account_source ON expenses (account, source_key)"
private const val SETTINGS_TABLE = "CREATE TABLE expense_settings (account TEXT PRIMARY KEY NOT NULL, settings TEXT NOT NULL)"
private const val ACCOUNT = "account = ?"
private const val LEGACY_LEDGER = "expense_ledger.db"

internal class ExpenseLedgerStore(private val context: Context) :
  SQLiteOpenHelper(context, LEGACY_LEDGER, null, 3) {

  private val resolver = context.contentResolver
  private val inputs by lazy { context.getSharedPreferences("expense_ledger_inputs", Context.MODE_PRIVATE) }

  fun readRecordDraft(account: String): ExpenseDraft? = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "draft") ?: return@synchronized null
    val raw = inputs.getString(key, null) ?: return@synchronized null
    runCatching {
      val json = JSONObject(raw)
      fun optional(name: String) = json.optString(name).takeIf(String::isNotEmpty)
      ExpenseDraft(
        amount = json.getString("amount"), date = json.getString("date"),
        categoryId = optional("category"), note = json.optString("note"),
        legacyPaymentMethod = json.optString("payment"), kind = ExpenseKind.valueOf(json.getString("kind")),
        accountId = optional("account"), targetAccountId = optional("target"),
        tagText = optional("tags"), recordId = json.getString("id"),
      )
    }.getOrNull()
  }

  fun writeRecordDraft(account: String, draft: ExpenseDraft?) = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "draft") ?: return@synchronized
    val editor = inputs.edit()
    if (draft == null) editor.remove(key)
    else editor.putString(key, JSONObject()
      .put("id", draft.recordId).put("amount", draft.amount).put("date", draft.date)
      .put("category", draft.categoryId).put("note", draft.note).put("payment", draft.legacyPaymentMethod)
      .put("kind", draft.kind.name).put("account", draft.accountId).put("target", draft.targetAccountId)
      .put("tags", draft.tagText).toString())
    editor.apply()
  }

  fun readImportAccounts(account: String, provider: String): Map<String, String> = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "import_$provider") ?: return@synchronized emptyMap()
    runCatching {
      val json = JSONObject(inputs.getString(key, "{}").orEmpty())
      json.keys().asSequence().associateWith { json.getString(it) }
    }.getOrDefault(emptyMap())
  }

  fun rememberImportAccounts(account: String, provider: String, groups: Set<String>, chosen: Map<String, String>) = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "import_$provider") ?: return@synchronized
    val mapping = (readImportAccounts(account, provider) - groups) + chosen.filterKeys { it in groups }
    inputs.edit().putString(key, JSONObject(mapping).toString()).apply()
  }

  fun readLastAccountId(account: String): String? = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "last_account_id") ?: return@synchronized null
    inputs.getString(key, null)?.takeIf(String::isNotBlank)
  }

  fun writeLastAccountId(account: String, accountId: String?) = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "last_account_id") ?: return@synchronized
    val editor = inputs.edit()
    if (accountId.isNullOrBlank()) editor.remove(key) else editor.putString(key, accountId)
    editor.apply()
  }

  fun readDailyReminder(account: String): ExpenseDailyReminderConfig = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "daily_reminder") ?: return@synchronized ExpenseDailyReminderConfig()
    val raw = inputs.getString(key, null) ?: return@synchronized ExpenseDailyReminderConfig()
    runCatching {
      val json = JSONObject(raw)
      ExpenseDailyReminderConfig(
        enabled = json.optBoolean("enabled", false),
        hour = json.optInt("hour", 21).coerceIn(0, 23),
        minute = json.optInt("minute", 0).coerceIn(0, 59),
      )
    }.getOrDefault(ExpenseDailyReminderConfig())
  }

  fun writeDailyReminder(account: String, config: ExpenseDailyReminderConfig) {
    synchronized(ledgerLock) {
      val key = scopedStorageKey(account, "daily_reminder") ?: return
      val payload = JSONObject()
        .put("enabled", config.enabled)
        .put("hour", config.hour.coerceIn(0, 23))
        .put("minute", config.minute.coerceIn(0, 59))
        .toString()
      inputs.edit().putString(key, payload).apply()
    }
    cn.pxyb.mycontrol.ExpenseDailyReminderScheduler.scheduleNext(context, account, config)
  }

  fun readAutoCaptureConfig(account: String): ExpenseAutoCaptureConfig = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "auto_capture_config") ?: return@synchronized ExpenseAutoCaptureConfig()
    val raw = inputs.getString(key, null) ?: return@synchronized ExpenseAutoCaptureConfig()
    runCatching {
      val json = JSONObject(raw)
      ExpenseAutoCaptureConfig(
        enabled = json.optBoolean("enabled", false),
        wechatEnabled = json.optBoolean("wechatEnabled", true),
        alipayEnabled = json.optBoolean("alipayEnabled", true),
        bankSmsEnabled = json.optBoolean("bankSmsEnabled", true),
      )
    }.getOrDefault(ExpenseAutoCaptureConfig())
  }

  fun writeAutoCaptureConfig(account: String, config: ExpenseAutoCaptureConfig) = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "auto_capture_config") ?: return@synchronized
    val payload = JSONObject()
      .put("enabled", config.enabled)
      .put("wechatEnabled", config.wechatEnabled)
      .put("alipayEnabled", config.alipayEnabled)
      .put("bankSmsEnabled", config.bankSmsEnabled)
      .toString()
    inputs.edit().putString(key, payload).apply()
  }

  fun readCapturedExpenses(account: String): List<ExpenseCaptureCandidate> = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "captured_expenses") ?: return@synchronized emptyList()
    val raw = inputs.getString(key, null) ?: return@synchronized emptyList()
    runCatching {
      val array = JSONArray(raw)
      buildList {
        for (i in 0 until array.length()) {
          val obj = array.optJSONObject(i) ?: continue
          val amount = obj.optLong("amountCents", 0L)
          if (amount <= 0L) continue
          val kind = runCatching { ExpenseKind.valueOf(obj.optString("kind")) }.getOrDefault(ExpenseKind.Spending)
          val date = runCatching { LocalDate.parse(obj.optString("date")) }.getOrNull() ?: continue
          val id = obj.optString("id").takeIf(String::isNotBlank) ?: continue
          add(
            ExpenseCaptureCandidate(
              id = id,
              sourcePackage = obj.optString("sourcePackage"),
              sourceLabel = obj.optString("sourceLabel"),
              amountCents = amount,
              kind = kind,
              categoryId = obj.optString("categoryId", OTHER_EXPENSE_CATEGORY).ifBlank { OTHER_EXPENSE_CATEGORY },
              note = obj.optString("note"),
              paymentMethod = obj.optString("paymentMethod"),
              date = date,
              capturedAtMillis = obj.optLong("capturedAtMillis", 0L),
              fingerprint = obj.optString("fingerprint"),
            ),
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  fun findCapturedExpense(account: String, id: String): ExpenseCaptureCandidate? = synchronized(ledgerLock) {
    readCapturedExpenses(account).firstOrNull { it.id == id }
  }

  fun appendCapturedExpense(account: String, candidate: ExpenseCaptureCandidate): Boolean = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "captured_expenses") ?: return@synchronized false
    val existing = readCapturedExpenses(account)
    val isDuplicate = existing.any { item ->
      item.fingerprint == candidate.fingerprint &&
        kotlin.math.abs(candidate.capturedAtMillis - item.capturedAtMillis) <= EXPENSE_CAPTURE_DEDUP_WINDOW_MS
    }
    if (isDuplicate) return@synchronized false
    val updated = (listOf(candidate) + existing).take(EXPENSE_CAPTURE_MAX_PENDING)
    writeCapturedList(key, updated)
    true
  }

  fun removeCapturedExpense(account: String, id: String): List<ExpenseCaptureCandidate> = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "captured_expenses") ?: return@synchronized emptyList()
    val updated = readCapturedExpenses(account).filterNot { it.id == id }
    writeCapturedList(key, updated)
    updated
  }

  fun clearCapturedExpenses(account: String) = synchronized(ledgerLock) {
    val key = scopedStorageKey(account, "captured_expenses") ?: return@synchronized
    inputs.edit().remove(key).apply()
  }

  private fun writeCapturedList(key: String, items: List<ExpenseCaptureCandidate>) {
    val array = JSONArray()
    items.forEach { item ->
      array.put(
        JSONObject()
          .put("id", item.id)
          .put("sourcePackage", item.sourcePackage)
          .put("sourceLabel", item.sourceLabel)
          .put("amountCents", item.amountCents)
          .put("kind", item.kind.name)
          .put("categoryId", item.categoryId)
          .put("note", item.note)
          .put("paymentMethod", item.paymentMethod)
          .put("date", item.date.toString())
          .put("capturedAtMillis", item.capturedAtMillis)
          .put("fingerprint", item.fingerprint),
      )
    }
    inputs.edit().putString(key, array.toString()).apply()
  }

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE expenses (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        account TEXT NOT NULL,
        date TEXT NOT NULL,
        amount_cents INTEGER NOT NULL CHECK (amount_cents > 0),
        category TEXT NOT NULL,
        note TEXT NOT NULL,
        backup_id TEXT NOT NULL,
        payment_method TEXT NOT NULL DEFAULT '',
        kind TEXT NOT NULL DEFAULT 'Spending',
        parent_backup_id TEXT,
        source_key TEXT
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX expenses_by_account_date ON expenses (account, date DESC, id DESC)")
    db.execSQL(BACKUP_INDEX)
    db.execSQL(SOURCE_INDEX)
    db.execSQL(SETTINGS_TABLE)
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    check(oldVersion in 1..2 && newVersion == 3)
    if (oldVersion < 2) {
      db.execSQL("ALTER TABLE expenses ADD COLUMN backup_id TEXT NOT NULL DEFAULT ''")
      db.execSQL("UPDATE expenses SET backup_id = lower(hex(randomblob(16)))")
      db.execSQL(BACKUP_INDEX)
    }
    db.execSQL("ALTER TABLE expenses ADD COLUMN payment_method TEXT NOT NULL DEFAULT ''")
    db.execSQL("ALTER TABLE expenses ADD COLUMN kind TEXT NOT NULL DEFAULT 'Spending'")
    db.execSQL("ALTER TABLE expenses ADD COLUMN parent_backup_id TEXT")
    db.execSQL("ALTER TABLE expenses ADD COLUMN source_key TEXT")
    db.execSQL(SOURCE_INDEX)
    db.execSQL(SETTINGS_TABLE)
  }

  fun readLegacy(account: String): ExpenseLedgerSnapshot =
    if (context.getDatabasePath(LEGACY_LEDGER).isFile) readableDatabase.snapshot(account)
    else ExpenseLedgerSnapshot()

  fun migrationId(): String? {
    if (!context.getDatabasePath(LEGACY_LEDGER).isFile) return null
    val preferences = context.getSharedPreferences("expense_ledger_migration", Context.MODE_PRIVATE)
    return preferences.getString("id", null) ?: newExpenseId().also { id ->
      // Persist the identifier before the first upload so a lost response can be reconciled.
      check(preferences.edit().putString("id", id).commit())
    }
  }

  fun previewImport(snapshot: ExpenseLedgerSnapshot, source: Uri, today: LocalDate): ExpenseImportPreview {
    val keys = snapshot.entries.mapNotNullTo(HashSet(), ExpenseEntry::sourceKey)
    val active = snapshot.settings.allCategories().selectableExpenseCategories().mapTo(HashSet(), ExpenseCategory::id)
    val preview = checkNotNull(resolver.openInputStream(source)).use { readPaymentStatement(it, keys, today) }
    return preview.copy(entries = preview.entries.map {
      if (it.categoryId in active) it else it.copy(categoryId = OTHER_EXPENSE_CATEGORY)
    })
  }

  fun exportBackup(snapshot: ExpenseLedgerSnapshot, target: Uri): Int {
    val bytes = encodeExpenseBackup(snapshot)
    checkNotNull(resolver.openOutputStream(target, "wt")).use { it.write(bytes) }
    return snapshot.entries.size
  }

  fun exportCsv(snapshot: ExpenseLedgerSnapshot, entries: List<ExpenseEntry>, target: Uri): Int {
    val categories = snapshot.settings.allCategories().let { all -> all.associate { it.id to all.expenseCategoryLabel(it.id) } }
    val accounts = snapshot.settings.accounts.associate { it.id to it.name }
    val tags = snapshot.settings.tracking?.tags.orEmpty()
    checkNotNull(resolver.openOutputStream(target, "wt")).bufferedWriter(Charsets.UTF_8).use { writer ->
      writer.write("\uFEFF日期,类型,金额（元）,分类,资金账户,转入账户,付款方式,备注,标签\r\n")
      for (entry in entries) {
        val fields = listOf(
          entry.date.toString(), entry.kind.label, formatExpenseAmount(entry.amountCents),
          categories[entry.categoryId].orEmpty(), accounts[entry.accountId].orEmpty(),
          accounts[entry.targetAccountId].orEmpty(), entry.paymentMethod, entry.note,
          tags[entry.backupId].orEmpty().sorted().joinToString("，"),
        )
        writer.write(fields.joinToString(",", transform = ::csvField))
        writer.write("\r\n")
      }
    }
    return entries.size
  }

  fun openBackup(source: Uri): ExpenseLedgerSnapshot =
    checkNotNull(resolver.openInputStream(source)).use(::readExpenseBackup)

  private fun SQLiteDatabase.snapshot(account: String): ExpenseLedgerSnapshot {
    val entries = query(
      "expenses",
      arrayOf("date", "amount_cents", "category", "note", "backup_id", "payment_method", "kind", "parent_backup_id", "source_key"),
      ACCOUNT, arrayOf(account), null, null, "date DESC, id DESC",
    ).use { cursor ->
      buildList {
        while (cursor.moveToNext()) {
          add(
            ExpenseEntry(
              LocalDate.parse(cursor.getString(0)), cursor.getLong(1), cursor.getString(2),
              cursor.getString(3), cursor.getString(4), cursor.getString(5),
              ExpenseKind.valueOf(cursor.getString(6)), cursor.getString(7), cursor.getString(8),
            ),
          )
        }
      }
    }
    val settings = query("expense_settings", arrayOf("settings"), ACCOUNT, arrayOf(account), null, null, null)
      .use { if (it.moveToFirst()) parseExpenseSettings(JSONObject(it.getString(0))) else ExpenseLedgerSettings() }
    return ExpenseLedgerSnapshot(entries, settings)
  }

  private companion object {
    val ledgerLock = Any()
  }
}

private fun csvField(text: String): String {
  // Keep notes and custom labels from being evaluated as spreadsheet formulas.
  val first = text.trimStart().firstOrNull()
  val safe = if (first in listOf('=', '+', '-', '@', '＝', '＋', '－', '＠') ||
    text.firstOrNull() in listOf('\t', '\r', '\n')) "'$text" else text
  return "\"${safe.replace("\"", "\"\"")}\""
}
