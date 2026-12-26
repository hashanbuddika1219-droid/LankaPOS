package com.lankapos.app

import com.lankapos.app.core.SalesRepUtils
import org.junit.Assert.*
import org.junit.Test

class SalesRepReferralTest {

    @Test
    fun sanitizeCodeInput_keepsOnlyDigitsUpToFour() {
        assertEquals("4821", SalesRepUtils.sanitizeCodeInput("4821"))
        assertEquals("4821", SalesRepUtils.sanitizeCodeInput("  48-21abc99 "))
        assertEquals("007", SalesRepUtils.sanitizeCodeInput("#007"))
        assertEquals("", SalesRepUtils.sanitizeCodeInput("abcd!@#"))
    }

    @Test
    fun normalizeAndValidate4DigitCode_enforcesExactFourAsciiDigits() {
        assertTrue(SalesRepUtils.isValid4DigitCode("4821"))
        assertTrue(SalesRepUtils.isValid4DigitCode("0000"))
        assertTrue(SalesRepUtils.isValid4DigitCode(" 9999 "))
        assertEquals("4821", SalesRepUtils.normalizeValidCode(" 4821 "))
        assertFalse(SalesRepUtils.isValid4DigitCode("123"))
        assertFalse(SalesRepUtils.isValid4DigitCode("12345"))
        assertFalse(SalesRepUtils.isValid4DigitCode("12a4"))
        assertFalse(SalesRepUtils.isValid4DigitCode(""))
        assertFalse(SalesRepUtils.isValid4DigitCode(null))
        assertEquals("", SalesRepUtils.normalizeValidCode("123"))
    }

    @Test
    fun formatSpacedCode_addsCleanDisplaySpacing() {
        assertEquals("4  8  2  1", SalesRepUtils.formatSpacedCode("4821"))
        assertEquals("0  0  4  2", SalesRepUtils.formatSpacedCode("0042"))
    }

    @Test
    fun generateUnique4DigitCode_neverCollidesWithExisting() {
        val existing = (1000..1050).map { it.toString() }.toSet()
        val generated = mutableSetOf<String>()
        repeat(50) {
            val next = SalesRepUtils.generateUnique4DigitCode(existing + generated)
            assertTrue("Generated code '$next' must be 4 digits", SalesRepUtils.isValid4DigitCode(next))
            assertFalse("Generated code '$next' collided with existing", next in existing)
            assertFalse("Generated code '$next' collided with previous", next in generated)
            generated.add(next)
        }
    }

    @Test
    fun calculateCommissionCents_handlesZeroNegativeAndPositiveValues() {
        assertEquals(0L, SalesRepUtils.calculateCommissionCents(0, 50_000L))
        assertEquals(0L, SalesRepUtils.calculateCommissionCents(-3, 50_000L))
        assertEquals(0L, SalesRepUtils.calculateCommissionCents(10, 0L))
        assertEquals(0L, SalesRepUtils.calculateCommissionCents(10, -100L))
        assertEquals(750_000L, SalesRepUtils.calculateCommissionCents(15, 50_000L))
    }

    @Test
    fun shareMessages_includeCodeNameEmailAndDownloadUrl() {
        val invite = SalesRepUtils.buildRepShareInviteMessage("Kasun Perera", "4821")
        assertTrue(invite.contains("4821"))
        assertTrue(invite.contains("Kasun Perera"))
        assertTrue(invite.contains("https://zelvo-pos-opsmiuckhq-as.a.run.app/download"))

        val welcome = SalesRepUtils.buildOwnerToRepWelcomeMessage("Kasun Perera", "kasun@gmail.com", "4821")
        assertTrue(welcome.contains("4821"))
        assertTrue(welcome.contains("kasun@gmail.com"))
        assertTrue(welcome.contains("Rep #4821"))
    }
}
