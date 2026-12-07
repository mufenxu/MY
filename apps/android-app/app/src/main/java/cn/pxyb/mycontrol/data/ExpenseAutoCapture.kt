package cn.pxyb.mycontrol.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal const val EXPENSE_CAPTURE_MAX_PENDING = 30
internal const val EXPENSE_CAPTURE_DEDUP_WINDOW_MS = 120_000L

internal data class ExpenseAutoCaptureConfig(
  val enabled: Boolean = false,
  val wechatEnabled: Boolean = true,
  val alipayEnabled: Boolean = true,
  val bankSmsEnabled: Boolean = true,
)

internal data class ExpenseCaptureCandidate(
  val id: String,
  val sourcePackage: String,
  val sourceLabel: String,
  val amountCents: Long,
  val kind: ExpenseKind,
  val categoryId: String,
  val note: String,
  val paymentMethod: String,
  val date: LocalDate,
  val capturedAtMillis: Long,
  val fingerprint: String,
) {
  fun toExpenseDraft(defaultAccountId: String?): ExpenseDraft = ExpenseDraft(
    amount = formatExpenseAmount(amountCents),
    date = date.toString(),
    categoryId = categoryId,
    note = note,
    legacyPaymentMethod = paymentMethod,
    kind = kind,
    sourceKey = "capture:$id",
    accountId = defaultAccountId,
    recordId = newExpenseId(),
  )

  fun toExpenseEntry(defaultAccountId: String?): ExpenseEntry = ExpenseEntry(
    date = date,
    amountCents = amountCents,
    categoryId = categoryId,
    note = note.take(EXPENSE_NOTE_MAX_LENGTH),
    backupId = newExpenseId(),
    paymentMethod = paymentMethod.take(EXPENSE_PAYMENT_MAX_LENGTH),
    kind = kind,
    sourceKey = "capture:$id",
    accountId = defaultAccountId,
  )
}

internal enum class PaymentNotificationSource(val label: String) {
  WeChat("微信支付"),
  Alipay("支付宝"),
  BankSms("银行/短信"),
}

private val weChatPackages = setOf("com.tencent.mm")
private val alipayPackages = setOf("com.eg.android.AlipayGphone")
private val smsAndBankPackages = setOf(
  "com.android.mms",
  "com.google.android.apps.messaging",
  "com.xiaomi.mms",
  "com.huawei.message",
  "com.hihonor.mms",
  "com.coloros.mms",
  "com.oplus.mms",
  "com.vivo.message",
  "com.samsung.android.messaging",
  "com.meizu.mms",
  "com.icbc",
  "com.chinamworld.main",
  "com.android.bankabc",
  "com.chinamworld.bocmbci",
  "cmb.pb",
  "com.bankcomm.Bankcomm",
  "com.yitong.mbank.psbc",
  "com.pingan.paces.ccms",
  "com.spdbccc.app",
  "com.ecitic.bank.mobile",
  "com.cib.cibmb",
  "com.cebbank.mobile.cemb",
  "com.unionpay",
)

private val noiseKeywords = listOf(
  "验证码", "校验码", "动态码", "登录确认", "登录提醒", "异地登录", "安全提醒",
  "密码", "已绑定", "解绑", "还款提醒", "账单已出", "账单日", "到期还款",
  "余额不足", "扣款失败", "支付失败", "交易失败", "已取消", "交易关闭",
  "免密开通", "开通成功", "额度调整", "提额", "优惠券", "立减金", "红包待领取",
  "广告", "推广", "签到", "抽奖", "邀请好友",
)

private val weChatPaymentContextKeywords = listOf(
  "微信支付", "微信收款", "收款助手", "零钱通", "微粒贷", "赞赏码",
  "付款成功", "支付成功", "扣款成功", "已支付", "退款通知", "退款到账", "收款到账",
)

private val alipayPaymentContextKeywords = listOf(
  "支付宝", "交易提醒", "付款成功", "支付成功", "扣款成功", "动账通知",
  "花呗", "余额宝", "退款", "收款", "转账", "支出", "消费",
)

private val bankSmsContextKeywords = listOf(
  "银行", "信用卡", "储蓄卡", "借记卡", "云闪付", "银联", "尾号", "账户", "卡号",
)

private val refundKeywords = listOf("退款", "退回", "退费", "原路退", "退单")
private val incomeKeywords = listOf(
  "收款", "入账", "到账", "转入", "收到转账", "工资", "奖金", "存入", "收支", "收进",
)
private val spendingKeywords = listOf(
  "付款", "支付", "消费", "支出", "扣款", "扣费", "扣收", "扣划", "转出",
  "刷卡", "快捷支付", "网上支付", "二维码付款", "免密支付", "自动扣费", "代扣",
)

private val amountPatterns = listOf(
  Regex("""[¥￥]\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)"""),
  Regex("""(?:人民币|RMB|CNY)\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
  Regex("""(?:支出|消费|付款|支付|扣款|扣费|扣收|退款|退回|收款|入账|到账|转出|转入|金额)[：:\s为]*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\s*元?"""),
  Regex("""([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\s*元"""),
)

private val merchantPatterns = listOf(
  Regex("""(?:向|给|在)\s*([^，,。；;：\s¥￥(（]{2,24}?)\s*(?:付款|支付|消费|转账|扣款)"""),
  Regex("""(?:付款给|支付给|商户[：:]|交易对方[：:]|收款方[：:]|消费商户[：:])\s*([^，,。；;¥￥\n]{2,28})"""),
  Regex("""(?:来自|收到)\s*([^，,。；;：\s¥￥]{2,24}?)\s*(?:的)?(?:退款|转账|收款)"""),
)

private val bankNamePattern = Regex("""【([^】]{2,12})】""")

private val captureCategoryTerms = listOf(
  "Food" to listOf(
    "餐饮", "美食", "外卖", "餐厅", "饭店", "食堂", "快餐", "咖啡", "奶茶", "烧烤", "火锅",
    "面馆", "面包", "烘焙", "甜品", "美团外卖", "饿了么", "瑞幸", "星巴克", "麦当劳", "肯德基",
    "霸王茶姬", "蜜雪冰城", "喜茶", "奈雪", "库迪", "茶百道", "古茗", "必胜客", "汉堡王", "海底捞",
  ),
  "Transport" to listOf(
    "交通", "出行", "地铁", "公交", "铁路", "12306", "高铁", "火车", "机票", "航空", "打车",
    "滴滴", "高德", "曹操", "T3", "哈啰", "青桔", "美团单车", "停车", "高速", "ETC", "加油",
    "中石化", "中石油", "充电桩",
  ),
  "Shopping" to listOf(
    "购物", "淘宝", "天猫", "京东", "拼多多", "抖音电商", "得物", "唯品会", "亚马逊", "Apple",
    "小米商城", "华为商城", "服饰", "鞋", "数码", "家电", "百货", "山姆", "盒马", "名创优品",
  ),
  "Daily" to listOf(
    "日用", "超市", "便利店", "全家", "罗森", "7-11", "美宜佳", "屈臣氏", "生活缴费",
    "水费", "电费", "燃气", "物业", "话费", "联通", "移动", "电信", "宽带", "快递", "顺丰", "菜鸟",
  ),
  "Entertainment" to listOf(
    "娱乐", "游戏", "Steam", "腾讯游戏", "网易游戏", "米哈游", "电影", "影城", "猫眼", "淘票票",
    "演出", "大麦", "KTV", "会员", "网易云", "QQ音乐", "哔哩哔哩", "B站", "爱奇艺", "腾讯视频", "优酷",
  ),
  HEALTH_EXPENSE_CATEGORY to listOf("医院", "药房", "药店", "诊所", "体检", "挂号", "医疗", "医保"),
  EDUCATION_EXPENSE_CATEGORY to listOf("书店", "图书", "课程", "培训", "考试", "报名费", "学费", "健身"),
)

internal fun classifyPaymentSource(packageName: String): PaymentNotificationSource? = when (packageName) {
  in weChatPackages -> PaymentNotificationSource.WeChat
  in alipayPackages -> PaymentNotificationSource.Alipay
  in smsAndBankPackages -> PaymentNotificationSource.BankSms
  else -> null
}

internal fun parsePaymentNotification(
  packageName: String,
  title: String?,
  text: String?,
  subText: String? = null,
  config: ExpenseAutoCaptureConfig = ExpenseAutoCaptureConfig(enabled = true),
  nowMillis: Long = System.currentTimeMillis(),
  zoneId: ZoneId = ZoneId.systemDefault(),
): ExpenseCaptureCandidate? {
  if (!config.enabled) return null
  val source = classifyPaymentSource(packageName) ?: return null
  val sourceAllowed = when (source) {
    PaymentNotificationSource.WeChat -> config.wechatEnabled
    PaymentNotificationSource.Alipay -> config.alipayEnabled
    PaymentNotificationSource.BankSms -> config.bankSmsEnabled
  }
  if (!sourceAllowed) return null

  val cleanTitle = title.orEmpty().trim()
  val cleanText = text.orEmpty().trim()
  val cleanSub = subText.orEmpty().trim()
  val combined = listOf(cleanTitle, cleanText, cleanSub).filter(String::isNotEmpty).joinToString(" ")
  if (combined.length < 4) return null
  if (noiseKeywords.any(combined::contains)) return null

  when (source) {
    PaymentNotificationSource.WeChat -> {
      val hasContext = weChatPaymentContextKeywords.any(cleanTitle::contains) ||
        weChatPaymentContextKeywords.any(cleanText::contains)
      if (!hasContext) return null
    }
    PaymentNotificationSource.Alipay -> {
      val hasContext = alipayPaymentContextKeywords.any(combined::contains)
      if (!hasContext) return null
    }
    PaymentNotificationSource.BankSms -> {
      val hasContext = bankSmsContextKeywords.any(combined::contains)
      if (!hasContext) return null
    }
  }

  val kind = detectExpenseKind(combined) ?: return null
  val amountCents = extractAmountCents(combined) ?: return null
  val merchant = extractMerchant(cleanTitle, cleanText, source)
  val categoryId = inferCaptureCategory(combined, kind)
  val paymentMethod = buildPaymentMethod(source, cleanTitle, cleanText)
  val note = buildCaptureNote(merchant, source, kind)
  val date = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
  val fingerprint = "${source.name}:${kind.name}:$amountCents:${merchant.lowercase()}"

  return ExpenseCaptureCandidate(
    id = newExpenseId(),
    sourcePackage = packageName,
    sourceLabel = source.label,
    amountCents = amountCents,
    kind = kind,
    categoryId = categoryId,
    note = note,
    paymentMethod = paymentMethod,
    date = date,
    capturedAtMillis = nowMillis,
    fingerprint = fingerprint,
  )
}

internal fun sampleExpenseCaptureCandidate(
  nowMillis: Long = System.currentTimeMillis(),
  zoneId: ZoneId = ZoneId.systemDefault(),
): ExpenseCaptureCandidate = ExpenseCaptureCandidate(
  id = newExpenseId(),
  sourcePackage = "com.tencent.mm",
  sourceLabel = PaymentNotificationSource.WeChat.label,
  amountCents = 1850L,
  kind = ExpenseKind.Spending,
  categoryId = "Food",
  note = "瑞幸咖啡（模拟测试）",
  paymentMethod = "微信支付",
  date = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate(),
  capturedAtMillis = nowMillis,
  fingerprint = "sample:$nowMillis",
)

private fun detectExpenseKind(text: String): ExpenseKind? = when {
  refundKeywords.any(text::contains) -> ExpenseKind.Refund
  spendingKeywords.any(text::contains) -> ExpenseKind.Spending
  incomeKeywords.any(text::contains) -> ExpenseKind.Income
  else -> null
}

private fun extractAmountCents(text: String): Long? {
  // 过滤掉“余额xxx元”干扰：优先匹配余额前的交易主体段落
  val primarySegment = text.substringBefore("余额").ifBlank { text }
  for (segment in listOf(primarySegment, text).distinct()) {
    for (pattern in amountPatterns) {
      val raw = pattern.find(segment)?.groupValues?.getOrNull(1) ?: continue
      val cents = parseExpenseCents(raw.replace(",", ""))
      if (cents != null && cents > 0L) return cents
    }
  }
  return null
}

private fun extractMerchant(title: String, text: String, source: PaymentNotificationSource): String {
  for (pattern in merchantPatterns) {
    val matched = pattern.find(text)?.groupValues?.getOrNull(1)?.trim()
      ?.trimEnd('(', '（', '[', '【', ':', '：', '-', '·')
      ?.takeIf { it.length >= 2 && it !in genericMerchantWords }
    if (matched != null) return matched
  }
  if (source == PaymentNotificationSource.BankSms) {
    val bank = bankNamePattern.find(title)?.groupValues?.getOrNull(1)
      ?: bankNamePattern.find(text)?.groupValues?.getOrNull(1)
    if (!bank.isNullOrBlank()) return bank
  }
  if (title.isNotBlank() && title !in genericTitles) {
    return title.take(24)
  }
  return ""
}

private val genericMerchantWords = setOf(
  "商家", "商户", "个人", "对方", "朋友", "账户", "钱包", "零钱", "花呗", "余额宝", "信用卡", "储蓄卡",
)

private val genericTitles = setOf(
  "微信支付", "微信支付凭证", "微信收款助手", "支付宝", "交易提醒", "动账通知", "支付成功", "付款成功", "信息", "短信",
)

private fun inferCaptureCategory(text: String, kind: ExpenseKind): String {
  if (kind == ExpenseKind.Income) return OTHER_EXPENSE_CATEGORY
  return captureCategoryTerms.firstOrNull { (_, terms) ->
    terms.any { term -> text.contains(term, ignoreCase = true) }
  }?.first ?: OTHER_EXPENSE_CATEGORY
}

private fun buildPaymentMethod(source: PaymentNotificationSource, title: String, text: String): String {
  val full = "$title $text"
  return when (source) {
    PaymentNotificationSource.WeChat -> when {
      "零钱通" in full -> "微信零钱通"
      "零钱" in full -> "微信零钱"
      else -> "微信支付"
    }
    PaymentNotificationSource.Alipay -> when {
      "花呗" in full -> "花呗"
      "余额宝" in full -> "余额宝"
      else -> "支付宝"
    }
    PaymentNotificationSource.BankSms -> {
      bankNamePattern.find(full)?.groupValues?.getOrNull(1)?.take(EXPENSE_PAYMENT_MAX_LENGTH)
        ?: "银行通知"
    }
  }
}

private fun buildCaptureNote(merchant: String, source: PaymentNotificationSource, kind: ExpenseKind): String {
  val base = when {
    merchant.isNotBlank() -> merchant
    kind == ExpenseKind.Refund -> "${source.label}退款"
    kind == ExpenseKind.Income -> "${source.label}收款"
    else -> "${source.label}消费"
  }
  return base.take(EXPENSE_NOTE_MAX_LENGTH)
}
