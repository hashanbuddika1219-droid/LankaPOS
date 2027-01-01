package com.lankapos.app.core

import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.SaleItemEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Human-readable & machine-parseable itemized line-item codec stored inside `SaleEntity.notes`
 * (max 1000 chars per Firestore rules) so Android and Desktop/Web share 100% identical itemized
 * receipts across devices and history reprints without requiring any Firestore schema changes.
 *
 * Format per item:
 * - Standard:  `BABY SWITCH (4 pcs @ 250.00 = 1000.00)`
 * - Discount:  `BABY SWITCH (4 pcs @ 250.00 - 50.00 = 950.00)`
 * - Legacy:    `BABY SWITCH (4 pcs)` (auto-upgraded via product lookup when available)
 */
object SaleItemsCodec {
    private const val MAX_NOTE_LEN = 980

    private fun cleanName(raw: String): String =
        raw.replace("(", " ").replace(")", " ").replace(",", " ").replace(Regex("\\s+"), " ").trim()

    private fun cleanUnit(raw: String): String =
        raw.replace("(", "").replace(")", "").replace(",", "").replace("@", "").trim().ifBlank { "pcs" }

    private fun fmtCents(cents: Long, compact: Boolean): String {
        val safe = cents.coerceAtLeast(0L)
        return if (compact && safe % 100L == 0L) {
            (safe / 100L).toString()
        } else {
            String.format(Locale.US, "%.2f", safe / 100.0)
        }
    }

    private fun formatEntry(
        name: String,
        qty: Double,
        unit: String,
        unitPriceCents: Long,
        discountCents: Long,
        totalCents: Long,
        compact: Boolean
    ): String {
        val n = cleanName(name).ifBlank { "Item" }
        val u = cleanUnit(unit)
        val q = Money.formatQty(qty)
        val pricePart = fmtCents(unitPriceCents, compact)
        val totalPart = fmtCents(totalCents, compact)
        return if (discountCents > 0L) {
            "$n ($q $u @ $pricePart - ${fmtCents(discountCents, compact)} = $totalPart)"
        } else {
            "$n ($q $u @ $pricePart = $totalPart)"
        }
    }

    fun encodeItemsToNote(items: List<SaleItemEntity>): String {
        if (items.isEmpty()) return ""
        val full = items.joinToString(", ") {
            formatEntry(it.name, it.qty, it.unit, it.unitPriceCents, it.discountCents, it.totalCents, compact = false)
        }
        if (full.length <= MAX_NOTE_LEN) return full
        val compact = items.joinToString(", ") {
            formatEntry(it.name, it.qty, it.unit, it.unitPriceCents, it.discountCents, it.totalCents, compact = true)
        }
        if (compact.length <= MAX_NOTE_LEN) return compact
        // Keep as many complete entries as fit cleanly without breaking the last parenthesis
        val sb = StringBuilder()
        for (it in items) {
            val part = formatEntry(it.name.take(28), it.qty, it.unit, it.unitPriceCents, it.discountCents, it.totalCents, compact = true)
            val sep = if (sb.isEmpty()) "" else ", "
            if (sb.length + sep.length + part.length > MAX_NOTE_LEN) break
            sb.append(sep).append(part)
        }
        return sb.toString()
    }

    private fun parseRupeesToCents(raw: String?): Long {
        val v = raw?.replace(",", "")?.trim()?.toDoubleOrNull() ?: return 0L
        return (v * 100.0).roundToLong().coerceAtLeast(0L)
    }

    private val ENTRY_REGEX = Regex("""([^,()]+?)\s*\(([^()]+)\)""")
    private val STRUCTURED_BODY_REGEX = Regex(
        """^\s*([\d.]+)\s+([^\s@=]+(?:\s+[^\s@=]+)?)\s*@\s*([\d,.]+)(?:\s*-\s*([\d,.]+))?\s*=\s*([\d,.]+)\s*$"""
    )
    private val LEGACY_BODY_REGEX = Regex("""^\s*([\d.]+)\s*(.*?)\s*$""")

    fun parseItemsFromNote(
        saleId: String,
        shopId: String,
        notes: String,
        products: List<ProductEntity> = emptyList(),
        expectedSubtotalCents: Long = 0L
    ): List<SaleItemEntity> {
        val clean = notes.trim()
        if (clean.isBlank()) return emptyList()

        val matches = ENTRY_REGEX.findAll(clean).toList()
        if (matches.isEmpty()) return emptyList()

        data class RawParsed(
            val name: String,
            val qty: Double,
            val unit: String,
            val unitPriceCents: Long,
            val discountCents: Long,
            val totalCents: Long,
            val hasExactPrice: Boolean
        )

        val rawList = mutableListOf<RawParsed>()
        for (m in matches) {
            val name = m.groupValues[1].trim().removePrefix(",").trim()
            val body = m.groupValues[2].trim()
            if (name.isBlank() || body.isBlank()) continue

            val sm = STRUCTURED_BODY_REGEX.matchEntire(body)
            if (sm != null) {
                val qty = sm.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                val unit = sm.groupValues[2].trim().ifBlank { "pcs" }
                val unitPrice = parseRupeesToCents(sm.groupValues[3])
                val disc = parseRupeesToCents(sm.groupValues[4].takeIf { it.isNotBlank() })
                val total = parseRupeesToCents(sm.groupValues[5])
                rawList.add(
                    RawParsed(
                        name = name,
                        qty = qty,
                        unit = unit,
                        unitPriceCents = unitPrice,
                        discountCents = disc,
                        totalCents = if (total > 0L) total else (Money.multiplyQtyCents(qty, unitPrice) - disc).coerceAtLeast(0L),
                        hasExactPrice = true
                    )
                )
            } else {
                val lm = LEGACY_BODY_REGEX.matchEntire(body) ?: continue
                val qty = lm.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: continue
                val unit = lm.groupValues[2].trim().ifBlank { "pcs" }
                rawList.add(
                    RawParsed(
                        name = name,
                        qty = qty,
                        unit = unit,
                        unitPriceCents = 0L,
                        discountCents = 0L,
                        totalCents = 0L,
                        hasExactPrice = false
                    )
                )
            }
        }
        if (rawList.isEmpty()) return emptyList()

        // Always match parsed items against active catalog products so synced bills retain productId/barcode
        // for 100% reliable stock restoration on refunds, exchanges, and cancellations.
        val activeProducts = products.filter { !it.isDeleted }
        val byCleanName = activeProducts.associateBy { cleanName(it.name).lowercase(Locale.US) }
        val byExactName = activeProducts.associateBy { it.name.trim().lowercase(Locale.US) }
        val matchedProds = rawList.map { r ->
            val lower = r.name.trim().lowercase(Locale.US)
            val cleaned = cleanName(r.name).lowercase(Locale.US)
            byExactName[lower] ?: byCleanName[cleaned]
        }

        val needsPrice = rawList.any { !it.hasExactPrice }
        val resolved = if (needsPrice && activeProducts.isNotEmpty()) {
            val retailSum = rawList.mapIndexed { idx, r ->
                val p = matchedProds[idx]
                if (r.hasExactPrice) r.totalCents
                else if (p != null) Money.multiplyQtyCents(r.qty, p.sellingPriceCents)
                else -1L
            }
            val wholesaleSum = rawList.mapIndexed { idx, r ->
                val p = matchedProds[idx]
                if (r.hasExactPrice) r.totalCents
                else if (p != null) Money.multiplyQtyCents(r.qty, if (p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents)
                else -1L
            }
            val allFound = retailSum.none { it < 0L }
            val useWholesale = allFound && expectedSubtotalCents > 0L &&
                abs(wholesaleSum.sum() - expectedSubtotalCents) <= 100L &&
                abs(retailSum.sum() - expectedSubtotalCents) > 100L
            val useRetail = allFound && (expectedSubtotalCents <= 0L || abs(retailSum.sum() - expectedSubtotalCents) <= 100L)

            rawList.mapIndexed { idx, r ->
                if (r.hasExactPrice) r
                else {
                    val p = matchedProds[idx]
                    val chosenPrice = when {
                        p == null -> 0L
                        useWholesale -> if (p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                        useRetail -> p.sellingPriceCents
                        p.sellingPriceCents > 0L -> p.sellingPriceCents
                        else -> 0L
                    }
                    val tot = if (chosenPrice > 0L) Money.multiplyQtyCents(r.qty, chosenPrice) else 0L
                    r.copy(unitPriceCents = chosenPrice, totalCents = tot)
                }
            }
        } else if (needsPrice && rawList.size == 1 && expectedSubtotalCents > 0L) {
            val only = rawList[0]
            val unitCents = if (only.qty > 0.0) (expectedSubtotalCents / only.qty).roundToLong() else expectedSubtotalCents
            listOf(only.copy(unitPriceCents = unitCents, totalCents = expectedSubtotalCents))
        } else {
            rawList
        }

        return resolved.mapIndexed { idx, r ->
            val matched = matchedProds.getOrNull(idx)
            SaleItemEntity(
                id = "sli_${saleId}_$idx",
                saleId = saleId,
                shopId = shopId,
                productId = matched?.id.orEmpty(),
                name = r.name,
                barcode = matched?.barcode.orEmpty(),
                unit = r.unit,
                qty = r.qty,
                purchasePriceCents = matched?.purchasePriceCents ?: 0L,
                unitPriceCents = r.unitPriceCents,
                discountCents = r.discountCents,
                totalCents = r.totalCents
            )
        }
    }

    /** Matches a sale line item back to a catalog product by barcode or normalized name when productId is missing/stale. */
    fun findMatchingProduct(
        name: String,
        barcode: String,
        products: List<ProductEntity>
    ): ProductEntity? {
        val active = products.filter { !it.isDeleted }
        val cleanCode = barcode.trim()
        if (cleanCode.isNotBlank()) {
            active.firstOrNull {
                it.barcode.equals(cleanCode, ignoreCase = true) ||
                    it.sku.equals(cleanCode, ignoreCase = true)
            }?.let { return it }
        }
        val rawLower = name.trim().lowercase(Locale.US)
        if (rawLower.isBlank()) return null
        active.firstOrNull { it.name.trim().lowercase(Locale.US) == rawLower }?.let { return it }
        val normalized = cleanName(name).lowercase(Locale.US)
        if (normalized.isBlank()) return null
        active.firstOrNull { cleanName(it.name).lowercase(Locale.US) == normalized }?.let { return it }
        // Prefix fallback for truncated long names in compact notes (e.g. 28-char cap)
        if (normalized.length >= 6) {
            active.firstOrNull {
                val cand = cleanName(it.name).lowercase(Locale.US)
                cand.startsWith(normalized) || normalized.startsWith(cand)
            }?.let { return it }
        }
        return null
    }
}
