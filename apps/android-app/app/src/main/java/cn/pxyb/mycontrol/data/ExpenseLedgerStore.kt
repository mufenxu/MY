package cn.pxyb.mycontrol.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.time.LocalDate
import org.json.JSONObject

private const val BACKUP_INDEX = "CREATE UNIQUE INDEX expenses_by_account_backup ON expenses (account, backup_id)"
private const val SOURCE_INDEX = "CREATE UNIQUE INDEX expenses_by_account_source ON expenses (account, source_key)"
private const val SETTINGS_TABLE = "CREATE TABLE expense_settings (account TEXT PRIMARY KEY NOT NULL, settings TEXT NOT NULL)"
private const val ACCOUNT = "account = ?"

internal data class ExpenseRestoreResult(
  val snapshot: ExpenseLedgerSnapshot,
  val added: Int,
  val skipped: Int,
  val conflicts: Int = 0,
  val settingsChanged: Boolean = false,
)

internal class ExpenseLedgerStore(context: Context) :
  SQLiteOpenHelper(context, "expense_ledger.db", null, 3) {

  private val resolver = context.contentResolver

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

  fun read(account: String): ExpenseLedgerSnapshot = readableDatabase.snapshot(account)

  fun save(account: String, entry: ExpenseEntry): ExpenseLedgerSnapshot = transaction {
    val current = snapshot(account)
    val existing = current.entries.firstOrNull { it.id == entry.id }
    if (entry.id != 0L && existing == null) throw ExpenseLedgerException("这笔记录已不存在。")
    val candidate = existing?.copy(
      date = entry.date, amountCents = entry.amountCents, categoryId = entry.categoryId,
      note = entry.note, paymentMethod = entry.paymentMethod,
    ) ?: entry
    validateEntry(candidate, current.settings)
    if (candidate.sourceKey != null && existing == null &&
      (candidate.sourceKey in current.settings.skippedBills || current.entries.any { it.sourceKey == candidate.sourceKey })
    ) throw ExpenseLedgerException("这期账单已处理。")

    if (candidate.kind == ExpenseKind.Spending) {
      val returns = current.entries.filter { it.parentBackupId == existing?.backupId && it.parentBackupId != null }
      if (returns.sumOf(ExpenseEntry::amountCents) > candidate.amountCents || returns.any { it.date < candidate.date }) {
        throw ExpenseLedgerException("金额和日期需要与已登记的退款、报销相容。")
      }
      if (existing == null) insertExpense(account, candidate)
      else {
        update("expenses", candidate.contentValues(), "$ACCOUNT AND id = ?", arrayOf(account, existing.id.toString()))
        if (returns.isNotEmpty()) {
          val values = ContentValues().apply {
            put("category", candidate.categoryId)
            put("payment_method", candidate.paymentMethod)
          }
          update("expenses", values, "$ACCOUNT AND parent_backup_id = ?", arrayOf(account, existing.backupId))
        }
      }
    } else {
      val original = current.entries.firstOrNull { it.backupId == candidate.parentBackupId }
      validateExpenseReturn(candidate, original, current.entries.filter { it.parentBackupId == candidate.parentBackupId })
      val linked = candidate.copy(categoryId = requireNotNull(original).categoryId, paymentMethod = original.paymentMethod)
      if (existing == null) insertExpense(account, linked)
      else update("expenses", linked.contentValues(), "$ACCOUNT AND id = ?", arrayOf(account, existing.id.toString()))
    }
    snapshot(account)
  }

  fun delete(account: String, id: Long): ExpenseLedgerSnapshot = transaction {
    val current = snapshot(account)
    val entry = current.entries.firstOrNull { it.id == id } ?: return@transaction current
    if (current.entries.any { it.parentBackupId == entry.backupId }) {
      throw ExpenseLedgerException("请先删除这笔支出关联的退款和报销。")
    }
    delete("expenses", "$ACCOUNT AND id = ?", arrayOf(account, id.toString()))
    snapshot(account)
  }

  fun updateSettings(account: String, change: (ExpenseLedgerSettings) -> ExpenseLedgerSettings): ExpenseLedgerSnapshot =
    transaction {
      val current = snapshot(account)
      val settings = change(current.settings)
      writeSettings(account, settings)
      current.copy(settings = settings)
    }

  fun previewImport(account: String, source: Uri, today: LocalDate): ExpenseImportPreview {
    val current = read(account)
    val keys = current.entries.mapNotNullTo(HashSet(), ExpenseEntry::sourceKey)
    val active = current.settings.allCategories().filterNot(ExpenseCategory::archived).mapTo(HashSet(), ExpenseCategory::id)
    val preview = checkNotNull(resolver.openInputStream(source)).use { readPaymentStatement(it, keys, today) }
    return preview.copy(entries = preview.entries.map {
      if (it.categoryId in active) it else it.copy(categoryId = OTHER_EXPENSE_CATEGORY)
    })
  }

  fun importExpenses(account: String, entries: List<ExpenseEntry>): ExpenseRestoreResult = transaction {
    val current = snapshot(account)
    val known = current.entries.mapNotNullTo(HashSet(), ExpenseEntry::sourceKey)
    val added = entries.count { entry ->
      validateEntry(entry, current.settings)
      check(entry.id == 0L && entry.kind == ExpenseKind.Spending && entry.sourceKey != null)
      if (!known.add(entry.sourceKey)) false
      else {
        insertExpense(account, entry)
        true
      }
    }
    ExpenseRestoreResult(snapshot(account), added, entries.size - added)
  }

  fun exportBackup(account: String, target: Uri): Int {
    val snapshot = read(account)
    val bytes = encodeExpenseBackup(snapshot)
    checkNotNull(resolver.openOutputStream(target, "wt")).use { it.write(bytes) }
    return snapshot.entries.size
  }

  fun restoreBackup(account: String, source: Uri): ExpenseRestoreResult {
    val backup = checkNotNull(resolver.openInputStream(source)).use(::readExpenseBackup)
    return transaction {
      val current = snapshot(account)
      val settings = mergeExpenseSettings(current.settings, backup.settings)
      writeSettings(account, settings)
      val byId = current.entries.associateByTo(HashMap(), ExpenseEntry::backupId)
      val bySource = current.entries.mapNotNull { entry -> entry.sourceKey?.let { it to entry } }.toMap()
      val parents = HashMap<String, ExpenseEntry>()
      var added = 0
      var skipped = 0
      var conflicts = 0
      backup.entries.filter { it.kind == ExpenseKind.Spending }.forEach { entry ->
        val existing = byId[entry.backupId] ?: bySource[entry.sourceKey]
        if (existing != null) {
          parents[entry.backupId] = existing
          skipped++
        } else {
          val saved = insertExpense(account, entry)
          parents[entry.backupId] = saved
          added++
        }
      }
      val returns = current.entries.filter { it.parentBackupId != null }
        .groupBy(ExpenseEntry::parentBackupId).mapValuesTo(HashMap()) { it.value.toMutableList() }
      backup.entries.filter { it.kind != ExpenseKind.Spending }.forEach { entry ->
        if (entry.backupId in byId) {
          skipped++
        } else {
          val original = parents[entry.parentBackupId]
          val siblings = returns.getOrPut(original?.backupId) { mutableListOf() }
          try {
            validateExpenseReturn(entry, original, siblings)
            requireNotNull(original)
            val linked = entry.copy(
              parentBackupId = original.backupId, categoryId = original.categoryId, paymentMethod = original.paymentMethod,
            )
            siblings += insertExpense(account, linked)
            added++
          } catch (_: ExpenseLedgerException) {
            conflicts++
          }
        }
      }
      ExpenseRestoreResult(snapshot(account), added, skipped, conflicts, settings != current.settings)
    }
  }

  private fun SQLiteDatabase.snapshot(account: String): ExpenseLedgerSnapshot {
    val entries = query(
      "expenses",
      arrayOf("id", "date", "amount_cents", "category", "note", "backup_id", "payment_method", "kind", "parent_backup_id", "source_key"),
      ACCOUNT, arrayOf(account), null, null, "date DESC, id DESC",
    ).use { cursor ->
      buildList {
        while (cursor.moveToNext()) {
          add(
            ExpenseEntry(
              cursor.getLong(0), LocalDate.parse(cursor.getString(1)), cursor.getLong(2),
              cursor.getString(3), cursor.getString(4), cursor.getString(5), cursor.getString(6),
              ExpenseKind.valueOf(cursor.getString(7)), cursor.getString(8), cursor.getString(9),
            ),
          )
        }
      }
    }
    val settings = query("expense_settings", arrayOf("settings"), ACCOUNT, arrayOf(account), null, null, null)
      .use { if (it.moveToFirst()) parseExpenseSettings(JSONObject(it.getString(0))) else ExpenseLedgerSettings() }
    return ExpenseLedgerSnapshot(entries, settings)
  }

  private fun SQLiteDatabase.writeSettings(account: String, settings: ExpenseLedgerSettings) {
    val document = settings.toExpenseSettingsJson()
    parseExpenseSettings(document)
    val values = ContentValues().apply {
      put("account", account)
      put("settings", document.toString())
    }
    check(insertWithOnConflict("expense_settings", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
  }

  private fun SQLiteDatabase.insertExpense(account: String, entry: ExpenseEntry): ExpenseEntry {
    val backupId = entry.backupId.ifBlank(::newExpenseId)
    val values = entry.contentValues().apply {
      put("account", account)
      put("backup_id", backupId)
    }
    return entry.copy(id = insertOrThrow("expenses", null, values), backupId = backupId)
  }

  private fun ExpenseEntry.contentValues() = ContentValues().apply {
    put("date", date.toString())
    put("amount_cents", amountCents)
    put("category", categoryId)
    put("note", note)
    put("payment_method", paymentMethod)
    put("kind", kind.name)
    put("parent_backup_id", parentBackupId)
    put("source_key", sourceKey)
  }

  private fun <T> transaction(action: SQLiteDatabase.() -> T): T {
    val db = writableDatabase
    db.beginTransaction()
    try {
      val result = db.action()
      db.setTransactionSuccessful()
      return result
    } finally {
      db.endTransaction()
    }
  }
}

private fun validateEntry(entry: ExpenseEntry, settings: ExpenseLedgerSettings) {
  require(entry.amountCents in 1..EXPENSE_AMOUNT_MAX_CENTS && entry.date.year in 1..9999)
  require(entry.note.length <= EXPENSE_NOTE_MAX_LENGTH && entry.paymentMethod.length <= EXPENSE_PAYMENT_MAX_LENGTH)
  if (settings.allCategories().none { it.id == entry.categoryId }) throw ExpenseLedgerException("请选择有效的支出分类。")
}

private fun mergeExpenseSettings(local: ExpenseLedgerSettings, backup: ExpenseLedgerSettings) = local.copy(
  categories = (local.categories + backup.categories).distinctBy(ExpenseCategory::id),
  templates = (local.templates + backup.templates).distinctBy(ExpensePreset::id),
  recurring = (local.recurring + backup.recurring).distinctBy { it.preset.id },
  budgets = (local.budgets + backup.budgets).distinctBy { it.month to it.categoryId },
  skippedBills = local.skippedBills + backup.skippedBills,
  budgetWarnings = if (local == ExpenseLedgerSettings()) backup.budgetWarnings else local.budgetWarnings,
)
