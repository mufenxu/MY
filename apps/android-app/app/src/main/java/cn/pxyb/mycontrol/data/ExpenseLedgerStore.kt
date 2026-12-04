package cn.pxyb.mycontrol.data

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
private const val LEGACY_LEDGER = "expense_ledger.db"

internal class ExpenseLedgerStore(private val context: Context) :
  SQLiteOpenHelper(context, LEGACY_LEDGER, null, 3) {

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
    val active = snapshot.settings.allCategories().filterNot(ExpenseCategory::archived).mapTo(HashSet(), ExpenseCategory::id)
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

}
