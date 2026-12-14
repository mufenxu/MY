package cn.pxyb.mycontrol.ui

import cn.pxyb.mycontrol.ui.feature.updates.AUTO_UPDATE_CHECK_INTERVAL_MS
import cn.pxyb.mycontrol.ui.feature.updates.DISMISSED_UPDATE_PROMPT_COOLDOWN_MS
import cn.pxyb.mycontrol.ui.feature.updates.FAILED_UPDATE_CHECK_RETRY_MS
import cn.pxyb.mycontrol.ui.feature.updates.shouldAutoCheckForUpdate
import cn.pxyb.mycontrol.ui.feature.updates.shouldShowStartupUpdatePrompt
import cn.pxyb.mycontrol.update.AppUpdateInfo
import cn.pxyb.mycontrol.update.AppUpdatePhase
import cn.pxyb.mycontrol.update.DismissedUpdatePrompt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatePromptTest {
    private fun updateInfo(
        versionCode: Int = 1_002_000,
        minSupportedVersionCode: Int? = null,
    ) = AppUpdateInfo(
        packageName = "cn.pxyb.mycontrol",
        versionName = "1.2.0",
        versionCode = versionCode,
        tag = "android-v1.2.0",
        apkUrl = "https://7n.pxyb.cn/android/my-control-1.2.0.apk",
        sha256 = "a".repeat(64),
        apkSize = 1024L,
        releaseUrl = "https://github.com/mufenxu/MY/releases/tag/android-v1.2.0",
        publishedAt = "2026-08-18T11:00:00Z",
        notes = "更新说明",
        minSupportedVersionCode = minSupportedVersionCode,
    )

    @Test
    fun `startup prompt shows on app and login screens but not loading or locked screens`() {
        val info = updateInfo()
        val now = 1_000_000L
        assertTrue(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "app", info, 1_001_000, false, null, now))
        assertTrue(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "login", info, 1_001_000, false, null, now))
        assertFalse(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "loading", info, 1_001_000, false, null, now))
        assertFalse(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "locked", info, 1_001_000, false, null, now))
        assertFalse(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "app", info, 1_001_000, true, null, now))
    }

    @Test
    fun `dismissed soft update cools down for 24 hours for same version only`() {
        val now = 100_000_000L
        val info = updateInfo(versionCode = 1_002_000)
        val dismissed = DismissedUpdatePrompt(versionCode = 1_002_000, dismissedAtMs = now - 60_000L)

        assertFalse(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "app", info, 1_001_000, false, dismissed, now))
        assertTrue(
            shouldShowStartupUpdatePrompt(
                AppUpdatePhase.Available,
                "app",
                info,
                1_001_000,
                false,
                dismissed,
                now + DISMISSED_UPDATE_PROMPT_COOLDOWN_MS,
            ),
        )
        assertTrue(
            shouldShowStartupUpdatePrompt(
                AppUpdatePhase.Available,
                "app",
                updateInfo(versionCode = 1_002_001),
                1_001_000,
                false,
                dismissed,
                now,
            ),
        )
    }

    @Test
    fun `required update ignores session prompt flag and dismissal cooldown`() {
        val now = 100_000_000L
        val info = updateInfo(versionCode = 1_003_000, minSupportedVersionCode = 1_002_000)
        val dismissed = DismissedUpdatePrompt(versionCode = 1_003_000, dismissedAtMs = now - 1_000L)

        assertTrue(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "login", info, 1_001_000, true, dismissed, now))
        assertFalse(shouldShowStartupUpdatePrompt(AppUpdatePhase.Available, "login", info, 1_002_000, true, dismissed, now))
    }

    @Test
    fun `startup prompt does not interrupt checking downloading or installing`() {
        val info = updateInfo()
        listOf(
            AppUpdatePhase.Idle,
            AppUpdatePhase.Checking,
            AppUpdatePhase.Current,
            AppUpdatePhase.Downloading,
            AppUpdatePhase.ReadyToInstall,
            AppUpdatePhase.InstallPermissionRequired,
            AppUpdatePhase.Installing,
            AppUpdatePhase.Error,
        ).forEach { phase ->
            assertFalse(shouldShowStartupUpdatePrompt(phase, "app", info, 1_001_000, false, null, 1_000_000L))
        }
    }

    @Test
    fun `auto check enforces debug skip throttle failure backoff and immediate network recovery`() {
        val now = 500_000_000L
        assertFalse(shouldAutoCheckForUpdate(isDebug = true, phase = AppUpdatePhase.Idle, lastSuccessAtMs = 0L, lastFailureAtMs = 0L, nowMs = now))
        assertTrue(shouldAutoCheckForUpdate(isDebug = false, phase = AppUpdatePhase.Idle, lastSuccessAtMs = 0L, lastFailureAtMs = 0L, nowMs = now))
        assertFalse(
            shouldAutoCheckForUpdate(
                isDebug = false,
                phase = AppUpdatePhase.Current,
                lastSuccessAtMs = now - AUTO_UPDATE_CHECK_INTERVAL_MS + 1_000L,
                lastFailureAtMs = 0L,
                nowMs = now,
            ),
        )
        assertTrue(
            shouldAutoCheckForUpdate(
                isDebug = false,
                phase = AppUpdatePhase.Current,
                lastSuccessAtMs = now - AUTO_UPDATE_CHECK_INTERVAL_MS,
                lastFailureAtMs = 0L,
                nowMs = now,
            ),
        )
        assertFalse(
            shouldAutoCheckForUpdate(
                isDebug = false,
                phase = AppUpdatePhase.Error,
                lastSuccessAtMs = 0L,
                lastFailureAtMs = now - FAILED_UPDATE_CHECK_RETRY_MS + 1_000L,
                nowMs = now,
                forceOnNetworkRecovery = false,
            ),
        )
        assertTrue(
            shouldAutoCheckForUpdate(
                isDebug = false,
                phase = AppUpdatePhase.Error,
                lastSuccessAtMs = 0L,
                lastFailureAtMs = now - 1_000L,
                nowMs = now,
                forceOnNetworkRecovery = true,
            ),
        )
    }
}
