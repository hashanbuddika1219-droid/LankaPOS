package com.lankapos.app

import com.lankapos.app.core.AppUpdateInfo
import com.lankapos.app.core.AppUpdateUtils
import com.lankapos.app.core.PinCrypto
import com.lankapos.app.core.PinLockoutPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningTest {

    @Test
    fun pinLockoutPolicy_appliesExponentialBackoffThresholds() {
        assertEquals(0, PinLockoutPolicy.lockoutDurationSeconds(0))
        assertEquals(0, PinLockoutPolicy.lockoutDurationSeconds(4))
        assertEquals(30, PinLockoutPolicy.lockoutDurationSeconds(5))
        assertEquals(30, PinLockoutPolicy.lockoutDurationSeconds(7))
        assertEquals(120, PinLockoutPolicy.lockoutDurationSeconds(8))
        assertEquals(120, PinLockoutPolicy.lockoutDurationSeconds(9))
        assertEquals(300, PinLockoutPolicy.lockoutDurationSeconds(10))
        assertEquals(300, PinLockoutPolicy.lockoutDurationSeconds(25))
    }

    @Test
    fun pinLockoutPolicy_computesRemainingSecondsAndDeadlineAccurately() {
        val now = 1_700_000_000_000L
        assertEquals(0L, PinLockoutPolicy.computeLockoutUntilMs(3, now))
        val until = PinLockoutPolicy.computeLockoutUntilMs(5, now)
        assertEquals(now + 30_000L, until)
        assertTrue(PinLockoutPolicy.isLockedOut(until, now + 10_000L))
        assertEquals(20, PinLockoutPolicy.remainingSeconds(until, now + 10_000L))
        assertFalse(PinLockoutPolicy.isLockedOut(until, now + 30_000L))
        assertEquals(0, PinLockoutPolicy.remainingSeconds(until, now + 30_000L))
    }

    @Test
    fun pinLockoutPolicy_autoLocksOnlyAfter60SecondsWhenEnabledAndPinExists() {
        val bgAt = 1_700_000_000_000L
        assertFalse(PinLockoutPolicy.shouldAutoLockOnReturn(false, true, bgAt, bgAt + 120_000L))
        assertFalse(PinLockoutPolicy.shouldAutoLockOnReturn(true, false, bgAt, bgAt + 120_000L))
        assertFalse(PinLockoutPolicy.shouldAutoLockOnReturn(true, true, 0L, bgAt + 120_000L))
        assertFalse(PinLockoutPolicy.shouldAutoLockOnReturn(true, true, bgAt, bgAt + 59_999L))
        assertTrue(PinLockoutPolicy.shouldAutoLockOnReturn(true, true, bgAt, bgAt + 60_000L))
    }

    @Test
    fun pinCrypto_hashesSaltedPinAndRejectsWrongPin() {
        val hashed = PinCrypto.hashPin("2468")
        assertTrue(PinCrypto.verifyPin("2468", hashed.hash, hashed.salt))
        assertFalse(PinCrypto.verifyPin("2469", hashed.hash, hashed.salt))
        assertFalse(PinCrypto.verifyPin("", hashed.hash, hashed.salt))
    }

    @Test
    fun appUpdateUtils_enforcesStrictHttpsOnlyUrls() {
        assertTrue(AppUpdateUtils.isHttpsUrl("https://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest/download/ZELVO.apk"))
        assertFalse(AppUpdateUtils.isHttpsUrl("http://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest/download/ZELVO.apk"))
        assertFalse(AppUpdateUtils.isHttpsUrl("file:///sdcard/evil.apk"))
        assertFalse(AppUpdateUtils.isHttpsUrl("not-a-url"))
    }

    @Test
    fun appUpdateUtils_verifiesSha256StrictMatchAndParsesManifestHash() {
        val validSha = "a".repeat(64)
        val wrongSha = "a".repeat(63) + "b"
        assertTrue(AppUpdateUtils.matchesExpectedSha256(validSha.uppercase(), validSha))
        assertFalse(AppUpdateUtils.matchesExpectedSha256(wrongSha, validSha))
        assertFalse(AppUpdateUtils.matchesExpectedSha256("short", validSha))
        assertTrue(AppUpdateUtils.matchesExpectedSha256(wrongSha, ""))

        val base = AppUpdateInfo(
            versionName = "1.17.0",
            versionCode = 33,
            apkUrl = "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v1.17.0/ZELVO.apk",
            releasePageUrl = "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v1.17.0",
            releaseNotes = "Security"
        )
        val manifest = """
            {
              "apks": {
                "arm64-v8a": {
                  "url": "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v1.17.0/ZELVO-arm64.apk",
                  "size": 12000000,
                  "sha256": "$validSha"
                }
              }
            }
        """.trimIndent()
        val resolved = AppUpdateUtils.applySmartUpdateManifest(base, manifest, listOf("arm64-v8a"), null)
        assertEquals(validSha, resolved.expectedApkSha256)
        assertEquals("arm64-v8a", resolved.selectedAbi)
    }
}
