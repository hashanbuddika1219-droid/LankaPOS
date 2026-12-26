package com.lankapos.app.core

import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter

data class CsvProductRow(
    val name: String,
    val barcode: String = "",
    val sku: String = "",
    val category: String = "General",
    val brand: String = "",
    val purchasePriceCents: Long = 0L,
    val sellingPriceCents: Long = 0L,
    val wholesalePriceCents: Long = 0L,
    val stockQty: Double = 0.0,
    val minStock: Double = 5.0,
    val unit: String = "pcs",
    val supplierName: String = ""
)

data class CsvParseResult(
    val rows: List<CsvProductRow>,
    val skipped: Int,
    val errors: List<String>
)

/**
 * RFC-4180 CSV parser with priority-ordered alias matching (exact match first,
 * then substring in alias order — so "Purchase Price" never shadows "Selling Price").
 * Exports Excel-compatible UTF-8 with BOM for English, Sinhala, and Tamil.
 */
object CsvCodec {
    private const val UTF8_BOM = "\uFEFF"

    fun parseRawCsvToRows(rawCsv: String): List<List<String>> {
        val cleaned = rawCsv.removePrefix(UTF8_BOM)
        val firstLine = cleaned.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val delim = when {
            firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }
        return parseRfc4180(cleaned, delim)
    }

    fun parseProducts(rawCsv: String): CsvParseResult {
        val records = parseRawCsvToRows(rawCsv)
        return parseProductRecords(records)
    }

    fun parseProductRecords(rawRecords: List<List<String>>): CsvParseResult {
        val records = rawRecords.filter { row -> row.any { it.isNotBlank() } }
        if (records.isEmpty()) return CsvParseResult(emptyList(), 0, listOf("File is empty."))

        // Find the header row (handles optional title/instruction rows above headers)
        val headerRowIdx = records.indexOfFirst { row ->
            val lower = row.map { it.trim().lowercase() }
            lower.any { cell ->
                cell == "product name" || cell == "name" || cell == "item" ||
                    cell == "item name" || cell.contains("product name") || cell.contains("භාණ්ඩය")
            }
        }.let { if (it >= 0) it else 0 }

        val header = records[headerRowIdx].map { it.trim().lowercase() }

        fun col(vararg aliases: String): Int {
            for (alias in aliases) {
                val exact = header.indexOfFirst { it == alias }
                if (exact >= 0) return exact
            }
            for (alias in aliases) {
                val partial = header.indexOfFirst { it.contains(alias) }
                if (partial >= 0) return partial
            }
            return -1
        }

        val iName = col("product name", "item name", "name", "item", "භාණ්ඩයේ නම", "භාණ්ඩය")
        if (iName < 0) {
            return CsvParseResult(
                emptyList(),
                (records.size - 1).coerceAtLeast(0),
                listOf("Missing 'Product Name' / 'Name' column. Please use the ZELVO sample template.")
            )
        }
        val iBarcode = col("barcode", "ean", "upc", "බාර්කෝඩ්")
        val iSku = col("sku", "item code", "code")
        val iCat = col("category", "cat", "වර්ගය")
        val iBrand = col("brand", "සන්නාමය")
        val iCost = col("purchase cost", "purchase price", "cost price", "cost", "purchase", "buy", "ගත් මිල")
        val iSell = col("selling price", "retail price", "selling", "retail", "price", "විකුණුම් මිල", "මිල")
        val iWholesale = col("wholesale price", "wholesale", "තොග මිල")
        val iStock = col("stock qty", "stock", "qty", "quantity", "තොගය")
        val iMin = col("min stock", "min", "අවම තොගය")
        val iUnit = col("unit", "ඒකකය")
        val iSup = col("supplier", "සැපයුම්කරු")

        val out = mutableListOf<CsvProductRow>()
        val errs = mutableListOf<String>()
        var skipped = 0

        for (r in (headerRowIdx + 1) until records.size) {
            val row = records[r]
            if (row.all { it.isBlank() }) continue
            val name = row.getOrNull(iName)?.trim().orEmpty()
            if (name.isEmpty()) {
                skipped++
                errs.add("Row ${r + 1}: missing name")
                continue
            }
            fun str(idx: Int, def: String = "") = if (idx >= 0) row.getOrNull(idx)?.trim().orEmpty().ifBlank { def } else def
            fun cleanCode(raw: String): String {
                val t = raw.trim()
                if (t.isEmpty()) return ""
                // Handle Excel formatting barcodes as 4791000000019.0 or 4.791E+12
                if (t.matches(Regex("^\\d+\\.0+$"))) return t.substringBefore('.')
                if (t.matches(Regex("^\\d+(\\.\\d+)?[eE][+-]?\\d+$"))) {
                    return runCatching { java.math.BigDecimal(t).toBigInteger().toString() }.getOrDefault(t)
                }
                return t
            }
            fun dbl(idx: Int, def: Double = 0.0) =
                if (idx >= 0) row.getOrNull(idx)?.trim()?.replace(",", "")?.toDoubleOrNull() ?: def else def
            out.add(
                CsvProductRow(
                    name = name.take(160),
                    barcode = cleanCode(str(iBarcode)).take(80),
                    sku = cleanCode(str(iSku)).take(80),
                    category = str(iCat, "General").take(80),
                    brand = str(iBrand).take(80),
                    purchasePriceCents = Money.parseToCents(str(iCost, "0")).coerceAtLeast(0L),
                    sellingPriceCents = Money.parseToCents(str(iSell, "0")).coerceAtLeast(0L),
                    wholesalePriceCents = Money.parseToCents(str(iWholesale, "0")).coerceAtLeast(0L),
                    stockQty = dbl(iStock),
                    minStock = dbl(iMin, 5.0).coerceAtLeast(0.0),
                    unit = str(iUnit, "pcs").lowercase().take(24),
                    supplierName = str(iSup).take(120)
                )
            )
        }
        return CsvParseResult(out, skipped, errs)
    }

    fun parseRfc4180(input: String, delimiter: Char = ','): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else field.append(c)
                }
                c == '"' -> inQuotes = true
                c == delimiter -> {
                    row.add(field.toString())
                    field.setLength(0)
                }
                c == '\r' -> {
                    row.add(field.toString())
                    field.setLength(0)
                    rows.add(row)
                    row = mutableListOf()
                    if (i + 1 < input.length && input[i + 1] == '\n') i++
                }
                c == '\n' -> {
                    row.add(field.toString())
                    field.setLength(0)
                    rows.add(row)
                    row = mutableListOf()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    fun exportExcelCsv(headers: List<String>, rows: List<List<String>>): ByteArray {
        val baos = ByteArrayOutputStream()
        OutputStreamWriter(baos, Charsets.UTF_8).use { w ->
            w.write(UTF8_BOM)
            w.write(headers.joinToString(",") { esc(it) })
            w.write("\r\n")
            for (row in rows) {
                w.write(row.joinToString(",") { esc(it) })
                w.write("\r\n")
            }
        }
        return baos.toByteArray()
    }

    private fun esc(s: String): String = "\"${s.replace("\"", "\"\"")}\""
}
