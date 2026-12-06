package cn.pxyb.mycontrol.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

internal const val OTHER_EXPENSE_CATEGORY = "Other"
internal const val HOUSING_EXPENSE_CATEGORY = "14abf46628de40adafa2b703fc9f0fa2"
internal const val HEALTH_EXPENSE_CATEGORY = "e0a7cde305fb4269b55285ecaef17693"
internal const val EDUCATION_EXPENSE_CATEGORY = "980b93dc20774fd896ef34d943cd1a2e"
internal const val GIFTS_EXPENSE_CATEGORY = "e088d23602fa4c2d91d49e565ad11638"
internal const val PETS_EXPENSE_CATEGORY = "6d6b701cbe6743ab9bd9543e1fa4bf1c"
internal const val MEALS_EXPENSE_CATEGORY = "c20885db03ad4d5abaa6b6e8114631bc"
internal const val LONG_DISTANCE_EXPENSE_CATEGORY = "42747e4df7c1417c88a1f646bf1ff7b1"
internal const val RENT_EXPENSE_CATEGORY = "acd74248374541cc8cd185c1e641b8ae"
internal const val EXPENSE_PAYMENT_MAX_LENGTH = 60
internal const val EXPENSE_NAME_MAX_LENGTH = 30
internal val defaultExpenseCategories = listOf(
  ExpenseCategory("Food", "餐饮"), ExpenseCategory("Transport", "交通"),
  ExpenseCategory("Shopping", "购物"), ExpenseCategory("Daily", "日用"),
  ExpenseCategory("Entertainment", "娱乐"), ExpenseCategory(OTHER_EXPENSE_CATEGORY, "其他"),
)
internal val additionalDefaultExpenseCategories = listOf(
  ExpenseCategory(HOUSING_EXPENSE_CATEGORY, "居住缴费"),
  ExpenseCategory(HEALTH_EXPENSE_CATEGORY, "医疗健康"),
  ExpenseCategory(EDUCATION_EXPENSE_CATEGORY, "学习教育"),
  ExpenseCategory(GIFTS_EXPENSE_CATEGORY, "人情往来"),
  ExpenseCategory(PETS_EXPENSE_CATEGORY, "宠物"),
)

internal enum class DefaultExpenseSubcategory(val id: String, val label: String, val parentId: String) {
  Breakfast("9d0099c323ce4c2e84d4c070a8108fe5", "早餐", "Food"),
  Lunch("7a0dda72b3444045a489eaaae14d3879", "午餐", "Food"),
  Dinner("354cfe2f12ce416ab1cbf3d3edc9ce34", "晚餐", "Food"),
  LateNightMeal("39ba87a617a84017a7d6ea646b07bd6f", "夜宵", "Food"),
  Snacks("e172f422d5e24b4abe0f9372228210ac", "零食", "Food"),
  Drinks("b90fa878f6d84f80ba6a6edaa2b6cb05", "饮料奶茶", "Food"),
  Staples("cbc4f4bc7c9241338d657a0dde5a0b4a", "粮油副食", "Food"),

  OnlineShopping("ef4f7f9effd64478932b68c7d228822e", "网购", "Shopping"),
  Supermarket("5929f4db2d5f449083392523fcc002d2", "超市", "Shopping"),
  Produce("169b50c5208442d0abfb38cfb26dcb63", "蔬菜瓜果", "Shopping"),
  Clothing("568539381cfe4222882469e7c75cecc6", "服饰鞋帽", "Shopping"),
  DailyGoods("c0d359d4ba9d4109b0e2cdac65352715", "日用百货", "Shopping"),
  Beauty("f15226099b7841c5b46e84dbecdb98b2", "美妆个护", "Shopping"),
  Electronics("efa863bd585442919725006e525fdd51", "数码家电", "Shopping"),
  Accessories("62d68f158a584fab90dee67b884bae09", "配饰包表", "Shopping"),

  MoviesAndShows("7b4a34f57e8a4189a1b6122c84bec566", "电影演出", "Entertainment"),
  Games("a5d29b787ea54c41988d07135292f0cf", "游戏", "Entertainment"),
  Karaoke("ca5ce26e4fb741f5a53cbe520434c62d", "KTV", "Entertainment"),
  Gatherings("69ae9df05ced4050bb99328bb2d5ee4a", "团建聚会", "Entertainment"),
  BoardGames("caaceb332c4e42278239c09830e0dc7f", "棋牌桌游", "Entertainment"),
  Vacations("86efcc650c3e467aab983e86da82f288", "旅游度假", "Entertainment"),
  Subscriptions("58e4fd6d829d40e98cde237ec4a7867c", "会员订阅", "Entertainment"),

  RentAndMortgage("0c6ee9857a39413b925d86f6c6adee0f", "房租房贷", HOUSING_EXPENSE_CATEGORY),
  Furniture("3bd6e8d0eb564a02bc4df6cf75565179", "家居大件", HOUSING_EXPENSE_CATEGORY),
  KitchenSupplies("7e82548de34f464798024c0822597a9a", "厨房用品", HOUSING_EXPENSE_CATEGORY),
  Utilities("f4e8f86cbbc84942b1bd2f0a826ae0de", "水电燃气", HOUSING_EXPENSE_CATEGORY),
  InternetAndPhone("b624cab443404d88bc5409bed4852606", "宽带话费", HOUSING_EXPENSE_CATEGORY),
  ParkingSpace("4966ad5b394e466ab4955007e7039911", "车位", HOUSING_EXPENSE_CATEGORY),
  PropertyRepairs("66591897eacc4f3aa9c21b8942e4f736", "物业维修", HOUSING_EXPENSE_CATEGORY),
  Cleaning("5e2a50a54faf4466b8a8d3b8fe17f758", "保洁", HOUSING_EXPENSE_CATEGORY),
  ParcelDelivery("bd7623e17aaf404bad3869873d9c057f", "快递", HOUSING_EXPENSE_CATEGORY),

  PublicTransit("c4ee0fc49efb451b955c1ca21496e60f", "公交地铁", "Transport"),
  Taxi("d6820016ed504ef7806b3e0211c9d209", "出租车", "Transport"),
  HighSpeedRail("38431941dda2482283de2652a538bd93", "高铁", "Transport"),
  Flights("f2004aff98dd401dba2b434f8ffb5369", "飞机", "Transport"),
  Fuel("ec408dd9dd644efe92abcd93fa719c35", "加油", "Transport"),
  Charging("8e6e9df1e4524daaae3fb964c42dfa5f", "充电", "Transport"),
  Parking("e3c9c8c1132941319379d906c701edbb", "停车", "Transport"),
  HighwayTolls("14f6dacc44084884861e5445c9162c41", "高速费", "Transport"),
  CarMaintenance("690b83bdd3df4511afa448ffd1bc4ff5", "修车保养", "Transport"),

  PetFood("ae3cc158412f4d7b8f5fce8568c938cc", "宠物食品", PETS_EXPENSE_CATEGORY),
  PetSupplies("0c5598692a63480e9e3541dbffd0920a", "宠物用品", PETS_EXPENSE_CATEGORY),
  PetHealthcare("bd50cdb129084fbeb9590527446c4e79", "宠物医疗", PETS_EXPENSE_CATEGORY),
  PetGrooming("85faef08aae945d7b0cfb60df214c83f", "宠物洗护", PETS_EXPENSE_CATEGORY),

  Courses("053d2086d8b04b18831abd9f6504f20c", "课程", EDUCATION_EXPENSE_CATEGORY),
  Training("b50d176209b5427aaad071dde3b89587", "学习培训", EDUCATION_EXPENSE_CATEGORY),
  Fitness("d09ca6a7db454341bc00af3d3040fc30", "健身", EDUCATION_EXPENSE_CATEGORY),

  CashGifts("6a741b45ed1749f3ab1b43df3baf7e1a", "红包", GIFTS_EXPENSE_CATEGORY),
  Gifts("a6e9fe4f2348402987feea61676d7fac", "礼物", GIFTS_EXPENSE_CATEGORY),
  TreatingGuests("384b6257e4ff4ec0b154448520b7c49c", "请客", GIFTS_EXPENSE_CATEGORY),

  Hospital("1c7b0623a8544616ae18e4917cfdb839", "医院", HEALTH_EXPENSE_CATEGORY),
  Medicine("8fe58abc7b1246d9a0f3a08f0433917b", "买药", HEALTH_EXPENSE_CATEGORY),
  Supplements("067ad5b6d331476e95a4d01772ac3240", "保健品", HEALTH_EXPENSE_CATEGORY);

  companion object {
    private val byId = entries.associateBy(DefaultExpenseSubcategory::id)

    fun fromId(id: String): DefaultExpenseSubcategory? = byId[id]
  }
}

private val defaultExpenseSubcategories = DefaultExpenseSubcategory.entries.map {
  ExpenseCategory(it.id, it.label, parentId = it.parentId)
}

internal data class ExpenseCategory(
  val id: String, val label: String, val archived: Boolean = false, val parentId: String? = null,
)

internal enum class ExpenseKind(val label: String) {
  Spending("支出"), Refund("退款"), Reimbursement("报销"), Income("收入"),
  Transfer("转账"), BalanceIncrease("余额调整"), BalanceDecrease("余额调整");

  val isReturn: Boolean get() = this == Refund || this == Reimbursement
  val accountOnly: Boolean get() = this == Transfer || this == BalanceIncrease || this == BalanceDecrease
}

internal data class ExpenseEntry(
  val date: LocalDate,
  val amountCents: Long,
  val categoryId: String,
  val note: String,
  val backupId: String = "",
  val paymentMethod: String = "",
  val kind: ExpenseKind = ExpenseKind.Spending,
  val parentBackupId: String? = null,
  val sourceKey: String? = null,
  val accountId: String? = null,
  val targetAccountId: String? = null,
) {
  val netCents: Long get() = when {
    kind == ExpenseKind.Spending -> amountCents
    kind.isReturn -> -amountCents
    else -> 0L
  }
}

internal data class ExpenseDraft(
  val original: ExpenseEntry? = null,
  val amount: String = original?.let { formatExpenseAmount(it.amountCents) }.orEmpty(),
  val date: String = (original?.date ?: LocalDate.now()).toString(),
  val categoryId: String? = original?.categoryId,
  val note: String = original?.note.orEmpty(),
  val legacyPaymentMethod: String = original?.paymentMethod.orEmpty(),
  val kind: ExpenseKind = original?.kind ?: ExpenseKind.Spending,
  val parentBackupId: String? = original?.parentBackupId,
  val sourceKey: String? = original?.sourceKey,
  val accountId: String? = original?.accountId,
  val targetAccountId: String? = original?.targetAccountId,
  val tagText: String? = null,
  val recordId: String? = null,
)

internal data class ExpensePreset(
  val id: String,
  val name: String,
  val amountCents: Long,
  val categoryId: String,
  val paymentMethod: String = "",
  val note: String = "",
  val accountId: String? = null,
)

internal enum class ExpenseFrequency(val label: String) {
  Weekly("每周"), Monthly("每月"), Yearly("每年"),
}

internal data class ExpenseRecurring(
  val preset: ExpensePreset,
  val startsOn: LocalDate,
  val frequency: ExpenseFrequency,
  val enabled: Boolean = true,
)

internal data class ExpenseDueBill(val plan: ExpenseRecurring, val date: LocalDate) {
  val key: String get() = "recurring:${plan.preset.id}:$date"
}

internal data class ExpenseBudget(val month: YearMonth, val categoryId: String?, val amountCents: Long)

internal data class ExpenseLedgerSettings(
  val categories: List<ExpenseCategory> = emptyList(),
  val templates: List<ExpensePreset> = emptyList(),
  val recurring: List<ExpenseRecurring> = emptyList(),
  val budgets: List<ExpenseBudget> = emptyList(),
  val skippedBills: Set<String> = emptySet(),
  val budgetWarnings: Boolean = false,
  val accounts: List<ExpenseAccount> = emptyList(),
  val tracking: ExpenseTracking? = null,
) {
  fun allCategories(): List<ExpenseCategory> {
    val savedRoots = categories.filter { it.parentId == null }
    val rootAliases = additionalDefaultExpenseCategories.mapNotNull { proposed ->
      if (savedRoots.any { it.id == proposed.id }) return@mapNotNull null
      savedRoots.firstOrNull { it.label.equals(proposed.label, ignoreCase = true) }
        ?.let { proposed.id to it.id }
    }.toMap()
    val roots = defaultExpenseCategories + additionalDefaultExpenseCategories.filterNot { it.id in rootAliases } +
      savedRoots
    val subcategories = categories.filter { it.parentId != null }
    val defaults = defaultExpenseSubcategories.mapNotNull { child ->
      val parent = rootAliases[child.parentId] ?: child.parentId
      if (subcategories.any {
          it.id != child.id && it.parentId == parent && it.label.equals(child.label, ignoreCase = true)
        }) null else child.copy(parentId = parent)
    }
    return (roots + defaults + categories).associateBy(ExpenseCategory::id).values.toList()
  }
}

internal data class ExpenseLedgerSnapshot(
  val entries: List<ExpenseEntry> = emptyList(),
  val settings: ExpenseLedgerSettings = ExpenseLedgerSettings(),
)

internal data class ExpenseCategoryTotal(val spentCents: Long = 0, val returnedCents: Long = 0) {
  val netCents: Long get() = spentCents - returnedCents
}

internal data class ExpenseLedgerSummary(
  val todayCents: Long,
  val monthCents: Long,
  val categoryTotals: Map<String, ExpenseCategoryTotal>,
  val entriesByDate: Map<LocalDate, List<ExpenseEntry>>,
  val monthIncomeCents: Long,
) {
  val monthGrossCents: Long get() = categoryTotals.values.sumOf(ExpenseCategoryTotal::spentCents)
  val monthReturnedCents: Long get() = categoryTotals.values.sumOf(ExpenseCategoryTotal::returnedCents)
}

internal data class ExpenseMonthTrend(
  val dailyCents: List<Long>,
  val cumulativeCents: List<Long>,
  val previousCumulativeCents: List<Long>,
)

internal data class ExpenseBudgetUsage(val budget: ExpenseBudget, val usedCents: Long) {
  val remainingCents: Long get() = budget.amountCents - usedCents
  val nearLimit: Boolean get() = usedCents >= budget.amountCents - budget.amountCents / 5
}

internal class ExpenseLedgerException(message: String) : Exception(message)

internal const val EXPENSE_NOTE_MAX_LENGTH = 200
internal const val EXPENSE_AMOUNT_MAX_CENTS = 99_999_999_999L
internal const val EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH = 128

private val expenseAmountPattern = Regex("""(?:[0-9]{1,9}(?:[.,][0-9]{0,2})?|[.,][0-9]{1,2})""")

private fun parseExpenseMagnitude(amount: String): Long? {
  if (!expenseAmountPattern.matches(amount)) return null
  return amount.replace(',', '.').toBigDecimal().movePointRight(2).longValueExact()
}

internal fun parseExpenseCents(input: String): Long? = parseExpenseMagnitude(input.trim())?.takeIf { it > 0 }

internal fun parseSignedExpenseCents(input: String): Long? {
  val amount = input.trim()
  val cents = parseExpenseMagnitude(amount.removePrefix("-")) ?: return null
  return if (amount.startsWith("-")) -cents else cents
}

internal sealed interface ExpenseAmountCalculation {
  data class Value(val cents: Long) : ExpenseAmountCalculation

  enum class Error(val message: String) : ExpenseAmountCalculation {
    Invalid("请检查金额格式或补全算式。"),
    DivisionByZero("除数不能为 0。"),
    TooLarge("计算结果超出可记账金额范围。"),
  }
}

internal fun calculateExpenseAmount(input: String): ExpenseAmountCalculation {
  val expression = input.trim()
  if (expression.length > EXPENSE_AMOUNT_EXPRESSION_MAX_LENGTH) return ExpenseAmountCalculation.Error.Invalid
  val normalized = expression.replace('−', '-').replace('×', '*').replace('÷', '/')
  val unsigned = normalized.removePrefix("-")
  val operands = unsigned.split('+', '-', '*', '/').map { operand ->
    val cents = parseExpenseMagnitude(operand.trim()) ?: return ExpenseAmountCalculation.Error.Invalid
    BigDecimal.valueOf(cents, 2)
  }
  val operators = unsigned.filter { it == '+' || it == '-' || it == '*' || it == '/' }
  var totalNumerator = BigDecimal.ZERO
  var totalDenominator = BigDecimal.ONE
  var termNumerator = if (normalized.startsWith('-')) operands.first().negate() else operands.first()
  var termDenominator = BigDecimal.ONE

  // 保留分数到最后一步，避免先舍入除法结果导致分值算错。
  fun addTerm() {
    totalNumerator = totalNumerator * termDenominator + termNumerator * totalDenominator
    totalDenominator *= termDenominator
  }

  operators.forEachIndexed { index, operator ->
    val operand = operands[index + 1]
    when (operator) {
      '*' -> termNumerator *= operand
      '/' -> {
        if (operand.signum() == 0) return ExpenseAmountCalculation.Error.DivisionByZero
        termDenominator *= operand
      }
      else -> {
        addTerm()
        termNumerator = if (operator == '-') operand.negate() else operand
        termDenominator = BigDecimal.ONE
      }
    }
  }
  addTerm()
  val cents = totalNumerator.divide(totalDenominator, 2, RoundingMode.HALF_UP).movePointRight(2)
  return if (cents.abs() <= BigDecimal.valueOf(EXPENSE_AMOUNT_MAX_CENTS)) {
    ExpenseAmountCalculation.Value(cents.longValueExact())
  } else {
    ExpenseAmountCalculation.Error.TooLarge
  }
}

internal fun formatExpenseAmount(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString()

internal fun newExpenseId(): String = UUID.randomUUID().toString().replace("-", "")

internal fun parseExpenseDate(value: String): LocalDate? =
  runCatching { LocalDate.parse(value.trim()) }.getOrNull()?.takeIf { it.year in 1..9999 }

internal fun List<ExpenseCategory>.expenseCategoryLabel(id: String): String =
  firstOrNull { it.id == id }?.let { category ->
    val parent = category.parentId?.let { parentId -> firstOrNull { it.id == parentId } }
    if (parent == null) category.label else "${parent.label} / ${category.label}"
  } ?: "其他"

internal fun List<ExpenseCategory>.selectableExpenseCategories(selectedId: String? = null): List<ExpenseCategory> {
  val selectedParent = firstOrNull { it.id == selectedId }?.parentId
  val archived = filter(ExpenseCategory::archived).mapTo(HashSet(), ExpenseCategory::id)
  return filter { it.id == selectedId || it.id == selectedParent || (it.id !in archived && it.parentId !in archived) }
}

internal fun validExpenseCategoryParents(categories: List<ExpenseCategory>): Boolean {
  val builtinRoots = defaultExpenseCategories.mapTo(HashSet(), ExpenseCategory::id)
  val roots = categories.filter { it.parentId == null }.mapTo(builtinRoots.toMutableSet(), ExpenseCategory::id)
  return categories.all { it.parentId == null || (it.id !in builtinRoots && it.parentId in roots) }
}

internal fun ExpenseLedgerSummary.groupedCategoryTotals(categories: List<ExpenseCategory>): Map<String, ExpenseCategoryTotal> {
  val parents = categories.associate { it.id to it.parentId }
  return buildMap {
    categoryTotals.forEach { (id, total) ->
      val groupId = parents[id] ?: id
      val previous = get(groupId) ?: ExpenseCategoryTotal()
      put(groupId, ExpenseCategoryTotal(previous.spentCents + total.spentCents, previous.returnedCents + total.returnedCents))
    }
  }
}

internal fun expenseLedgerSummary(
  entries: List<ExpenseEntry>,
  today: LocalDate,
  month: YearMonth,
  category: String?,
  noteQuery: String,
  accountFilter: String? = null,
): ExpenseLedgerSummary {
  val monthEntries = entries.filter { !it.kind.accountOnly && YearMonth.from(it.date) == month }
  val search = noteQuery.trim()
  val filtered = monthEntries.filter {
    (category == null || it.categoryId == category) &&
      (accountFilter == null || it.accountId.orEmpty() == accountFilter) && it.note.contains(search, ignoreCase = true)
  }
  return ExpenseLedgerSummary(
    todayCents = entries.sumOf { if (it.date == today) it.netCents else 0L },
    monthCents = monthEntries.sumOf(ExpenseEntry::netCents),
    categoryTotals = monthEntries.filter { it.kind != ExpenseKind.Income }.groupingBy(ExpenseEntry::categoryId)
      .fold(ExpenseCategoryTotal()) { total, entry ->
        if (entry.kind == ExpenseKind.Spending) total.copy(spentCents = total.spentCents + entry.amountCents)
        else total.copy(returnedCents = total.returnedCents + entry.amountCents)
      },
    entriesByDate = filtered.groupBy(ExpenseEntry::date),
    monthIncomeCents = monthEntries.sumOf { if (it.kind == ExpenseKind.Income) it.amountCents else 0L },
  )
}

internal fun expenseMonthTrend(entries: List<ExpenseEntry>, month: YearMonth, today: LocalDate): ExpenseMonthTrend {
  val start = month.atDay(1)
  val through = minOf(today, month.atEndOfMonth())
  if (through.isBefore(start)) return ExpenseMonthTrend(emptyList(), emptyList(), emptyList())

  val previousMonth = month.minusMonths(1)
  val previousStart = previousMonth.atDay(1)
  val netByDate = entries.asSequence()
    .filter { it.netCents != 0L && it.date >= previousStart && it.date <= through }
    .groupingBy(ExpenseEntry::date)
    .fold(0L) { total, entry -> total + entry.netCents }

  fun dailyAmounts(period: YearMonth, days: Int): List<Long> =
    List(days) { netByDate[period.atDay(it + 1)] ?: 0L }

  val daily = dailyAmounts(month, through.dayOfMonth)
  val previous = if (netByDate.keys.any { it < start }) {
    dailyAmounts(previousMonth, minOf(through.dayOfMonth, previousMonth.lengthOfMonth()))
      .runningFold(0L, Long::plus).drop(1)
  } else {
    emptyList()
  }
  return ExpenseMonthTrend(daily, daily.runningFold(0L, Long::plus).drop(1), previous)
}

internal fun expenseBudgetUsage(
  settings: ExpenseLedgerSettings,
  summary: ExpenseLedgerSummary,
  month: YearMonth,
): List<ExpenseBudgetUsage> {
  val monthBudgets = settings.budgets.filter { it.month == month }
  if (monthBudgets.isEmpty()) return emptyList()
  val grouped = summary.groupedCategoryTotals(settings.allCategories())
  return monthBudgets.map { budget ->
    val net = if (budget.categoryId == null) summary.monthCents
      else (grouped[budget.categoryId] ?: summary.categoryTotals[budget.categoryId])?.netCents ?: 0
    ExpenseBudgetUsage(budget, net.coerceAtLeast(0))
  }
}

internal fun dueExpenseBills(
  settings: ExpenseLedgerSettings,
  entries: List<ExpenseEntry>,
  today: LocalDate,
): List<ExpenseDueBill> {
  val completed = entries.mapNotNullTo(settings.skippedBills.toMutableSet(), ExpenseEntry::sourceKey)
  return settings.recurring.asSequence().filter(ExpenseRecurring::enabled).flatMap { plan ->
    generateSequence(0L) { it + 1 }.map { index ->
      // 从首次日期计算每一期，短月顺延后的日期不会改变下个月的扣款日。
      when (plan.frequency) {
        ExpenseFrequency.Weekly -> plan.startsOn.plusWeeks(index)
        ExpenseFrequency.Monthly -> plan.startsOn.plusMonths(index)
        ExpenseFrequency.Yearly -> plan.startsOn.plusYears(index)
      }
    }.takeWhile { !it.isAfter(today) }.map { ExpenseDueBill(plan, it) }
  }.filterNot { it.key in completed }.sortedBy(ExpenseDueBill::date).toList()
}

internal fun validateExpenseReturn(entry: ExpenseEntry, original: ExpenseEntry?, returns: List<ExpenseEntry>) {
  if (original == null || original.kind != ExpenseKind.Spending) {
    throw ExpenseLedgerException("原支出已不存在。")
  }
  if (entry.date.isBefore(original.date)) {
    throw ExpenseLedgerException("退款或报销日期不能早于原支出。")
  }
  val returned = returns.filterNot { it.backupId == entry.backupId }.sumOf(ExpenseEntry::amountCents)
  if (entry.amountCents > original.amountCents - returned) {
    throw ExpenseLedgerException("退款和报销合计不能超过原支出。")
  }
}

internal data class ExpenseRestoreResult(
  val snapshot: ExpenseLedgerSnapshot,
  val added: Int,
  val skipped: Int,
  val conflicts: Int = 0,
  val settingsChanged: Boolean = false,
  val matched: Int = 0,
)

internal fun ExpenseLedgerSnapshot.saveExpense(
  entry: ExpenseEntry, tags: Set<String>? = null, newRecordId: String? = null,
): ExpenseLedgerSnapshot {
  if (newRecordId != null) {
    val submitted = entries.firstOrNull { it.backupId == newRecordId }
    if (submitted != null) {
      if (submitted == entry.copy(backupId = newRecordId) &&
        settings.tracking?.tags?.get(newRecordId).orEmpty() == tags.orEmpty()
      ) return this
      throw ExpenseLedgerException("这份草稿已保存，请在流水中打开原账目修改。")
    }
  }
  val existing = entries.firstOrNull { it.backupId == entry.backupId }
  if (entry.backupId.isNotEmpty() && existing == null) throw ExpenseLedgerException("这笔记录已不存在。")
  val candidate = existing?.copy(
    date = entry.date, amountCents = entry.amountCents, categoryId = entry.categoryId,
    note = entry.note, paymentMethod = entry.paymentMethod,
    accountId = entry.accountId, targetAccountId = entry.targetAccountId,
  ) ?: entry.copy(backupId = newRecordId ?: newExpenseId())
  validateEntry(candidate, settings)
  val accounts = settings.accounts.associateBy(ExpenseAccount::id)
  candidate.validateAccountLinks(accounts)
  val original = if (candidate.kind.isReturn) entries.firstOrNull { it.backupId == candidate.parentBackupId } else null
  if ((accounts[candidate.accountId]?.archived == true && candidate.accountId != existing?.accountId
      && candidate.accountId != original?.accountId) ||
    (accounts[candidate.targetAccountId]?.archived == true && candidate.targetAccountId != existing?.targetAccountId)
  ) throw ExpenseLedgerException("请选择可用的资金账户。")
  if (candidate.sourceKey != null && existing == null &&
    (candidate.sourceKey in settings.skippedBills || entries.any { it.sourceKey == candidate.sourceKey })
  ) throw ExpenseLedgerException("这期账单已处理。")

  val saved = if (candidate.kind == ExpenseKind.Spending) {
    val receivable = settings.tracking?.receivables?.firstOrNull { it.expenseId == candidate.backupId }
    if (receivable != null && receivable.expectedCents > candidate.amountCents) {
      throw ExpenseLedgerException("请先更新待收款金额，再修改原支出金额。")
    }
    val returns = entries.filter { it.parentBackupId == candidate.backupId }
    if (returns.sumOf(ExpenseEntry::amountCents) > candidate.amountCents || returns.any { it.date < candidate.date }) {
      throw ExpenseLedgerException("金额和日期需要与已登记的退款、报销相容。")
    }
    candidate
  } else if (candidate.kind.isReturn) {
    validateExpenseReturn(candidate, original, entries.filter { it.parentBackupId == candidate.parentBackupId })
    candidate.linkTo(requireNotNull(original))
  } else candidate

  val updated = if (existing == null) listOf(saved) + entries else entries.map {
    when {
      it.backupId == saved.backupId -> saved
      it.parentBackupId == saved.backupId -> it.linkTo(saved)
      else -> it
    }
  }
  val snapshot = copy(entries = updated.sortedByDescending(ExpenseEntry::date)).cleanExpenseTracking()
  return if (tags == null) snapshot else snapshot.withExpenseTags(saved.backupId, tags)
}

internal fun ExpenseLedgerSnapshot.removeExpense(id: String): ExpenseLedgerSnapshot {
  if (entries.any { it.parentBackupId == id }) {
    throw ExpenseLedgerException("请先删除这笔支出关联的退款和报销。")
  }
  return copy(entries = entries.filterNot { it.backupId == id }).cleanExpenseTracking()
}

internal fun ExpenseLedgerSnapshot.importExpenses(
  imported: List<ExpenseEntry>,
  matches: Map<String, String> = emptyMap(),
): ExpenseRestoreResult {
  val known = entries.mapNotNullTo(HashSet(), ExpenseEntry::sourceKey)
  val manual = entries.filter { it.kind == ExpenseKind.Spending && it.sourceKey == null }.associateBy(ExpenseEntry::backupId)
  val linked = HashMap<String, ExpenseEntry>()
  val accounts = settings.accounts.associateBy(ExpenseAccount::id)
  val added = buildList {
    for (entry in imported) {
      validateEntry(entry, settings)
      entry.validateAccountLinks(accounts)
      if (accounts[entry.accountId]?.archived == true) throw ExpenseLedgerException("请选择可用的资金账户。")
      check(entry.backupId.isEmpty() && entry.kind == ExpenseKind.Spending && entry.sourceKey != null)
      if (!known.add(entry.sourceKey)) continue
      val matchId = matches[entry.sourceKey]?.takeIf(String::isNotEmpty)
      if (matchId == null) {
        add(entry.copy(backupId = newExpenseId()))
      } else {
        val existing = manual[matchId]
        if (existing == null || matchId in linked || !entry.canMatchExpense(existing)) {
          throw ExpenseLedgerException("匹配的手记账目已变化，请重新选择。")
        }
        linked[matchId] = existing.copy(sourceKey = entry.sourceKey, accountId = existing.accountId ?: entry.accountId)
      }
    }
  }
  return ExpenseRestoreResult(
    copy(entries = (added.asReversed() + entries.map { linked[it.backupId] ?: it }).sortedByDescending(ExpenseEntry::date)),
    added.size,
    imported.size - added.size - linked.size,
    matched = linked.size,
  )
}

internal fun ExpenseEntry.canMatchExpense(manual: ExpenseEntry): Boolean =
  manual.sourceKey == null && manual.kind == ExpenseKind.Spending && date == manual.date &&
    amountCents == manual.amountCents && (accountId == null || manual.accountId == null || accountId == manual.accountId)

internal fun ExpenseLedgerSnapshot.mergeBackup(backup: ExpenseLedgerSnapshot): ExpenseRestoreResult {
  val mergedSettings = settings.copy(
    categories = (settings.categories + backup.settings.categories).distinctBy(ExpenseCategory::id),
    templates = (settings.templates + backup.settings.templates).distinctBy(ExpensePreset::id),
    recurring = (settings.recurring + backup.settings.recurring).distinctBy { it.preset.id },
    budgets = (settings.budgets + backup.settings.budgets).distinctBy { it.month to it.categoryId },
    skippedBills = settings.skippedBills + backup.settings.skippedBills,
    budgetWarnings = if (settings == ExpenseLedgerSettings()) backup.settings.budgetWarnings else settings.budgetWarnings,
    accounts = (settings.accounts + backup.settings.accounts).distinctBy(ExpenseAccount::id),
  )
  if (!validExpenseCategoryParents(mergedSettings.categories)) {
    throw ExpenseLedgerException("备份与当前账本的分类层级冲突，无法合并。")
  }
  val accounts = mergedSettings.accounts.associateBy(ExpenseAccount::id)
  val byId = entries.associateBy(ExpenseEntry::backupId)
  val bySource = entries.filter { it.sourceKey != null }.associateBy(ExpenseEntry::sourceKey)
  val parents = HashMap<String, ExpenseEntry>()
  val added = LinkedHashMap<String, ExpenseEntry>()
  var skipped = 0
  var conflicts = 0
  for (entry in backup.entries.filterNot { it.kind.isReturn }) {
    val existing = byId[entry.backupId] ?: bySource[entry.sourceKey]
    if (existing != null) {
      if (entry.kind == ExpenseKind.Spending) parents[entry.backupId] = existing
      skipped++
      continue
    }
    try {
      entry.validateAccountLinks(accounts)
      if (entry.kind == ExpenseKind.Spending) parents[entry.backupId] = entry
      added[entry.backupId] = entry
    } catch (_: ExpenseLedgerException) {
      conflicts++
    }
  }
  val returns = entries.filter { it.parentBackupId != null }
    .groupBy(ExpenseEntry::parentBackupId).mapValuesTo(HashMap()) { it.value.toMutableList() }
  for (entry in backup.entries.filter { it.kind.isReturn }) {
    if (entry.backupId in byId) {
      skipped++
      continue
    }
    val original = parents[entry.parentBackupId]
    val siblings = returns.getOrPut(original?.backupId) { mutableListOf() }
    try {
      validateExpenseReturn(entry, original, siblings)
      val linked = entry.linkTo(requireNotNull(original))
      siblings += linked
      added[entry.backupId] = linked
    } catch (_: ExpenseLedgerException) {
      conflicts++
    }
  }
  val combined = backup.entries.mapNotNull { added[it.backupId] } + entries
  val restored = ExpenseLedgerSnapshot(combined.sortedByDescending(ExpenseEntry::date), mergedSettings)
    .cleanExpenseTracking(backup.settings.tracking)
  return ExpenseRestoreResult(restored, added.size, skipped, conflicts, restored.settings != settings)
}

private fun ExpenseEntry.linkTo(original: ExpenseEntry) = copy(
  parentBackupId = original.backupId, categoryId = original.categoryId, paymentMethod = original.paymentMethod,
)

private fun validateEntry(entry: ExpenseEntry, settings: ExpenseLedgerSettings) {
  require(entry.amountCents in 1..EXPENSE_AMOUNT_MAX_CENTS && entry.date.year in 1..9999)
  require(entry.note.length <= EXPENSE_NOTE_MAX_LENGTH && entry.paymentMethod.length <= EXPENSE_PAYMENT_MAX_LENGTH)
  if (settings.allCategories().none { it.id == entry.categoryId }) throw ExpenseLedgerException("请选择有效的支出分类。")
  require((entry.parentBackupId != null) == entry.kind.isReturn)
  require(entry.sourceKey == null || entry.kind == ExpenseKind.Spending)
  if (entry.kind.accountOnly || entry.kind == ExpenseKind.Income) {
    require(entry.categoryId == OTHER_EXPENSE_CATEGORY && entry.paymentMethod.isEmpty())
  }
}
