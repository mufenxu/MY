package cn.pxyb.mycontrol.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import java.time.LocalDate
import java.util.UUID

private const val BACKUP_INDEX = "CREATE UNIQUE INDEX expenses_by_account_backup ON expenses (account, backup_id)"

internal data class ExpenseRestoreResult(
  val entries: List<ExpenseEntry>,
  val added: Int,
  val skipped: Int,
)

internal class ExpenseLedgerStore(context: Context) :
  SQLiteOpenHelper(context, "expense_ledger.db", null, 2) {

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
        backup_id TEXT NOT NULL
      )
      """.trimIndent(),
    )
    db.execSQL("CREATE INDEX expenses_by_account_date ON expenses (account, date DESC, id DESC)")
    db.execSQL(BACKUP_INDEX)
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    check(oldVersion == 1 && newVersion == 2) { "Unsupported expense ledger upgrade: $oldVersion -> $newVersion" }
    db.execSQL("ALTER TABLE expenses ADD COLUMN backup_id TEXT NOT NULL DEFAULT ''")
    db.execSQL("UPDATE expenses SET backup_id = lower(hex(randomblob(16)))")
    db.execSQL(BACKUP_INDEX)
  }

  fun read(account: String): List<ExpenseEntry> = readableDatabase.query(
    "expenses", arrayOf("id", "date", "amount_cents", "category", "note", "backup_id"),
    "account = ?", arrayOf(account), null, null, "date DESC, id DESC",
  ).use { cursor ->
    buildList {
      while (cursor.moveToNext()) {
        add(
          ExpenseEntry(
            id = cursor.getLong(0),
            date = LocalDate.parse(cursor.getString(1)),
            amountCents = cursor.getLong(2),
            category = ExpenseCategory.valueOf(cursor.getString(3)),
            note = cursor.getString(4),
            backupId = cursor.getString(5),
          ),
        )
      }
    }
  }

  fun save(account: String, entry: ExpenseEntry): ExpenseEntry {
    val values = entry.contentValues()
    val db = writableDatabase
    if (entry.id == 0L) {
      val backupId = UUID.randomUUID().toString().replace("-", "")
      values.put("account", account)
      values.put("backup_id", backupId)
      return entry.copy(id = db.insertOrThrow("expenses", null, values), backupId = backupId)
    }
    check(db.update("expenses", values, "account = ? AND id = ?", arrayOf(account, entry.id.toString())) == 1)
    return entry
  }

  fun delete(account: String, id: Long) {
    writableDatabase.delete("expenses", "account = ? AND id = ?", arrayOf(account, id.toString()))
  }

  fun exportBackup(account: String, target: Uri): Int {
    val entries = read(account)
    val bytes = encodeExpenseBackup(entries)
    checkNotNull(resolver.openOutputStream(target, "wt")).use { it.write(bytes) }
    return entries.size
  }

  fun restoreBackup(account: String, source: Uri): ExpenseRestoreResult {
    val backup = checkNotNull(resolver.openInputStream(source)).use(::readExpenseBackup)
    val db = writableDatabase
    db.beginTransaction()
    try {
      val added = backup.count { entry ->
        val values = entry.contentValues().apply {
          put("account", account)
          put("backup_id", entry.backupId)
        }
        db.insertWithOnConflict("expenses", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
      }
      val entries = read(account)
      db.setTransactionSuccessful()
      return ExpenseRestoreResult(entries, added, backup.size - added)
    } finally {
      db.endTransaction()
    }
  }

  private fun ExpenseEntry.contentValues() = ContentValues().apply {
    put("date", date.toString())
    put("amount_cents", amountCents)
    put("category", category.name)
    put("note", note)
  }
}
