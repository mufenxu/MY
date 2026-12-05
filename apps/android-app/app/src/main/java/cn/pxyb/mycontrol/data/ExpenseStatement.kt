package cn.pxyb.mycontrol.data

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.time.LocalDate

internal class ExpenseStatementException(message: String) : Exception(message)

internal data class ExpenseImportPreview(
  val provider: String,
  val entries: List<ExpenseEntry>,
  val duplicates: Int,
  val skipped: Int,
  val refunds: List<ExpenseStatementRefund> = emptyList(),
)

internal data class ExpenseStatementRefund(
  val id: String,
  val originalKey: String,
  val date: LocalDate,
  val amountCents: Long,
  val note: String,
  val paymentMethod: String,
)

private const val MAX_STATEMENT_BYTES = 12 * 1024 * 1024
private val statementDatePattern = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[\sT]|$)""")
private val groupedAmountPattern = Regex("""[0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{1,2})?""")
private val failedStatuses = listOf("未支付", "待支付", "支付失败", "交易失败", "交易关闭", "已关闭", "已撤销", "已取消", "交易取消", "处理中", "待收款", "待付款", "退款失败", "待退款")
private val categoryTerms = listOf(
  "Food" to listOf("餐饮", "美食", "外卖", "餐厅", "饭店", "咖啡", "奶茶"),
  "Transport" to listOf("交通", "出行", "地铁", "公交", "铁路", "车票", "打车", "停车", "加油"),
  "Shopping" to listOf("购物", "淘宝", "京东", "拼多多", "服饰"),
  "Daily" to listOf("日用", "超市", "便利店", "生活缴费", "住房", "通讯"),
  "Entertainment" to listOf("娱乐", "游戏", "电影", "演出"),
)

internal fun readPaymentStatement(input: InputStream, knownKeys: Set<String>, today: LocalDate): ExpenseImportPreview {
  val bytes = input.readExpenseBytes(MAX_STATEMENT_BYTES) { ExpenseStatementException("账单文件超过 12 MB。") }
  val sheets = if (bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
    readExpenseWorkbook(bytes)
  } else {
    listOf(ExpenseStatementSheet(readCsv(decodeStatement(bytes))))
  }
  return sheets.firstNotNullOfOrNull { sheet -> parseStatementSheet(sheet, knownKeys, today) }
    ?: throw ExpenseStatementException("无法识别账单表头。请选择微信支付或支付宝导出的 CSV、XLSX 账单。")
}

private fun decodeStatement(bytes: ByteArray): String {
  return try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
  } catch (_: CharacterCodingException) {
    try {
      charset("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
      throw ExpenseStatementException("无法读取账单文件编码。")
    }
  }
}

private fun parseStatementSheet(
  sheet: ExpenseStatementSheet,
  knownKeys: Set<String>,
  today: LocalDate,
): ExpenseImportPreview? {
  val header = sheet.rows.indexOfFirst { row ->
    val names = row.map(::columnName).toSet()
    names.any { it in timeColumns } && names.any { it in amountColumns } && names.any { it in directionColumns }
  }
  if (header < 0) return null
  val names = sheet.rows[header].map(::columnName)
  fun column(vararg options: String): Int = options.firstNotNullOfOrNull { option ->
    names.indexOf(option).takeIf { it >= 0 }
  } ?: -1
  val weChat = names.contains("交易单号")
  val order = if (weChat) column("交易单号") else column("交易订单号", "交易号")
  if (order < 0) return null
  val originalOrder = column("原交易单号", "原交易订单号", "原交易号", "原支付单号")
  val refundOrder = column("退款单号", "退款订单号", "退款交易单号", "退款交易号")
  val time = column(*timeColumns)
  val amount = column(*amountColumns)
  val direction = column(*directionColumns)
  val status = column("当前状态", "交易状态", "状态")
  val type = column("交易分类", "交易类型", "类型")
  val merchant = column("交易对方", "商户名称")
  val product = column("商品", "商品说明", "商品名称")
  val payment = column("支付方式", "收/付款方式", "付款方式", "支付渠道")
  val memo = column("备注")
  val seen = knownKeys.toMutableSet()
  val provider = if (weChat) "微信支付" else "支付宝"
  val prefix = if (weChat) "wechat" else "alipay"
  val digest = MessageDigest.getInstance("SHA-256")
  fun hash(orderNumber: String): String = digest.digest(orderNumber.toByteArray(Charsets.UTF_8))
    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
  val refunds = mutableListOf<ExpenseStatementRefund>()
  val refundIds = mutableSetOf<String>()
  var duplicates = 0
  var skipped = 0
  val expenses = buildList {
    for (row in sheet.rows.drop(header + 1)) {
      fun field(column: Int): String = row.getOrNull(column).orEmpty().trim()
      val rawDate = field(time)
      val rawDirection = field(direction)
      val rawOrder = field(order).removePrefix("'")
      val originalNumber = field(originalOrder).removePrefix("'")
      val refundNumber = field(refundOrder).removePrefix("'")
      if (rawDate.isEmpty() && rawDirection.isEmpty() && rawOrder.isEmpty() && refundNumber.isEmpty()) continue
      if (row.count(String::isNotBlank) == 1 && rawDirection.isEmpty() && rawOrder.isEmpty()) continue
      val date = statementDate(rawDate, sheet.excelEpoch)
      val rawAmount = field(amount).removePrefix("¥").removePrefix("￥").trim()
      val cents = parseExpenseCents(if (groupedAmountPattern.matches(rawAmount)) rawAmount.replace(",", "") else rawAmount)
      val statementType = field(type)
      val statementStatus = field(status)
      if (date == null || date > today || cents == null || failedStatuses.any(statementStatus::contains)) {
        skipped++
        continue
      }
      val title = listOf(field(merchant), field(product), field(memo)).filter(String::isNotBlank).distinct()
      val note = title.joinToString(" · ").take(EXPENSE_NOTE_MAX_LENGTH)
      val paymentMethod = field(payment).ifBlank { provider }.take(EXPENSE_PAYMENT_MAX_LENGTH)
      if ("退款" in statementType || refundNumber.isNotEmpty()) {
        val parentNumber = originalNumber.ifBlank { rawOrder }
        val identity = refundNumber.ifBlank { rawOrder.takeIf { it != parentNumber }.orEmpty() }
        if (rawDirection == "支出" || parentNumber.isEmpty() || identity.isEmpty() || identity == parentNumber ||
          ("成功" !in statementStatus && "到账" !in statementStatus)
        ) {
          skipped++
          continue
        }
        // A stable refund ID keeps the existing cloud and backup formats compatible.
        val id = hash("$prefix:refund:$identity").take(32)
        if (refundIds.add(id)) {
          refunds += ExpenseStatementRefund(id, "$prefix:${hash(parentNumber)}", date, cents, note, paymentMethod)
        } else duplicates++
        continue
      }
      if (rawDirection != "支出" || rawOrder.isBlank() || "退款成功" in statementStatus || "全额退款" in statementStatus) {
        skipped++
        continue
      }
      val key = "$prefix:${hash(rawOrder)}"
      if (!seen.add(key)) {
        duplicates++
        continue
      }
      val categoryText = (title + statementType).joinToString(" ")
      val category = categoryTerms.firstOrNull { (_, terms) -> terms.any(categoryText::contains) }?.first
        ?: OTHER_EXPENSE_CATEGORY
      add(
        ExpenseEntry(
          date = date, amountCents = cents, categoryId = category,
          note = note,
          paymentMethod = paymentMethod,
          sourceKey = key,
        ),
      )
    }
  }
  return ExpenseImportPreview(provider, expenses, duplicates, skipped, refunds)
}

internal fun ExpenseLedgerSnapshot.matchStatementRefunds(
  refunds: List<ExpenseStatementRefund>,
  incoming: List<ExpenseEntry> = emptyList(),
): List<Pair<ExpenseStatementRefund, ExpenseEntry>> {
  val purchases = (entries.asSequence() + incoming.asSequence())
    .filter { it.kind == ExpenseKind.Spending && it.sourceKey != null }.associateBy(ExpenseEntry::sourceKey)
  val knownIds = entries.mapTo(HashSet(), ExpenseEntry::backupId)
  val refundIds = refunds.mapTo(HashSet(), ExpenseStatementRefund::id)
  val returns = entries.filter { it.kind.isReturn }.groupBy(ExpenseEntry::parentBackupId)
  val accepted = mutableMapOf<String, Long>()
  return buildList {
    for (refund in refunds) {
      if (refund.id in knownIds) continue
      val purchase = purchases[refund.originalKey] ?: continue
      val past = returns[purchase.backupId].orEmpty()
      val returned = past.sumOf(ExpenseEntry::amountCents) + accepted.getOrDefault(refund.originalKey, 0L)
      if (refund.date < purchase.date || refund.amountCents > purchase.amountCents - returned ||
        past.any { it.backupId !in refundIds && it.kind == ExpenseKind.Refund &&
          it.date == refund.date && it.amountCents == refund.amountCents }
      ) continue
      add(refund to purchase)
      accepted[refund.originalKey] = accepted.getOrDefault(refund.originalKey, 0L) + refund.amountCents
    }
  }
}

private val timeColumns = arrayOf("交易时间", "付款时间", "交易创建时间", "创建时间")
private val amountColumns = arrayOf("金额(元)", "金额", "交易金额(元)", "交易金额")
private val directionColumns = arrayOf("收/支", "收支", "收支类型")

private fun columnName(value: String): String =
  value.filterNot { it.isWhitespace() || it == '\uFEFF' }.replace('（', '(').replace('）', ')').replace('／', '/')

private fun statementDate(value: String, excelEpoch: LocalDate?): LocalDate? {
  val match = statementDatePattern.find(value)
  if (match != null) {
    val (_, year, month, day) = match.groupValues
    return parseExpenseDate(year + "-" + month.padStart(2, '0') + "-" + day.padStart(2, '0'))
  }
  val serial = value.toBigDecimalOrNull()?.toLong()
  return if (excelEpoch != null && serial != null && serial in 1..2_950_000) excelEpoch.plusDays(serial) else null
}

private fun readCsv(text: String): List<List<String>> {
  val rows = mutableListOf<List<String>>()
  val row = mutableListOf<String>()
  val field = StringBuilder()
  var quoted = false
  var index = 0
  while (index < text.length) {
    val char = text[index++]
    when {
      char == '"' && quoted && text.getOrNull(index) == '"' -> {
        field.append('"')
        index++
      }
      char == '"' && (quoted || field.isEmpty()) -> quoted = !quoted
      quoted -> field.append(char)
      char == ',' -> {
        row.add(field.toString())
        field.clear()
      }
      char == '\r' || char == '\n' -> {
        row.add(field.toString())
        rows.add(row.toList())
        row.clear()
        field.clear()
        if (char == '\r' && text.getOrNull(index) == '\n') index++
      }
      else -> field.append(char)
    }
  }
  if (quoted) throw ExpenseStatementException("账单的引号字段不完整。")
  if (row.isNotEmpty() || field.isNotEmpty()) rows.add(row + field.toString())
  return rows
}
