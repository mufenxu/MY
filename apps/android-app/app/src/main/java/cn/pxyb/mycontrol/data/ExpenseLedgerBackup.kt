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
private const val BASE_BACKUP_VERSION = 2
private const val ACCOUNT_BACKUP_VERSION = 3
private const val TRACKING_BACKUP_VERSION = 4
internal const val CATEGORY_BACKUP_VERSION = 5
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
  val settings = snapshot.withExpenseCategoryDefinitions().settings
  val version = when {
    settings.categories.any { it.parentId != null } -> CATEGORY_BACKUP_VERSION
    settings.tracking != null -> TRACKING_BACKUP_VERSION
    settings.accounts.isNotEmpty() -> ACCOUNT_BACKUP_VERSION
    else -> BASE_BACKUP_VERSION
  }
  val hasAccounts = version >= ACCOUNT_BACKUP_VERSION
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
      .apply {
        if (hasAccounts) {
          put("accountId", entry.accountId ?: JSONObject.NULL)
          put("targetAccountId", entry.targetAccountId ?: JSONObject.NULL)
        }
      }
  }
  return JSONObject()
    .put("format", BACKUP_FORMAT)
    .put("version", version)
    .put("expenses", rows)
    .put("settings", settings.toExpenseSettingsJson(hasAccounts, version >= CATEGORY_BACKUP_VERSION))
}

internal fun ExpenseLedgerSnapshot.withExpenseCategoryDefinitions(): ExpenseLedgerSnapshot {
  val referenced = entries.mapTo(HashSet(), ExpenseEntry::categoryId)
  settings.templates.mapTo(referenced, ExpensePreset::categoryId)
  settings.recurring.mapTo(referenced) { it.preset.categoryId }
  settings.budgets.mapNotNullTo(referenced, ExpenseBudget::categoryId)
  val defined = settings.categories.mapTo(defaultExpenseCategories.mapTo(HashSet(), ExpenseCategory::id), ExpenseCategory::id)
  val categories = settings.allCategories()
  categories.filter { it.id in referenced || it.id in defined }.mapNotNullTo(referenced, ExpenseCategory::parentId)
  // Materialize defaults on first use so the hierarchy survives later edits and deletes.
  val added = categories.filter { it.id in referenced && it.id !in defined }
  return if (added.isEmpty()) this else copy(settings = settings.copy(categories = settings.categories + added))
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
    val version = document.opt("version") as? Int ?: throw InvalidExpenseBackup()
    if (document.opt("format") != BACKUP_FORMAT || version !in 1..CATEGORY_BACKUP_VERSION) {
      throw InvalidExpenseBackup()
    }
    val hasAccounts = version >= ACCOUNT_BACKUP_VERSION
    val hasTracking = version >= TRACKING_BACKUP_VERSION
    val settings = if (version == 1) ExpenseLedgerSettings()
      else parseExpenseSettings(document.getJSONObject("settings"), hasAccounts, hasTracking, version >= CATEGORY_BACKUP_VERSION)
    val categoryIds = settings.categories.mapTo(defaultExpenseCategories.mapTo(HashSet(), ExpenseCategory::id), ExpenseCategory::id)
    val accounts = settings.accounts.associateBy(ExpenseAccount::id)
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
        accountId = if (hasAccounts) row.nullableText("accountId") else null,
        targetAccountId = if (hasAccounts) row.nullableText("targetAccountId") else null,
      ).also { it.validateAccountLinks(accounts) }
    }
    validateBackupEntries(rows)
    val snapshot = ExpenseLedgerSnapshot(rows, settings)
    require(snapshot.cleanExpenseTracking() == snapshot)
    return snapshot
  } catch (error: JSONException) {
    throw InvalidExpenseBackup(error)
  } catch (error: IllegalArgumentException) {
    throw InvalidExpenseBackup(error)
  } catch (error: ExpenseLedgerException) {
    throw InvalidExpenseBackup(error)
  }
}

private fun validateBackupEntries(entries: List<ExpenseEntry>) {
  val originals = entries.filter { it.kind == ExpenseKind.Spending }.associateBy(ExpenseEntry::backupId)
  require(entries.map(ExpenseEntry::backupId).toSet().size == entries.size)
  val sourceKeys = entries.mapNotNull(ExpenseEntry::sourceKey)
  require(sourceKeys.toSet().size == sourceKeys.size)
  require(entries.none { !it.kind.isReturn && it.parentBackupId != null })
  require(entries.none {
    (it.kind.accountOnly || it.kind == ExpenseKind.Income) &&
      (it.sourceKey != null || it.categoryId != OTHER_EXPENSE_CATEGORY || it.paymentMethod.isNotEmpty())
  })
  entries.filter { it.kind.isReturn }.groupBy(ExpenseEntry::parentBackupId)
    .forEach { (parent, returns) ->
      val original = originals[parent] ?: throw InvalidExpenseBackup()
      if (returns.any { it.date < original.date || it.sourceKey != null } ||
        returns.sumOf(ExpenseEntry::amountCents) > original.amountCents
      ) throw InvalidExpenseBackup()
    }
}

private fun ExpenseLedgerSettings.toExpenseSettingsJson(hasAccounts: Boolean, hasSubcategories: Boolean): JSONObject = JSONObject()
  .put("categories", categories.toJsonArray {
    JSONObject().put("id", it.id).put("name", it.label).put("archived", it.archived)
      .apply { if (hasSubcategories) put("parentId", it.parentId ?: JSONObject.NULL) }
  })
  .put("templates", templates.toJsonArray { it.toJson(hasAccounts) })
  .put("recurring", recurring.toJsonArray {
    it.preset.toJson(hasAccounts).put("startsOn", it.startsOn.toString())
      .put("frequency", it.frequency.name).put("enabled", it.enabled)
  })
  .put("budgets", budgets.toJsonArray {
    JSONObject().put("month", it.month.toString()).put("category", it.categoryId ?: JSONObject.NULL)
      .put("amountCents", it.amountCents)
  })
  .put("skippedBills", JSONArray(skippedBills.toList()))
  .put("budgetWarnings", budgetWarnings)
  .apply {
    if (hasAccounts) put("accounts", accounts.toJsonArray {
      JSONObject().put("id", it.id).put("name", it.name).put("type", it.type.name)
        .put("openingDate", it.openingDate.toString()).put("openingBalanceCents", it.openingBalanceCents)
        .put("archived", it.archived)
    })
    if (tracking != null || hasSubcategories) put("tracking", tracking?.toTrackingJson() ?: JSONObject.NULL)
  }

internal fun parseExpenseSettings(
  json: JSONObject, hasAccounts: Boolean = false, hasTracking: Boolean = false, hasSubcategories: Boolean = false,
): ExpenseLedgerSettings {
  val defaultIds = defaultExpenseCategories.mapTo(HashSet(), ExpenseCategory::id)
  val categories = json.getJSONArray("categories").mapObjects {
    val id = it.text("id")
    require(id in defaultIds || backupIdPattern.matches(id))
    val archived = it.get("archived") as? Boolean ?: throw IllegalArgumentException()
    require(id != OTHER_EXPENSE_CATEGORY || !archived)
    val parentId = if (hasSubcategories && it.get("parentId") != JSONObject.NULL) it.text("parentId") else null
    ExpenseCategory(id, it.text("name", EXPENSE_NAME_MAX_LENGTH).also { name -> require(name.isNotBlank()) }, archived, parentId)
  }
  require(!hasSubcategories || validExpenseCategoryParents(categories))
  val ids = categories.mapTo(defaultIds, ExpenseCategory::id)
  val accounts = if (hasAccounts) json.getJSONArray("accounts").mapObjects {
    ExpenseAccount(
      id = it.stableId("id"),
      name = it.text("name", EXPENSE_NAME_MAX_LENGTH).also { name -> require(name.isNotBlank()) },
      type = ExpenseAccountType.valueOf(it.text("type")),
      openingDate = it.date("openingDate"),
      openingBalanceCents = it.integer("openingBalanceCents").also { value ->
        require(value in -EXPENSE_AMOUNT_MAX_CENTS..EXPENSE_AMOUNT_MAX_CENTS)
      },
      archived = it.get("archived") as? Boolean ?: throw IllegalArgumentException(),
    )
  } else emptyList()
  require(!hasAccounts || hasTracking || accounts.isNotEmpty())
  val accountIds = accounts.mapTo(HashSet(), ExpenseAccount::id)
  require(accountIds.size == accounts.size)
  val templates = json.getJSONArray("templates").mapObjects { it.preset(ids, accountIds, hasAccounts) }
  val recurring = json.getJSONArray("recurring").mapObjects {
    ExpenseRecurring(
      preset = it.preset(ids, accountIds, hasAccounts),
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
    accounts,
    if (hasTracking && (!hasSubcategories || json.get("tracking") != JSONObject.NULL)) {
      parseExpenseTracking(json.getJSONObject("tracking"))
    } else null,
  )
}

private fun ExpenseTracking.toTrackingJson(): JSONObject = JSONObject()
  .put("tags", tags.entries.toJsonArray { (id, values) ->
    JSONObject().put("expenseId", id).put("tags", JSONArray(values.toList()))
  })
  .put("receivables", receivables.toJsonArray {
    JSONObject().put("expenseId", it.expenseId).put("kind", it.kind.name)
      .put("expectedCents", it.expectedCents).put("note", it.note)
  })
  .put("creditBills", creditBills.toJsonArray {
    JSONObject().put("id", it.id).put("accountId", it.accountId).put("statementDate", it.statementDate.toString())
      .put("dueDate", it.dueDate.toString()).put("amountCents", it.amountCents)
      .put("reminderDays", it.reminderDays ?: JSONObject.NULL).put("paymentIds", JSONArray(it.paymentIds.toList()))
  })
  .put("balanceChecks", balanceChecks.toJsonArray {
    JSONObject().put("accountId", it.accountId).put("date", it.date.toString()).put("actualCents", it.actualCents)
  })

private fun parseExpenseTracking(json: JSONObject): ExpenseTracking {
  val tagRows = json.getJSONArray("tags").mapObjects { row ->
    val values = row.getJSONArray("tags").stringSet()
    require(values.isNotEmpty() && validExpenseTags(values))
    row.stableId("expenseId") to values
  }
  val tags = tagRows.toMap()
  require(tags.size == tagRows.size)
  return ExpenseTracking(
    tags = tags,
    receivables = json.getJSONArray("receivables").mapObjects {
      ExpenseReceivable(it.stableId("expenseId"), ExpenseReceivableKind.valueOf(it.text("kind")),
        it.integer("expectedCents").also { amount -> require(amount in 1..EXPENSE_AMOUNT_MAX_CENTS) },
        it.text("note", 80))
    },
    creditBills = json.getJSONArray("creditBills").mapObjects {
      val statement = it.date("statementDate")
      val due = it.date("dueDate").also { day -> require(day >= statement) }
      val reminder = if (it.isNull("reminderDays")) null
        else it.integer("reminderDays").also { days -> require(days in 0..30) }.toInt()
      val payments = it.getJSONArray("paymentIds").stringSet().also { ids -> require(ids.all(backupIdPattern::matches)) }
      ExpenseCreditBill(it.stableId("id"), it.stableId("accountId"), statement, due, it.cents(), reminder, payments)
    },
    balanceChecks = json.getJSONArray("balanceChecks").mapObjects {
      ExpenseBalanceCheck(it.stableId("accountId"), it.date("date"),
        it.integer("actualCents").also { value -> require(value in -EXPENSE_AMOUNT_MAX_CENTS..EXPENSE_AMOUNT_MAX_CENTS) })
    },
  )
}

private fun JSONArray.stringSet(): Set<String> =
  List(length()) { get(it) as? String ?: throw IllegalArgumentException() }.toSet().also { require(it.size == length()) }

private fun ExpensePreset.toJson(hasAccounts: Boolean) = JSONObject()
  .put("id", id).put("name", name).put("amountCents", amountCents)
  .put("category", categoryId).put("payment", paymentMethod).put("note", note)
  .apply { if (hasAccounts) put("accountId", accountId ?: JSONObject.NULL) }

private fun JSONObject.preset(categoryIds: Set<String>, accountIds: Set<String>, hasAccounts: Boolean) = ExpensePreset(
  id = stableId("id"),
  name = text("name", EXPENSE_NAME_MAX_LENGTH).also { require(it.isNotBlank()) },
  amountCents = cents(),
  categoryId = text("category").also { require(it in categoryIds) },
  paymentMethod = text("payment", EXPENSE_PAYMENT_MAX_LENGTH),
  note = text("note", EXPENSE_NOTE_MAX_LENGTH),
  accountId = if (hasAccounts) nullableText("accountId").also { require(it == null || it in accountIds) } else null,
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

private fun JSONObject.cents(): Long = integer("amountCents").also { require(it in 1..EXPENSE_AMOUNT_MAX_CENTS) }

private fun JSONObject.integer(key: String): Long = when (val value = get(key)) {
  is Int -> value.toLong()
  is Long -> value
  else -> throw IllegalArgumentException()
}
