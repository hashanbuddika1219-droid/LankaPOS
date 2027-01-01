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

    @Test
    fun activationCountdown_counts30DaysAndTriggersWarningAfterDay28() {
        val day = com.lankapos.app.core.ActivationCountdown.DAY_MS
        val activatedAt = 1_700_000_000_000L
        val expiresAt = com.lankapos.app.core.ActivationCountdown.thirtyDaysFrom(activatedAt)

        // Day 1 (right after activation) -> 30d left, NO warning
        val day1 = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, false, activatedAt + 1_000L)!!
        assertEquals(1, day1.currentDay)
        assertEquals(30, day1.daysRemaining)
        assertFalse(day1.isDay28Warning)
        assertFalse(day1.isHardExpired)

        // Day 28 (27.5 days elapsed -> 3d left) -> NO warning yet
        val day28 = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, false, activatedAt + 27L * day + day / 2)!!
        assertEquals(28, day28.currentDay)
        assertEquals(3, day28.daysRemaining)
        assertFalse(day28.isDay28Warning)

        // After Day 28 (Day 29 -> 2d left) -> non-blocking warning ON
        val day29 = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, false, activatedAt + 28L * day + 60_000L)!!
        assertEquals(29, day29.currentDay)
        assertEquals(2, day29.daysRemaining)
        assertTrue(day29.isDay28Warning)
        assertFalse(day29.isHardExpired)

        // Day 30 (1d left) -> warning ON
        val day30 = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, false, activatedAt + 29L * day + 60_000L)!!
        assertEquals(30, day30.currentDay)
        assertEquals(1, day30.daysRemaining)
        assertTrue(day30.isDay28Warning)

        // Past Day 30 -> hard expired
        val expired = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, false, expiresAt + 1_000L)!!
        assertTrue(expired.isHardExpired)
        assertEquals(0, expired.daysRemaining)

        // Super Admin and LIFETIME never get countdown/warnings
        assertEquals(null, com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "MONTHLY", expiresAt, activatedAt, true, activatedAt + 29L * day))
        assertEquals(null, com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "LIFETIME", null, activatedAt, false, activatedAt + 29L * day))

        // Self-registered account without explicit expiresAt still counts 30 days & warns after Day 28 without hard-locking
        val freeDay29 = com.lankapos.app.core.ActivationCountdown.evaluate("ACTIVE", "FREE", null, activatedAt, false, activatedAt + 28L * day + 60_000L)!!
        assertEquals(29, freeDay29.currentDay)
        assertTrue(freeDay29.isDay28Warning)
        assertFalse(freeDay29.isHardExpired)
    }

    @Test
    fun saleItemsCodec_roundTripAndLegacyRecovery() {
        val original = listOf(
            com.lankapos.app.data.local.SaleItemEntity(
                id = "sli1", saleId = "sal1", shopId = "shp1", productId = "p1",
                name = "BABY SWITCH", unit = "pcs", qty = 4.0,
                purchasePriceCents = 15000L, unitPriceCents = 25000L, discountCents = 0L, totalCents = 100000L
            ),
            com.lankapos.app.data.local.SaleItemEntity(
                id = "sli2", saleId = "sal1", shopId = "shp1", productId = "p2",
                name = "FAN MOTOR 18MM", unit = "pcs", qty = 1.0,
                purchasePriceCents = 100000L, unitPriceCents = 150000L, discountCents = 5000L, totalCents = 145000L
            )
        )
        val encoded = com.lankapos.app.core.SaleItemsCodec.encodeItemsToNote(original)
        val decoded = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote("sal1", "shp1", encoded)
        assertEquals(2, decoded.size)
        assertEquals("BABY SWITCH", decoded[0].name)
        assertEquals(4.0, decoded[0].qty, 0.001)
        assertEquals(25000L, decoded[0].unitPriceCents)
        assertEquals(100000L, decoded[0].totalCents)
        assertEquals("FAN MOTOR 18MM", decoded[1].name)
        assertEquals(5000L, decoded[1].discountCents)
        assertEquals(145000L, decoded[1].totalCents)

        // Legacy note format without prices still parses into clean individual rows & matches catalog prices
        val legacy = "BABY SWITCH (4 pcs), FAN MOTOR 18MM (1 pcs)"
        val catalog = listOf(
            com.lankapos.app.data.local.ProductEntity(
                id = "p1", shopId = "shp1", name = "BABY SWITCH", sellingPriceCents = 25000L
            ),
            com.lankapos.app.data.local.ProductEntity(
                id = "p2", shopId = "shp1", name = "FAN MOTOR 18MM", sellingPriceCents = 150000L
            )
        )
        val recovered = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
            saleId = "sal_old", shopId = "shp1", notes = legacy, products = catalog, expectedSubtotalCents = 250000L
        )
        assertEquals(2, recovered.size)
        assertEquals("p1", recovered[0].productId)
        assertEquals("p2", recovered[1].productId)
        assertEquals(100000L, recovered[0].totalCents)
        assertEquals(150000L, recovered[1].totalCents)

        // Structured synced note also preserves real productId for reliable refund/cancel stock restoration
        val decodedWithCatalog = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
            saleId = "sal_sync", shopId = "shp1", notes = encoded, products = catalog
        )
        assertEquals("p1", decodedWithCatalog[0].productId)
        assertEquals("p2", decodedWithCatalog[1].productId)

        // Fallback product lookup matches by case-insensitive name & normalized name
        assertEquals("p1", com.lankapos.app.core.SaleItemsCodec.findMatchingProduct("baby switch", "", catalog)?.id)
        assertEquals("p2", com.lankapos.app.core.SaleItemsCodec.findMatchingProduct("FAN MOTOR 18MM", "", catalog)?.id)
    }
}
