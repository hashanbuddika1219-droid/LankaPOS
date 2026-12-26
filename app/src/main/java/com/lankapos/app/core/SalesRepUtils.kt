package com.lankapos.app.core

import java.security.SecureRandom

/**
 * Pure Kotlin helpers for ZELVO's Sales Rep & 4-Digit Referral Partner System.
 */
object SalesRepUtils {
    private val CODE_REGEX = Regex("^[0-9]{4}$")
    private val rng = SecureRandom()

    /** Keeps only ASCII digits, capped to 4 characters (for text field input). */
    fun sanitizeCodeInput(raw: String): String =
        raw.filter { it in '0'..'9' }.take(4)

    /** Returns trimmed 4-digit code if strictly valid (`0000`..`9999`), otherwise empty string. */
    fun normalizeValidCode(raw: String?): String {
        val cleaned = raw.orEmpty().trim()
        return if (CODE_REGEX.matches(cleaned)) cleaned else ""
    }

    fun isValid4DigitCode(code: String?): Boolean =
        !code.isNullOrBlank() && CODE_REGEX.matches(code.trim())

    /** Formats `4821` as `4 8 2 1` for large hero display cards. */
    fun formatSpacedCode(code: String): String {
        val clean = sanitizeCodeInput(code)
        return clean.toCharArray().joinToString("  ")
    }

    /**
     * Generates a unique 4-digit numeric Rep code (`1000`..`9999` preferred so there's no leading-zero confusion,
     * falling back to `0000`..`0999` only if all 9,000 codes are taken).
     */
    fun generateUnique4DigitCode(existingCodes: Set<String>): String {
        val normalized = existingCodes.mapNotNull { normalizeValidCode(it).takeIf { c -> c.isNotEmpty() } }.toSet()
        // Try 200 random picks in 1000..9999 first (O(1) in practice)
        repeat(200) {
            val candidate = (1000 + rng.nextInt(9000)).toString()
            if (candidate !in normalized) return candidate
        }
        // Deterministic sweep fallback 1000..9999, then 0000..0999
        for (n in 1000..9999) {
            val candidate = n.toString()
            if (candidate !in normalized) return candidate
        }
        for (n in 0..999) {
            val candidate = "%04d".format(n)
            if (candidate !in normalized) return candidate
        }
        error("All 10,000 4-digit Rep codes are currently assigned")
    }

    /** Calculates estimated Rep commission in cents for active referred shops. */
    fun calculateCommissionCents(activeShopCount: Int, commissionPerShopCents: Long): Long {
        if (activeShopCount <= 0 || commissionPerShopCents <= 0L) return 0L
        return activeShopCount.toLong() * commissionPerShopCents
    }

    /** Formats a ready-to-share WhatsApp promo message for a Sales Rep to send to shop owners. */
    fun buildRepShareInviteMessage(
        repName: String,
        repCode: String,
        downloadUrl: String = AppUpdateManager.PERMANENT_DOWNLOAD_URL
    ): String {
        val safeName = repName.trim().ifBlank { "ZELVO Partner" }
        val safeCode = normalizeValidCode(repCode).ifBlank { repCode.trim() }
        return buildString {
            appendLine("🚀 ZELVO Smart POS & Billing App (Android)")
            appendLine()
            appendLine("ඔබේ ව්‍යාපාරයට Smart Billing, Stock, Barcode & Tuition Management පහසුකම් එකම ඇප් එකකින්!")
            appendLine()
            appendLine("📥 Download ZELVO APK:")
            appendLine(downloadUrl)
            appendLine()
            appendLine("🤝 Sales Rep Code (ඉලක්කම් 4 කේතය): $safeCode")
            appendLine("👤 Partner: $safeName")
            appendLine()
            append("ඇප් එක Register / Sign-In වෙද්දී ඉහත Rep Code එක ($safeCode) ඇතුළත් කරන්න.")
        }
    }

    /** Formats a message for the Owner to send a newly onboarded Rep their credentials & 4-digit code. */
    fun buildOwnerToRepWelcomeMessage(
        repName: String,
        repEmail: String,
        repCode: String,
        downloadUrl: String = AppUpdateManager.PERMANENT_DOWNLOAD_URL
    ): String {
        val safeName = repName.trim().ifBlank { "Partner" }
        return buildString {
            appendLine("🎉 Welcome to ZELVO Sales Partner Team, $safeName!")
            appendLine()
            appendLine("🔑 Your 4-Digit Rep Code: $repCode")
            appendLine("📧 Rep Login Gmail: $repEmail")
            appendLine()
            appendLine("1️⃣ ZELVO APK එක download කරලා ඉහත Gmail එකෙන් Sign-In වෙන්න:")
            appendLine(downloadUrl)
            appendLine()
            appendLine("2️⃣ ඔයාගේ Dashboard එකේ 'Rep #$repCode' button එකෙන් ඔයා හදුන්වා දෙන හැම ශොප් එකක්ම live බලාගන්න පුළුවන්.")
            appendLine("3️⃣ අලුත් ශොප් එකක් register කරද්දී Rep Code තැනට $repCode දාන්න!")
        }
    }
}
