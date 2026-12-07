package cn.pxyb.mycontrol.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExpenseAutoCaptureTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val fixedTime = Instant.parse("2026-12-07T04:30:00Z").toEpochMilli()

    @Test
    fun `parses WeChat payment notification with merchant and category`() {
        val candidate = parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            text = "已向瑞幸咖啡付款¥18.50，使用零钱支付",
            nowMillis = fixedTime,
            zoneId = zone,
        )
        assertNotNull(candidate)
        assertEquals(1850L, candidate!!.amountCents)
        assertEquals(ExpenseKind.Spending, candidate.kind)
        assertEquals("Food", candidate.categoryId)
        assertEquals("瑞幸咖啡", candidate.note)
        assertEquals("微信零钱", candidate.paymentMethod)
        assertEquals(LocalDate.of(2026, 12, 7), candidate.date)
    }

    @Test
    fun `ignores ordinary WeChat chat mentioning money`() {
        val candidate = parsePaymentNotification(
            packageName = "com.tencent.mm",
            title = "张三",
            text = "我刚花了50元买水果",
            nowMillis = fixedTime,
            zoneId = zone,
        )
        assertNull(candidate)
    }

    @Test
    fun `parses Alipay Huabei spending notification`() {
        val candidate = parsePaymentNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "交易提醒",
            text = "你已成功向滴滴出行付款23.40元，支付方式：花呗",
            nowMillis = fixedTime,
            zoneId = zone,
        )
        assertNotNull(candidate)
        assertEquals(2340L, candidate!!.amountCents)
        assertEquals(ExpenseKind.Spending, candidate.kind)
        assertEquals("Transport", candidate.categoryId)
        assertEquals("滴滴出行", candidate.note)
        assertEquals("花呗", candidate.paymentMethod)
    }

    @Test
    fun `parses Alipay refund notification as Refund`() {
        val candidate = parsePaymentNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "退款通知",
            text = "收到来自淘宝平台的退款¥129.90，已退回原支付渠道",
            nowMillis = fixedTime,
            zoneId = zone,
        )
        assertNotNull(candidate)
        assertEquals(12990L, candidate!!.amountCents)
        assertEquals(ExpenseKind.Refund, candidate.kind)
        assertEquals("Shopping", candidate.categoryId)
    }

    @Test
    fun `parses bank SMS with comma amount and ignores trailing balance`() {
        val candidate = parsePaymentNotification(
            packageName = "com.android.mms",
            title = "95555",
            text = "【招商银行】您尾号1234的储蓄卡12月07日快捷支付支出人民币1,280.50元，余额9,500.00元。",
            nowMillis = fixedTime,
            zoneId = zone,
        )
        assertNotNull(candidate)
        assertEquals(128050L, candidate!!.amountCents)
        assertEquals(ExpenseKind.Spending, candidate.kind)
        assertEquals("招商银行", candidate.paymentMethod)
    }

    @Test
    fun `ignores bank verification code and failed payment noise`() {
        assertNull(
            parsePaymentNotification(
                packageName = "com.android.mms",
                title = "95555",
                text = "【招商银行】验证码 654321，您正在向商户支付人民币100.00元，切勿泄露。",
                nowMillis = fixedTime,
                zoneId = zone,
            ),
        )
        assertNull(
            parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "微信支付",
                text = "扣款失败：账户余额不足，本次未扣款¥30.00",
                nowMillis = fixedTime,
                zoneId = zone,
            ),
        )
    }

    @Test
    fun `respects source toggle and master switch`() {
        val disabled = ExpenseAutoCaptureConfig(enabled = false)
        assertNull(
            parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "微信支付",
                text = "已支付¥12.00",
                config = disabled,
                nowMillis = fixedTime,
                zoneId = zone,
            ),
        )
        val wechatOff = ExpenseAutoCaptureConfig(enabled = true, wechatEnabled = false)
        assertNull(
            parsePaymentNotification(
                packageName = "com.tencent.mm",
                title = "微信支付",
                text = "已支付¥12.00",
                config = wechatOff,
                nowMillis = fixedTime,
                zoneId = zone,
            ),
        )
    }
}
