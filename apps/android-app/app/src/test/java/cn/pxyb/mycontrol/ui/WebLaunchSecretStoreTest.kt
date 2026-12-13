package cn.pxyb.mycontrol.ui

import cn.pxyb.mycontrol.data.ExternalApplicationAutoLogin
import cn.pxyb.mycontrol.data.PlatformWebCookie
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebLaunchSecretStoreTest {
    @After
    fun tearDown() {
        WebLaunchSecretStore.clear()
    }

    @Test
    fun payloadIsConsumedOnceAndDestroyedAfterTake() {
        val payload = WebLaunchSecretPayload(
            autoLogin = ExternalApplicationAutoLogin(
                loginUrl = "https://example.com/login",
                username = "tester",
                password = "secret-password",
                homeUrl = "https://example.com/home",
            ),
            initialCookies = listOf(PlatformWebCookie("https://example.com", "sid=123")),
        )
        val token = WebLaunchSecretStore.put(payload, nowMs = 1_000L)
        val first = WebLaunchSecretStore.take(token, nowMs = 2_000L)
        assertNotNull(first)
        assertEquals("secret-password", first?.autoLogin?.password)
        assertEquals(1, first?.initialCookies?.size)
        // 第二次取出必须返回 null（一次性凭据盒）
        assertNull(WebLaunchSecretStore.take(token, nowMs = 2_500L))
    }

    @Test
    fun expiredPayloadIsRejected() {
        val token = WebLaunchSecretStore.put(WebLaunchSecretPayload(), nowMs = 1_000L)
        assertNull(WebLaunchSecretStore.take(token, nowMs = 1_000L + 5 * 60_000L + 1L))
    }

    @Test
    fun oldestEntriesAreEvictedWhenOverCapacity() {
        val tokens = (0 until 20).map { index ->
            WebLaunchSecretStore.put(
                WebLaunchSecretPayload(initialCookies = listOf(PlatformWebCookie("https://a.test", "k=$index"))),
                nowMs = 10_000L + index * 100L,
            )
        }
        // 最旧的 4 条被淘汰
        assertNull(WebLaunchSecretStore.take(tokens[0], nowMs = 20_000L))
        assertNull(WebLaunchSecretStore.take(tokens[3], nowMs = 20_000L))
        // 最新的条目仍然有效
        assertEquals("k=19", WebLaunchSecretStore.take(tokens[19], nowMs = 20_000L)?.initialCookies?.first()?.value)
    }

    @Test
    fun dangerousWebViewSchemesAreBlocked() {
        assertTrue(isBlockedWebViewScheme(null))
        assertTrue(isBlockedWebViewScheme(""))
        assertTrue(isBlockedWebViewScheme("file"))
        assertTrue(isBlockedWebViewScheme("CONTENT"))
        assertTrue(isBlockedWebViewScheme("intent"))
        assertTrue(isBlockedWebViewScheme("javascript"))
        assertTrue(isBlockedWebViewScheme("data"))
        assertTrue(isBlockedWebViewScheme("blob"))
        assertTrue(isBlockedWebViewScheme("about"))

        assertFalse(isBlockedWebViewScheme("https"))
        assertFalse(isBlockedWebViewScheme("http"))
        assertFalse(isBlockedWebViewScheme("HTTPS"))
        assertFalse(isBlockedWebViewScheme("tel"))
        assertFalse(isBlockedWebViewScheme("mailto"))
    }
}
