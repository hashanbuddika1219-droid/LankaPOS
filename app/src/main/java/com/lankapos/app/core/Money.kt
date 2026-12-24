package com.lankapos.app.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Exact integer-cent (Long) financial arithmetic for LankaPOS.
 * All monetary columns in Room are stored as Long cents (1 LKR = 100 cents),
 * guaranteeing zero IEEE-754 floating-point drift across billing, discounts, tax,
 * split payments, change, credit balances, refunds, and profit/loss calculations.
 */
object Money {
    const val DEFAULT_CURRENCY = "LKR"
    const val DEFAULT_TIMEZONE = "Asia/Colombo"
    const val DEFAULT_DATE_FORMAT = "dd/MM/yyyy"
    const val DEFAULT_DATETIME_FORMAT = "dd/MM/yyyy HH:mm"

    private val HUNDRED = BigDecimal.valueOf(100)

    fun toCents(amount: Double): Long =
        if (amount.isNaN() || amount.isInfinite()) 0L
        else BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP).multiply(HUNDRED).longValueExact()

    fun parseToCents(raw: String): Long {
        val clean = raw.trim().replace(",", "")
        if (clean.isEmpty()) return 0L
        return try {
            BigDecimal(clean).setScale(2, RoundingMode.HALF_UP).multiply(HUNDRED).longValueExact()
        } catch (_: Exception) {
            0L
        }
    }

    fun fromCents(cents: Long): Double =
        BigDecimal.valueOf(cents).divide(HUNDRED, 2, RoundingMode.HALF_UP).toDouble()

    fun multiplyQtyCents(qty: Double, unitPriceCents: Long): Long {
        if (qty.isNaN() || qty.isInfinite() || qty <= 0.0 || unitPriceCents <= 0L) return 0L
        return BigDecimal.valueOf(qty)
            .multiply(BigDecimal.valueOf(unitPriceCents))
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun lineTotalCents(qty: Double, unitPriceCents: Long, discountCents: Long): Long {
        val gross = multiplyQtyCents(qty, unitPriceCents)
        return (gross - discountCents.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    fun percentOfCents(baseCents: Long, percent: Double): Long {
        if (baseCents <= 0L || percent <= 0.0) return 0L
        val clamped = percent.coerceIn(0.0, 100.0)
        return BigDecimal.valueOf(baseCents)
            .multiply(BigDecimal.valueOf(clamped))
            .divide(HUNDRED, 0, RoundingMode.HALF_UP)
            .longValueExact()
    }

    fun discountCents(baseCents: Long, rawValue: Double, isPercent: Boolean): Long {
        if (baseCents <= 0L || rawValue <= 0.0) return 0L
        val computed = if (isPercent) percentOfCents(baseCents, rawValue) else toCents(rawValue)
        return computed.coerceIn(0L, baseCents)
    }

    fun taxCents(netBeforeTaxCents: Long, taxRatePercent: Double, taxEnabled: Boolean): Long {
        if (!taxEnabled || taxRatePercent <= 0.0 || netBeforeTaxCents <= 0L) return 0L
        return percentOfCents(netBeforeTaxCents, taxRatePercent)
    }

    fun changeCents(tenderedCents: Long, grandTotalCents: Long): Long =
        (tenderedCents - grandTotalCents).coerceAtLeast(0L)

    fun creditDueCents(tenderedCents: Long, grandTotalCents: Long): Long =
        (grandTotalCents - tenderedCents).coerceAtLeast(0L)

    fun paidTowardCents(tenderedCents: Long, grandTotalCents: Long): Long =
        tenderedCents.coerceAtLeast(0L).coerceAtMost(grandTotalCents.coerceAtLeast(0L))

    fun profitCents(netRevenueExclTaxCents: Long, totalCostCents: Long): Long =
        netRevenueExclTaxCents - totalCostCents

    fun format(cents: Long, currency: String = DEFAULT_CURRENCY): String =
        "$currency ${formatPlain(cents)}"

    fun formatPlain(cents: Long): String {
        val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
        return df.format(BigDecimal.valueOf(cents).divide(HUNDRED, 2, RoundingMode.HALF_UP))
    }

    fun formatInput(cents: Long): String {
        if (cents <= 0L) return ""
        return if (cents % 100L == 0L) (cents / 100L).toString()
        else BigDecimal.valueOf(cents).divide(HUNDRED, 2, RoundingMode.HALF_UP).toPlainString()
    }

    fun formatQty(qty: Double): String {
        if (qty % 1.0 == 0.0) return qty.toLong().toString()
        val df = DecimalFormat("#,##0.###", DecimalFormatSymbols(Locale.US))
        return df.format(qty)
    }

    fun roundQty(qty: Double): Double =
        if (qty.isNaN() || qty.isInfinite()) 0.0
        else BigDecimal.valueOf(qty).setScale(3, RoundingMode.HALF_UP).toDouble()

    fun generateInvoiceNumber(
        prefix: String,
        sequence: Long,
        epochMillis: Long = System.currentTimeMillis(),
        timeZoneId: String = DEFAULT_TIMEZONE,
        uniqueSuffix: String = UUID.randomUUID().toString().replace("-", "").take(3).uppercase(Locale.US)
    ): String {
        val safePrefix = prefix.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9-]"), "").ifBlank { "INV" }
        val seq = sequence.coerceAtLeast(1L).toString().padStart(4, '0')
        val dateFmt = SimpleDateFormat("yyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        }
        val datePart = dateFmt.format(Date(epochMillis))
        return if (uniqueSuffix.isNotBlank()) "$safePrefix-$datePart-$seq-$uniqueSuffix"
        else "$safePrefix-$datePart-$seq"
    }

    fun formatDate(epochMillis: Long?, timeZoneId: String = DEFAULT_TIMEZONE): String {
        if (epochMillis == null || epochMillis <= 0L) return "-"
        val fmt = SimpleDateFormat(DEFAULT_DATE_FORMAT, Locale.US).apply {
            timeZone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        }
        return fmt.format(Date(epochMillis))
    }

    fun formatDateTime(epochMillis: Long?, timeZoneId: String = DEFAULT_TIMEZONE): String {
        if (epochMillis == null || epochMillis <= 0L) return "-"
        val fmt = SimpleDateFormat(DEFAULT_DATETIME_FORMAT, Locale.US).apply {
            timeZone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        }
        return fmt.format(Date(epochMillis))
    }
}
