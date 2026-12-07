package cn.pxyb.mycontrol.data

import java.time.LocalDate
import java.time.YearMonth

internal data class ExpenseDailyReminderConfig(
  val enabled: Boolean = false,
  val hour: Int = 21,
  val minute: Int = 0,
) {
  val formattedTime: String get() = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}

internal data class QuickExpenseParseResult(
  val amountCents: Long,
  val kind: ExpenseKind,
  val categoryId: String?,
  val accountId: String?,
  val date: LocalDate,
  val note: String,
)

private val quickAmountPattern = Regex("""(?<!\d)([+−\-]?)\s*[¥￥]?\s*(\d{1,7}(?:\.\d{1,2})?)\s*元?(?!\d)""")
private val quickMonthDayPattern = Regex("""(\d{1,2})[月/\-.](\d{1,2})日?""")
private val incomeKeywords = listOf("工资", "薪资", "收入", "入账", "奖学金", "津贴", "补助", "兼职", "分红", "收款", "红包收入", "生活费")

// 常见日常消费词到内置分类/子分类 ID 的映射，优先匹配子分类，若被停用则回退到一级分类。
private val categoryKeywordHints: List<Pair<List<String>, String>> = listOf(
  listOf("早餐", "早饭", "豆浆", "包子", "油条") to DefaultExpenseSubcategory.Breakfast.id,
  listOf("午餐", "午饭", "中饭", "食堂") to DefaultExpenseSubcategory.Lunch.id,
  listOf("晚餐", "晚饭", "聚餐", "火锅", "烧烤") to DefaultExpenseSubcategory.Dinner.id,
  listOf("夜宵", "宵夜") to DefaultExpenseSubcategory.LateNightMeal.id,
  listOf("零食", "薯片", "面包", "蛋糕") to DefaultExpenseSubcategory.Snacks.id,
  listOf("奶茶", "咖啡", "瑞幸", "星巴克", "饮料", "可乐", "喜茶", "霸王茶姬") to DefaultExpenseSubcategory.Drinks.id,
  listOf("外卖", "吃饭", "餐饮", "饭") to "Food",
  listOf("地铁", "公交", "通勤") to DefaultExpenseSubcategory.PublicTransit.id,
  listOf("打车", "滴滴", "出租", "网约车") to DefaultExpenseSubcategory.Taxi.id,
  listOf("高铁", "火车", "动车") to DefaultExpenseSubcategory.HighSpeedRail.id,
  listOf("机票", "飞机") to DefaultExpenseSubcategory.Flights.id,
  listOf("加油") to DefaultExpenseSubcategory.Fuel.id,
  listOf("停车") to DefaultExpenseSubcategory.Parking.id,
  listOf("网购", "淘宝", "京东", "拼多多") to DefaultExpenseSubcategory.OnlineShopping.id,
  listOf("超市", "盒马", "便利店", "买菜") to DefaultExpenseSubcategory.Supermarket.id,
  listOf("水果", "蔬菜") to DefaultExpenseSubcategory.Produce.id,
  listOf("衣服", "裤子", "鞋", "外套") to DefaultExpenseSubcategory.Clothing.id,
  listOf("数码", "键盘", "鼠标", "耳机", "充电器") to DefaultExpenseSubcategory.Electronics.id,
  listOf("电影", "影院", "演出") to DefaultExpenseSubcategory.MoviesAndShows.id,
  listOf("游戏", "Steam", "充值") to DefaultExpenseSubcategory.Games.id,
  listOf("会员", "订阅", "VIP") to DefaultExpenseSubcategory.Subscriptions.id,
  listOf("房租", "租房") to DefaultExpenseSubcategory.RentAndMortgage.id,
  listOf("水费", "电费", "水电", "燃气") to DefaultExpenseSubcategory.Utilities.id,
  listOf("话费", "宽带", "流量") to DefaultExpenseSubcategory.InternetAndPhone.id,
  listOf("快递", "寄件") to DefaultExpenseSubcategory.ParcelDelivery.id,
  listOf("医院", "挂号", "体检") to DefaultExpenseSubcategory.Hospital.id,
  listOf("买药", "药店", "感冒药") to DefaultExpenseSubcategory.Medicine.id,
  listOf("课程", "教材", "买书", "书") to DefaultExpenseSubcategory.Courses.id,
  listOf("健身", "游泳", "球馆") to DefaultExpenseSubcategory.Fitness.id,
  listOf("红包", "份子钱") to DefaultExpenseSubcategory.CashGifts.id,
  listOf("礼物", "送礼") to DefaultExpenseSubcategory.Gifts.id,
)

internal fun parseQuickExpenseText(
  raw: String,
  categories: List<ExpenseCategory>,
  accounts: List<ExpenseAccount>,
  today: LocalDate,
): QuickExpenseParseResult? {
  val trimmed = raw.trim()
  if (trimmed.isEmpty()) return null

  var working = trimmed
  var resolvedDate = today

  // 1. 解析相对日期与 M月D日
  when {
    "前天" in working -> {
      resolvedDate = today.minusDays(2)
      working = working.replace("前天", " ")
    }
    "昨天" in working -> {
      resolvedDate = today.minusDays(1)
      working = working.replace("昨天", " ")
    }
    "今天" in working -> {
      resolvedDate = today
      working = working.replace("今天", " ")
    }
    else -> {
      quickMonthDayPattern.find(working)?.let { match ->
        val m = match.groupValues[1].toIntOrNull()
        val d = match.groupValues[2].toIntOrNull()
        if (m != null && d != null && m in 1..12) {
          val candidate = runCatching { LocalDate.of(today.year, m, d) }.getOrNull()
            ?.let { if (it.isAfter(today)) runCatching { it.minusYears(1) }.getOrNull() else it }
          if (candidate != null && !candidate.isAfter(today)) {
            resolvedDate = candidate
            working = working.removeRange(match.range)
          }
        }
      }
    }
  }

  // 2. 提取金额（优先取最后一个或唯一一个金额，避免把日期数字误认）
  val amountMatch = quickAmountPattern.findAll(working).lastOrNull() ?: return null
  val sign = amountMatch.groupValues[1]
  val numberText = amountMatch.groupValues[2]
  val amountCents = parseExpenseCents(numberText) ?: return null
  working = working.removeRange(amountMatch.range).trim()

  // 3. 判断收支类型
  val activeAccounts = accounts.filterNot(ExpenseAccount::archived)
  val isIncomeHint = sign == "+" || incomeKeywords.any { it in trimmed }
  val kind = if (isIncomeHint && activeAccounts.isNotEmpty()) ExpenseKind.Income else ExpenseKind.Spending

  // 4. 匹配资金账户（优先精确名称，再匹配常见简称）
  val matchedAccount = activeAccounts
    .sortedByDescending { it.name.length }
    .firstOrNull { account ->
      account.name.isNotBlank() && working.contains(account.name, ignoreCase = true)
    } ?: activeAccounts.firstOrNull { account ->
      val aliases = accountAliases(account)
      aliases.any { alias -> working.contains(alias, ignoreCase = true) }
    }
  if (matchedAccount != null) {
    if (working.contains(matchedAccount.name, ignoreCase = true)) {
      working = working.replace(matchedAccount.name, " ", ignoreCase = true)
    } else {
      accountAliases(matchedAccount).firstOrNull { working.contains(it, ignoreCase = true) }?.let { alias ->
        working = working.replace(alias, " ", ignoreCase = true)
      }
    }
  }

  // 5. 匹配分类（仅支出需要；优先直接命中分类名，再走常见词典）
  val selectableCategories = categories.selectableExpenseCategories()
  val categoryId = if (kind == ExpenseKind.Spending) {
    selectableCategories
      .sortedByDescending { it.label.length }
      .firstOrNull { it.label.isNotBlank() && trimmed.contains(it.label, ignoreCase = true) }
      ?.id
      ?: categoryKeywordHints.firstOrNull { (keywords, _) ->
        keywords.any { trimmed.contains(it, ignoreCase = true) }
      }?.second?.let { hintId ->
        selectableCategories.firstOrNull { it.id == hintId }?.id
          ?: DefaultExpenseSubcategory.fromId(hintId)?.parentId?.let { parentId ->
            selectableCategories.firstOrNull { it.id == parentId }?.id
          }
      }
  } else {
    OTHER_EXPENSE_CATEGORY
  }

  // 6. 清理剩余文本作为备注
  val note = working
    .replace(Regex("""[\s,，;；]+"""), " ")
    .trim()
    .take(EXPENSE_NOTE_MAX_LENGTH)

  return QuickExpenseParseResult(
    amountCents = amountCents,
    kind = kind,
    categoryId = categoryId,
    accountId = matchedAccount?.id,
    date = resolvedDate,
    note = note,
  )
}

private fun accountAliases(account: ExpenseAccount): List<String> {
  val name = account.name
  return buildList {
    if ("微信" in name) add("微信")
    if ("支付宝" in name) add("支付宝")
    if ("校园" in name) add("校园卡")
    if ("招商" in name || "招行" in name) { add("招行"); add("招商") }
    if ("工商" in name || "工行" in name) { add("工行"); add("工商") }
    if ("建设" in name || "建行" in name) { add("建行"); add("建设") }
    if ("农业" in name || "农行" in name) { add("农行"); add("农业") }
    if ("现金" in name || account.type == ExpenseAccountType.Cash) add("现金")
    if (account.type == ExpenseAccountType.CreditCard) add("信用卡")
  }.distinct()
}

internal data class ExpenseYearlyMonth(
  val month: YearMonth,
  val netExpenseCents: Long,
  val incomeCents: Long,
  val entryCount: Int,
)

internal data class ExpenseYearlyCategoryTotal(
  val categoryId: String,
  val netCents: Long,
)

internal data class ExpenseYearlySummary(
  val year: Int,
  val totalNetExpenseCents: Long,
  val totalGrossExpenseCents: Long,
  val totalIncomeCents: Long,
  val months: List<ExpenseYearlyMonth>,
  val topCategories: List<ExpenseYearlyCategoryTotal>,
) {
  val balanceCents: Long get() = totalIncomeCents - totalNetExpenseCents
  val activeMonthCount: Int get() = months.count { it.entryCount > 0 }
  val peakExpenseMonth: ExpenseYearlyMonth? get() = months.filter { it.netExpenseCents > 0 }.maxByOrNull { it.netExpenseCents }
  val monthlyAverageCents: Long get() = if (activeMonthCount == 0) 0L else totalNetExpenseCents / activeMonthCount
}

internal fun availableExpenseYears(entries: List<ExpenseEntry>, today: LocalDate): List<Int> =
  buildSet {
    add(today.year)
    entries.filterNot { it.kind.accountOnly }.forEach { add(it.date.year) }
  }.sortedDescending()

internal fun expenseYearlySummary(
  entries: List<ExpenseEntry>,
  categories: List<ExpenseCategory>,
  year: Int,
): ExpenseYearlySummary {
  val yearEntries = entries.filter { !it.kind.accountOnly && it.date.year == year }
  val byMonth = yearEntries.groupBy { YearMonth.from(it.date) }
  val months = (1..12).map { m ->
    val ym = YearMonth.of(year, m)
    val list = byMonth[ym].orEmpty()
    ExpenseYearlyMonth(
      month = ym,
      netExpenseCents = list.sumOf(ExpenseEntry::netCents),
      incomeCents = list.filter { it.kind == ExpenseKind.Income }.sumOf(ExpenseEntry::amountCents),
      entryCount = list.size,
    )
  }

  val parentById = categories.associate { it.id to (it.parentId ?: it.id) }
  val categoryTotals = LinkedHashMap<String, Long>()
  var gross = 0L
  yearEntries.forEach { entry ->
    if (entry.kind == ExpenseKind.Spending) gross += entry.amountCents
    if (entry.kind == ExpenseKind.Spending || entry.kind.isReturn) {
      val rootId = parentById[entry.categoryId] ?: entry.categoryId
      categoryTotals[rootId] = (categoryTotals[rootId] ?: 0L) + entry.netCents
    }
  }

  val topCategories = categoryTotals.entries
    .filter { it.value > 0L }
    .sortedByDescending { it.value }
    .take(5)
    .map { ExpenseYearlyCategoryTotal(it.key, it.value) }

  return ExpenseYearlySummary(
    year = year,
    totalNetExpenseCents = months.sumOf(ExpenseYearlyMonth::netExpenseCents),
    totalGrossExpenseCents = gross,
    totalIncomeCents = months.sumOf(ExpenseYearlyMonth::incomeCents),
    months = months,
    topCategories = topCategories,
  )
}
