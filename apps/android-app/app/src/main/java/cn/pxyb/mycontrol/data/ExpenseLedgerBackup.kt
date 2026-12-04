package cn.pxyb.mycontrol.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

private const val BACKUP_FORMAT = "my-expense-ledger"
private const val BACKUP_VERSION = 2
private const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
private val backupIdPattern = Regex("[0-9a-f]{32}")
private val sourceKeyPattern = Regex("(?:wechat|alipay):[0-9a-f]{64}|recurring:[0-9a-f]{32}:\\d{4}-\\d{2}-\\d{2}")

internal class InvalidExpenseBackup(cause: Exception? = null) : Exception(cause)
internal class ExpenseBackupTooLarge : Exception()

internal fun InputStream.readExpenseBytes(limit: Int, tooLarge: () -> Exception): ByteArray {
  val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
  val bytes = ByteArrayOutputStream()
  while (true) {
    val count = read(buffer)
    if (count == -1) return bytes.toByteArray()
    if (bytes.size() + count > limit) throw tooLarge()
    bytes.write(buffer, 0, count)
  }
}

internal fun expenseBackupDocument(snapshot: ExpenseLedgerSnapshot): JSONObject {
  val rows = snapshot.entries.toJsonArray { entry ->
    JSONObject()
      .put("id", entry.backupId)
      .put("date", entry.date.toString())
      .put("amountCents", entry.amountCents)
      .put("category", entry.categoryId)
      .put("note", entry.note)
      .put("payment", entry.paymentMethod)
      .put("kind", entry.kind.name)
      .put("parent", entry.parentBackupId ?: JSONObject.NULL)
      .put("source", entry.sourceKey ?: JSONObject.NULL)
  }
  return JSONObject()
    .put("format", BACKUP_FORMAT)
    .put("version", BACKUP_VERSION)
    .put("expenses", rows)
    .put("settings", snapshot.settings.toExpenseSettingsJson())
}

internal fun encodeExpenseBackup(snapshot: ExpenseLedgerSnapshot): ByteArray = expenseBackupDocument(snapshot)
  .toString()
  .toByteArray(Charsets.UTF_8)
  .also { if (it.size > MAX_BACKUP_BYTES) throw ExpenseBackupTooLarge() }

internal fun readExpenseBackup(input: InputStream): ExpenseLedgerSnapshot {
  val bytes = input.readExpenseBytes(MAX_BACKUP_BYTES, ::ExpenseBackupTooLarge)
  try {
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    val tokener = JSONTokener(text)
    val document = tokener.nextValue() as? JSONObject ?: throw InvalidExpenseBackup()
    @Suppress("DEPRECATION")
    if (tokener.nextClean() != '\u0000') throw InvalidExpenseBackup()
    return parseExpenseBackupDocument(document)
  } catch (error: JSONException) {
    throw InvalidExpenseBackup(error)
  } catch (error: CharacterCodingException) {
    throw InvalidExpenseBackup(error)
  }
}

internal fun parseExpenseBackupDocument(document: JSONObject): ExpenseLedgerSnapshot {
  try {
    val version = document.opt("version")
    if (document.opt("format") != BACKUP_FORMAT || (version != 1 && version != BACKUP_VERSION)) {
      throw InvalidExpenseBackup()
    }
    val settings = if (version == 1) ExpenseLedgerSettings()
      else parseExpenseSettings(document.getJSONObject("settings"))
    val categoryIds = settings.allCategories().mapTo(HashSet(), ExpenseCategory::id)
    val rows = document.getJSONArray("expenses").mapObjects { row ->
      ExpenseEntry(
        date = row.date("date"),
        amountCents = row.cents(),
        categoryId = row.text("category").also { require(it in categoryIds) },
        note = row.text("note", EXPENSE_NOTE_MAX_LENGTH),
        backupId = row.stableId("id"),
        paymentMethod = if (version == 1) "" else row.text("payment", EXPENSE_PAYMENT_MAX_LENGTH),
        kind = if (version == 1) ExpenseKind.Spending else ExpenseKind.valueOf(row.text("kind")),
        parentBackupId = row.nullableText("parent")?.also { require(backupIdPattern.matches(it)) },
        sourceKey = row.nullableText("source")?.also { require(sourceKeyPattern.matches(it)) },
      )
    }
    validateBackupEntries(rows)
    return ExpenseLedgerSnapshot(rows, settings)
  } catch (error: JSONException) {
    throw InvalidExpenseBackup(error)
  } catch (error: IllegalArgumentException) {
    throw InvalidExpenseBackup(error)
  }
}

private fun validateBackupEntries(entries: List<ExpenseEntry>) {
  val originals = entries.filter { it.kind == ExpenseKind.Spending }.associateBy(ExpenseEntry::backupId)
  require(entries.map(ExpenseEntry::backupId).toSet().size == entries.size)
  val sourceKeys = entries.mapNotNull(ExpenseEntry::sourceKey)
  require(sourceKeys.toSet().size == sourceKeys.size)
  require(originals.values.none { it.parentBackupId != null })
  entries.filter { it.kind != ExpenseKind.Spending }.groupBy(ExpenseEntry::parentBackupId)
    .forEach { (parent, returns) ->
      val original = originals[parent] ?: throw InvalidExpenseBackup()
      if (returns.any { it.date < original.date || it.sourceKey != null } ||
        returns.sumOf(ExpenseEntry::amountCents) > original.amountCents
      ) throw InvalidExpenseBackup()
    }
}

internal fun ExpenseLedgerSettings.toExpenseSettingsJson(): JSONObject = JSONObject()
  .put("categories", categories.toJsonArray {
    JSONObject().put("id", it.id).put("name", it.label).put("archived", it.archived)
  })
  .put("templates", templates.toJsonArray(ExpensePreset::toJson))
  .put("recurring", recurring.toJsonArray {
    it.preset.toJson().put("startsOn", it.startsOn.toString())
      .put("frequency", it.frequency.name).put("enabled", it.enabled)
  })
  .put("budgets", budgets.toJsonArray {
    JSONObject().put("month", it.month.toString()).put("category", it.categoryId ?: JSONObject.NULL)
      .put("amountCents", it.amountCents)
  })
  .put("skippedBills", JSONArray(skippedBills.toList()))
  .put("budgetWarnings", budgetWarnings)

internal fun parseExpenseSettings(json: JSONObject): ExpenseLedgerSettings {
  val defaultIds = defaultExpenseCategories.mapTo(HashSet(), ExpenseCategory::id)
  val categories = json.getJSONArray("categories").mapObjects {
    val id = it.text("id")
    require(id in defaultIds || backupIdPattern.matches(id))
    val archived = it.get("archived") as? Boolean ?: throw IllegalArgumentException()
    require(id != OTHER_EXPENSE_CATEGORY || !archived)
    ExpenseCategory(id, it.text("name", EXPENSE_NAME_MAX_LENGTH).also { name -> require(name.isNotBlank()) }, archived)
  }
  val ids = categories.mapTo(defaultIds, ExpenseCategory::id)
  val templates = json.getJSONArray("templates").mapObjects { it.preset(ids) }
  val recurring = json.getJSONArray("recurring").mapObjects {
    ExpenseRecurring(
      preset = it.preset(ids),
      startsOn = it.date("startsOn"),
      frequency = ExpenseFrequency.valueOf(it.text("frequency")),
      enabled = it.get("enabled") as? Boolean ?: throw IllegalArgumentException(),
    )
  }
  val budgets = json.getJSONArray("budgets").mapObjects {
    val rawMonth = it.text("month")
    val month = runCatching { YearMonth.parse(rawMonth) }.getOrNull()
    require(month != null && month.year in 1..9999 && month.toString() == rawMonth)
    val category = it.nullableText("category").also { id -> require(id == null || id in ids) }
    ExpenseBudget(month, category, it.cents())
  }
  val skipped = json.getJSONArray("skippedBills").let { array ->
    List(array.length()) { array.get(it) as? String ?: throw IllegalArgumentException() }
      .onEach { require(it.startsWith("recurring:") && sourceKeyPattern.matches(it)) }.toSet()
  }
  require(categories.distinctBy(ExpenseCategory::id).size == categories.size)
  require(templates.distinctBy(ExpensePreset::id).size == templates.size)
  require(recurring.distinctBy { it.preset.id }.size == recurring.size)
  require(budgets.distinctBy { it.month to it.categoryId }.size == budgets.size)
  return ExpenseLedgerSettings(
    categories, templates, recurring, budgets, skipped,
    json.get("budgetWarnings") as? Boolean ?: throw IllegalArgumentException(),
  )
}

private fun ExpensePreset.toJson() = JSONObject()
  .put("id", id).put("name", name).put("amountCents", amountCents)
  .put("category", categoryId).put("payment", paymentMethod).put("note", note)

private fun JSONObject.preset(categoryIds: Set<String>) = ExpensePreset(
  id = stableId("id"),
  name = text("name", EXPENSE_NAME_MAX_LENGTH).also { require(it.isNotBlank()) },
  amountCents = cents(),
  categoryId = text("category").also { require(it in categoryIds) },
  paymentMethod = text("payment", EXPENSE_PAYMENT_MAX_LENGTH),
  note = text("note", EXPENSE_NOTE_MAX_LENGTH),
)

private fun <T> Iterable<T>.toJsonArray(convert: (T) -> JSONObject): JSONArray =
  JSONArray().also { array -> forEach { array.put(convert(it)) } }

private fun <T> JSONArray.mapObjects(convert: (JSONObject) -> T): List<T> =
  List(length()) { convert(getJSONObject(it)) }

private fun JSONObject.text(key: String, max: Int = Int.MAX_VALUE): String =
  (get(key) as? String ?: throw IllegalArgumentException()).also { require(it.length <= max) }

private fun JSONObject.nullableText(key: String): String? = if (isNull(key)) null else text(key)

private fun JSONObject.stableId(key: String): String = text(key).also { require(backupIdPattern.matches(it)) }

private fun JSONObject.date(key: String): LocalDate {
  val raw = text(key)
  val value = parseExpenseDate(raw)
  require(value != null && value.toString() == raw)
  return value
}

private fun JSONObject.cents(): Long = when (val value = get("amountCents")) {
  is Int -> value.toLong()
  is Long -> value
  else -> throw IllegalArgumentException()
}.also { require(it in 1..EXPENSE_AMOUNT_MAX_CENTS) }
