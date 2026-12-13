package cn.pxyb.mycontrol.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class PlatformRequestPolicyTest {
    @Test
    fun deviceProofSignaturesInteroperateWithJdkP1363Verifier() {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        repeat(32) { index ->
            val message = "device-bound-request-$index".toByteArray(Charsets.UTF_8)
            val der = Signature.getInstance("SHA256withECDSA").run {
                initSign(keys.private)
                update(message)
                sign()
            }
            val jose = ecdsaDerToJose(der)
            assertEquals(64, jose.size)
            assertTrue(Signature.getInstance("SHA256withECDSAinP1363Format").run {
                initVerify(keys.public)
                update(message)
                verify(jose)
            })
        }
        assertTrue(runCatching { ecdsaDerToJose(byteArrayOf(0x30, 0x00)) }.isFailure)
    }

    @Test
    fun campusTimetableUsesManagedPlatformSsoPath() {
        assertEquals("/apps/campus/api/academic/timetable", CAMPUS_TIMETABLE_PATH)
    }

    @Test
    fun upstreamUnauthorizedDoesNotInvalidatePlatformSession() {
        assertFalse(shouldInvalidatePlatformSession(401, "HTTP_ERROR"))
        assertFalse(shouldInvalidatePlatformSession(401, "PLATFORM_SSO_ACCOUNT_NOT_MAPPED"))
    }

    @Test
    fun platformSessionFailuresInvalidatePlatformSession() {
        assertTrue(shouldInvalidatePlatformSession(401, "UNAUTHORIZED"))
        assertTrue(shouldInvalidatePlatformSession(401, "PLATFORM_SESSION_REQUIRED"))
        assertTrue(shouldInvalidatePlatformSession(401, "ACCOUNT_DISABLED"))
    }

    @Test
    fun transientRefreshFailuresKeepTheSession() {
        assertFalse(refreshFailureEndsSession(java.io.IOException("网络连接失败，请检查网络后重试。")))
        assertFalse(refreshFailureEndsSession(java.net.SocketTimeoutException("timeout")))
        assertFalse(refreshFailureEndsSession(kotlinx.coroutines.CancellationException("页面已离开")))
        // 发版时网关重启、限流、设备时钟偏差：服务端都没有判定会话失效。
        assertFalse(refreshFailureEndsSession(ApiException("请求失败（HTTP 502）", 502, "HTTP_ERROR")))
        assertFalse(refreshFailureEndsSession(ApiException("扫码确认请求过于频繁，请稍后再试。", 429, "QR_LOGIN_RATE_LIMITED")))
        assertFalse(refreshFailureEndsSession(ApiException("设备时间与服务器不一致，或请求证明已过期。", 403, "DEVICE_PROOF_EXPIRED")))
    }

    @Test
    fun definitiveRefreshFailuresEndTheSession() {
        assertTrue(refreshFailureEndsSession(ApiException("登录会话已失效或设备证明已过期，请重新登录。", 401, "SESSION_REFRESH_INVALID")))
        assertTrue(refreshFailureEndsSession(ApiException("设备安全密钥已失效，请重新登录。", 401, "DEVICE_KEY_UNAVAILABLE")))
        // 服务端已经换发、本机却用不了新凭据：旧令牌已作废，只能重新登录。
        assertTrue(refreshFailureEndsSession(IllegalArgumentException("Failed requirement.")))
        assertTrue(refreshFailureEndsSession(IllegalStateException("无法安全保存更新后的会话。")))
    }

    @Test
    fun idempotentRetryOnlyAllowsGetAndHeadWithTransientFailures() {
        assertTrue(isRetryableMethod("GET"))
        assertTrue(isRetryableMethod("get"))
        assertTrue(isRetryableMethod("HEAD"))
        assertFalse(isRetryableMethod("POST"))
        assertFalse(isRetryableMethod("PUT"))
        assertFalse(isRetryableMethod("DELETE"))
        assertFalse(isRetryableMethod("PATCH"))

        assertTrue(isRetryableStatus(429))
        assertTrue(isRetryableStatus(502))
        assertTrue(isRetryableStatus(503))
        assertTrue(isRetryableStatus(504))
        assertFalse(isRetryableStatus(400))
        assertFalse(isRetryableStatus(401))
        assertFalse(isRetryableStatus(404))
        assertFalse(isRetryableStatus(500))

        assertTrue(isRetryableIoException(java.net.SocketTimeoutException("timeout")))
        assertTrue(isRetryableIoException(java.net.UnknownHostException("dns")))
        assertFalse(isRetryableIoException(javax.net.ssl.SSLHandshakeException("pin mismatch")))
    }

    @Test
    fun retryDelayRespectsRetryAfterWithinBoundsAndUsesExponentialBackoff() {
        assertEquals(350L, computeRetryDelayMillis(0))
        assertEquals(900L, computeRetryDelayMillis(1))
        assertEquals(1_800L, computeRetryDelayMillis(2))
        assertEquals(2_000L, computeRetryDelayMillis(0, "2"))
        assertEquals(5_000L, computeRetryDelayMillis(0, "60"))
        assertEquals(350L, computeRetryDelayMillis(0, "invalid"))
    }

    @Test
    fun describeNetworkErrorClassifiesCommonIoFailures() {
        assertTrue(describeNetworkError(javax.net.ssl.SSLHandshakeException("cert")).contains("安全连接"))
        assertTrue(describeNetworkError(java.net.UnknownHostException("host")).contains("解析"))
        assertTrue(describeNetworkError(java.net.ConnectException("refused")).contains("连接"))
        assertTrue(describeNetworkError(java.net.SocketTimeoutException("timeout")).contains("超时"))
        assertTrue(describeNetworkError(java.io.IOException("generic")).contains("网络连接失败"))
    }
}
