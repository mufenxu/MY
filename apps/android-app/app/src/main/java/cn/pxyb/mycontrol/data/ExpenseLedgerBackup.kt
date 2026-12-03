package cn.pxyb.mycontrol.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

private const val BACKUP_FORMAT = "my-expense-ledger"
private const val BACKUP_VERSION = 1
private const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
private val backupIdPattern = Regex("[0-9a-f]{32}")

internal class InvalidExpenseBackup(cause: Exception? = null) : Exception(cause)
internal class ExpenseBackupTooLarge : Exception()

internal fun encodeExpenseBackup(entries: List<ExpenseEntry>): ByteArray {
  val rows = JSONArray()
  entries.forEach { entry ->
    rows.put(
      JSONObject()
        .put("id", entry.backupId)
        .put("date", entry.date.toString())
        .put("amountCents", entry.amountCents)
        .put("category", entry.category.name)
        .put("note", entry.note),
    )
  }
  return JSONObject()
    .put("format", BACKUP_FORMAT)
    .put("version", BACKUP_VERSION)
    .put("expenses", rows)
    .toString()
    .toByteArray(Charsets.UTF_8)
    .also { if (it.size > MAX_BACKUP_BYTES) throw ExpenseBackupTooLarge() }
}

internal fun readExpenseBackup(input: InputStream): List<ExpenseEntry> {
  val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
  val bytes = ByteArrayOutputStream()
  while (true) {
    val count = input.read(buffer)
    if (count == -1) break
    if (bytes.size() + count > MAX_BACKUP_BYTES) throw ExpenseBackupTooLarge()
    bytes.write(buffer, 0, count)
  }
  try {
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    val tokener = JSONTokener(text)
    val document = tokener.nextValue() as? JSONObject ?: throw InvalidExpenseBackup()
    @Suppress("DEPRECATION")
    if (tokener.nextClean() != '\u0000' || document.opt("format") != BACKUP_FORMAT ||
      document.opt("version") != BACKUP_VERSION
    ) throw InvalidExpenseBackup()
    val rows = document.getJSONArray("expenses")
    val seenIds = HashSet<String>()
    return List(rows.length()) { index ->
      val row = rows.getJSONObject(index)
      val backupId = row.get("id") as? String ?: throw InvalidExpenseBackup()
      val rawDate = row.get("date") as? String ?: throw InvalidExpenseBackup()
      val date = LocalDate.parse(rawDate)
      val cents = when (val value = row.get("amountCents")) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw InvalidExpenseBackup()
      }
      val category = ExpenseCategory.entries.firstOrNull { it.name == row.get("category") }
        ?: throw InvalidExpenseBackup()
      val note = row.get("note") as? String ?: throw InvalidExpenseBackup()
      if (!backupIdPattern.matches(backupId) || !seenIds.add(backupId) ||
        date.year <= 0 || date.toString() != rawDate ||
        cents !in 1..EXPENSE_AMOUNT_MAX_CENTS || note.length > EXPENSE_NOTE_MAX_LENGTH
      ) throw InvalidExpenseBackup()
      ExpenseEntry(0, date, cents, category, note, backupId)
    }
  } catch (error: JSONException) {
    throw InvalidExpenseBackup(error)
  } catch (error: DateTimeParseException) {
    throw InvalidExpenseBackup(error)
  } catch (error: CharacterCodingException) {
    throw InvalidExpenseBackup(error)
  }
}
