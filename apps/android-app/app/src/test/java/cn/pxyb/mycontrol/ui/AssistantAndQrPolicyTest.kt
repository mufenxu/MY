package cn.pxyb.mycontrol.ui

import cn.pxyb.mycontrol.data.ApiException
import cn.pxyb.mycontrol.ui.feature.assistant.mapAssistantError
import cn.pxyb.mycontrol.ui.feature.auth.parseWaterValveSeqNo
import cn.pxyb.mycontrol.ui.feature.auth.qrErrorMessage
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantAndQrPolicyTest {

    @Test
    fun `mapAssistantError maps known codes and network failures cleanly`() {
        assertEquals(
            "AI 助手请求过于频繁，请稍后再试。",
            mapAssistantError(ApiException("rate limited", 429, "AI_RATE_LIMITED")),
        )
        assertEquals(
            "AI 助手服务未配置，请联系管理员。",
            mapAssistantError(ApiException("missing key", 503, "AI_NOT_CONFIGURED")),
        )
        assertEquals(
            "登录会话已失效，请重新登录。",
            mapAssistantError(ApiException("expired", 401, "PLATFORM_SESSION_REQUIRED")),
        )
        assertEquals(
            "连接超时",
            mapAssistantError(IOException("连接超时")),
        )
    }

    @Test
    fun `qrErrorMessage maps known qr error codes`() {
        assertEquals(
            "二维码已过期或已被使用，请在网页刷新后重试。",
            qrErrorMessage(ApiException("expired", 410, "QR_LOGIN_EXPIRED")),
        )
        assertEquals(
            "超级管理员需先在账号安全设置中绑定 Passkey。",
            qrErrorMessage(ApiException("passkey required", 403, "QR_PASSKEY_REQUIRED")),
        )
        assertEquals(
            "Passkey 验证失败，未批准网页登录。",
            qrErrorMessage(ApiException("invalid", 401, "QR_PASSKEY_INVALID")),
        )
    }

    @Test
    fun `parseWaterValveSeqNo extracts 12-char codes from plain and underscore formats`() {
        assertEquals("AB12CD34EF56", parseWaterValveSeqNo("  AB12CD34EF56  "))
        assertEquals("123456789012", parseWaterValveSeqNo("prefix_mid_123456789012_extra"))
        assertNull(parseWaterValveSeqNo("short"))
        assertNull(parseWaterValveSeqNo("   "))
    }
}
