package com.lankapos.app.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

data class XlsxSheet(
    val name: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val numericColumns: Set<Int> = emptySet(),
    val footerRow: List<String>? = null,
    val titleBanner: String? = null,
    val subtitleBanner: String? = null,
    val currencyColumns: Set<Int> = emptySet(),
    val sumFormulaColumns: Set<Int> = emptySet(),
    val freezeHeader: Boolean = true,
    val autoFilter: Boolean = true
)

/**
 * Zero-dependency native Office Open XML (.xlsx) writer & reader,
 * plus separate sample templates for PC/Excel users and Mobile/Phone users.
 *
 * - Full UTF-8 support for English, Sinhala, and Tamil.
 * - Opens cleanly in Microsoft Excel, Google Sheets, WPS Office, LibreOffice, and Apple Numbers.
 * - Enterprise formatting: Title banner, frozen header rows, auto-filters, =SUM() formulas,
 *   currency formatting, conditional Green/Yellow/Red status badges, zebra rows, landscape print layout.
 */
object SpreadsheetCodec {

    fun isZipBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    fun writeSingleSheetXlsx(
        sheetName: String,
        headers: List<String>,
        rows: List<List<String>>,
        numericColumns: Set<Int> = emptySet(),
        footerRow: List<String>? = null
    ): ByteArray = writeMultiSheetXlsx(
        listOf(XlsxSheet(sheetName, headers, rows, numericColumns, footerRow))
    )

    fun writeMultiSheetXlsx(sheets: List<XlsxSheet>): ByteArray {
        require(sheets.isNotEmpty()) { "At least one worksheet is required" }
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun putText(path: String, xml: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            // [Content_Types].xml
            val sheetOverrides = sheets.indices.joinToString("") { idx ->
                """<Override PartName="/xl/worksheets/sheet${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            putText(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
                    """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
                    """<Default Extension="xml" ContentType="application/xml"/>""" +
                    """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                    """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                    sheetOverrides +
                    """</Types>"""
            )

            // _rels/.rels
            putText(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
                    """</Relationships>"""
            )

            // xl/workbook.xml
            val sheetNodes = sheets.mapIndexed { idx, s ->
                val cleanName = sanitizeSheetName(s.name, idx + 1)
                """<sheet name="${escXml(cleanName)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            putText(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
                    """<sheets>$sheetNodes</sheets>""" +
                    """</workbook>"""
            )

            // xl/_rels/workbook.xml.rels
            val relNodes = sheets.indices.joinToString("") { idx ->
                """<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>"""
            } + """<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>"""
            putText(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$relNodes</Relationships>"""
            )

            // xl/styles.xml
            // 0=normal, 1=navy header, 2=total row, 3=title banner, 4=subtitle,
            // 5=currency, 6=currency total, 7=green badge, 8=red badge, 9=yellow badge,
            // 10=zebra row, 11=zebra currency
            putText(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                    """<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>""" +
                    """<fonts count="8">""" +
                    """<font><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="14"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" +
                    """<font><i/><sz val="10"/><color rgb="FF475569"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FF047857"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FFDC2626"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FFB45309"/><name val="Calibri"/></font>""" +
                    """</fonts>""" +
                    """<fills count="8">""" +
                    """<fill><patternFill patternType="none"/></fill>""" +
                    """<fill><patternFill patternType="gray125"/></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FF0F172A"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFEFF6FF"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFECFDF5"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFFEF2F2"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFFFFBEB"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """</fills>""" +
                    """<borders count="3">""" +
                    """<border><left/><right/><top/><bottom/><diagonal/></border>""" +
                    """<border><left style="thin"><color rgb="FFE2E8F0"/></left><right style="thin"><color rgb="FFE2E8F0"/></right><top style="thin"><color rgb="FFE2E8F0"/></top><bottom style="thin"><color rgb="FFE2E8F0"/></bottom><diagonal/></border>""" +
                    """<border><left style="thin"><color rgb="FFCBD5E1"/></left><right style="thin"><color rgb="FFCBD5E1"/></right><top style="medium"><color rgb="FF1D4ED8"/></top><bottom style="double"><color rgb="FF0F172A"/></bottom><diagonal/></border>""" +
                    """</borders>""" +
                    """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                    """<cellXfs count="12">""" +
                    """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0"/>""" +
                    """<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="2" fillId="3" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
                    """<xf numFmtId="0" fontId="4" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
                    """<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/>""" +
                    """<xf numFmtId="164" fontId="2" fillId="3" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="5" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="6" fillId="5" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="7" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="0" fillId="7" borderId="1" xfId="0" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="164" fontId="0" fillId="7" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/>""" +
                    """</cellXfs>""" +
                    """</styleSheet>"""
            )

            // Worksheets
            sheets.forEachIndexed { idx, sheet ->
                putText("xl/worksheets/sheet${idx + 1}.xml", buildSheetXml(sheet, idx == 0))
            }
        }
        return baos.toByteArray()
    }

    private fun statusStyleForCell(raw: String): Int? {
        val up = raw.trim().uppercase(java.util.Locale.US)
        return when {
            up == "ON TARGET" || up == "OK" || up == "PASSED" || up == "GREEN" || up == "APPROVED" || up == "COMPLETED" || up == "SAVINGS" -> 7
            up.startsWith("OVER") || up == "LOW STOCK" || up == "FAILED" || up == "RED" || up == "REJECTED" || up == "EXCESS" || up == "LOSS" -> 8
            up == "PENDING" || up == "ATTENTION" || up == "YELLOW" || up == "REWORK" || up == "MATERIALS PENDING" -> 9
            else -> null
        }
    }

    private fun buildSheetXml(sheet: XlsxSheet, isFirstSheet: Boolean = false): String {
        val sb = StringBuilder(4096)
        val colCount = maxOf(
            sheet.headers.size,
            sheet.rows.maxOfOrNull { it.size } ?: 0,
            sheet.footerRow?.size ?: 0
        ).coerceAtLeast(1)

        val widths = IntArray(colCount) { c ->
            var maxLen = sheet.headers.getOrNull(c)?.length ?: 8
            sheet.rows.forEach { row ->
                val l = row.getOrNull(c)?.length ?: 0
                if (l > maxLen) maxLen = l
            }
            sheet.footerRow?.getOrNull(c)?.length?.let { if (it > maxLen) maxLen = it }
            (maxLen + 5).coerceIn(12, 42)
        }

        val bannerRows = (if (!sheet.titleBanner.isNullOrBlank()) 1 else 0) +
            (if (!sheet.subtitleBanner.isNullOrBlank()) 1 else 0)
        val headerRowNum = bannerRows + 1
        val firstDataRowNum = headerRowNum + 1
        val lastDataRowNum = firstDataRowNum + sheet.rows.size - 1

        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
        if (sheet.freezeHeader && sheet.headers.isNotEmpty()) {
            val tabSel = if (isFirstSheet) """ tabSelected="1"""" else ""
            sb.append("""<sheetViews><sheetView$tabSel workbookViewId="0"><pane ySplit="$headerRowNum" topLeftCell="A${headerRowNum + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        }
        sb.append("<cols>")
        for (c in 0 until colCount) {
            sb.append("""<col min="${c + 1}" max="${c + 1}" width="${widths[c]}" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")

        var rowNum = 1
        if (!sheet.titleBanner.isNullOrBlank()) {
            sb.append("""<row r="$rowNum" ht="24" customHeight="1"><c r="A$rowNum" t="inlineStr" s="3"><is><t xml:space="preserve">${escXml(sheet.titleBanner)}</t></is></c></row>""")
            rowNum++
        }
        if (!sheet.subtitleBanner.isNullOrBlank()) {
            sb.append("""<row r="$rowNum" ht="18" customHeight="1"><c r="A$rowNum" t="inlineStr" s="4"><is><t xml:space="preserve">${escXml(sheet.subtitleBanner)}</t></is></c></row>""")
            rowNum++
        }

        if (sheet.headers.isNotEmpty()) {
            sb.append("""<row r="$rowNum" ht="22" customHeight="1">""")
            for (c in sheet.headers.indices) {
                val cellRef = "${colLetter(c)}$rowNum"
                sb.append("""<c r="$cellRef" t="inlineStr" s="1"><is><t xml:space="preserve">${escXml(sheet.headers[c])}</t></is></c>""")
            }
            sb.append("</row>")
            rowNum++
        }

        sheet.rows.forEachIndexed { rIdx, row ->
            val zebra = rIdx % 2 == 1
            sb.append("""<row r="$rowNum">""")
            for (c in row.indices) {
                val cellRef = "${colLetter(c)}$rowNum"
                val raw = row[c]
                val isCur = c in sheet.currencyColumns
                val isNum = c in sheet.numericColumns || isCur
                val asNum = if (isNum) raw.replace(",", "").trim().toDoubleOrNull() else null
                if (asNum != null && asNum.isFinite()) {
                    val st = when {
                        isCur && zebra -> 11
                        isCur -> 5
                        zebra -> 10
                        else -> 0
                    }
                    sb.append("""<c r="$cellRef" s="$st"><v>${raw.replace(",", "").trim()}</v></c>""")
                } else {
                    val st = statusStyleForCell(raw) ?: if (zebra) 10 else 0
                    sb.append("""<c r="$cellRef" t="inlineStr" s="$st"><is><t xml:space="preserve">${escXml(raw)}</t></is></c>""")
                }
            }
            sb.append("</row>")
            rowNum++
        }

        sheet.footerRow?.let { footer ->
            sb.append("""<row r="$rowNum" ht="21" customHeight="1">""")
            for (c in footer.indices) {
                val colL = colLetter(c)
                val cellRef = "$colL$rowNum"
                val raw = footer[c]
                val isCur = c in sheet.currencyColumns
                val st = if (isCur) 6 else 2
                if (c in sheet.sumFormulaColumns && sheet.rows.isNotEmpty()) {
                    val fallback = raw.replace(",", "").trim().toDoubleOrNull()
                    val vTag = if (fallback != null && fallback.isFinite()) "<v>${raw.replace(",", "").trim()}</v>" else ""
                    sb.append("""<c r="$cellRef" s="$st"><f>SUM($colL$firstDataRowNum:$colL$lastDataRowNum)</f>$vTag</c>""")
                } else {
                    val asNum = if (c in sheet.numericColumns || isCur) raw.replace(",", "").trim().toDoubleOrNull() else null
                    if (asNum != null && asNum.isFinite()) {
                        sb.append("""<c r="$cellRef" s="$st"><v>${raw.replace(",", "").trim()}</v></c>""")
                    } else {
                        sb.append("""<c r="$cellRef" t="inlineStr" s="$st"><is><t xml:space="preserve">${escXml(raw)}</t></is></c>""")
                    }
                }
            }
            sb.append("</row>")
        }

        sb.append("</sheetData>")
        if (sheet.autoFilter && sheet.headers.isNotEmpty() && sheet.rows.isNotEmpty()) {
            sb.append("""<autoFilter ref="A$headerRowNum:${colLetter(colCount - 1)}$lastDataRowNum"/>""")
        }
        sb.append("""<pageMargins left="0.4" right="0.4" top="0.5" bottom="0.5" header="0.2" footer="0.2"/>""")
        sb.append("""<pageSetup orientation="landscape" fitToWidth="1" fitToHeight="0"/>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    /**
     * Parses the first worksheet of an .xlsx file into a 2D list of cell strings.
     * Supports sharedStrings.xml (plain & rich text), inlineStr, str, and numeric cells.
     */
    fun parseXlsxToRows(xlsxBytes: ByteArray): List<List<String>> {
        var sharedStringsXml: ByteArray? = null
        var firstSheetXml: ByteArray? = null

        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.lowercase()
                when {
                    name == "xl/sharedstrings.xml" -> sharedStringsXml = zis.readBytes()
                    name == "xl/worksheets/sheet1.xml" -> firstSheetXml = zis.readBytes()
                    firstSheetXml == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                        firstSheetXml = zis.readBytes()
                    }
                }
                zis.closeEntry()
            }
        }
        val sheetBytes = firstSheetXml ?: return emptyList()

        val dbf = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val builder = dbf.newDocumentBuilder()

        val sharedStrings = mutableListOf<String>()
        sharedStringsXml?.let { ssBytes ->
            val ssDoc = builder.parse(ByteArrayInputStream(ssBytes))
            val siNodes = ssDoc.getElementsByTagName("si")
            for (i in 0 until siNodes.length) {
                val siEl = siNodes.item(i) as? Element ?: continue
                val tNodes = siEl.getElementsByTagName("t")
                val combined = StringBuilder()
                for (j in 0 until tNodes.length) {
                    combined.append(tNodes.item(j).textContent.orEmpty())
                }
                sharedStrings.add(combined.toString())
            }
        }

        val sheetDoc = builder.parse(ByteArrayInputStream(sheetBytes))
        val rowNodes = sheetDoc.getElementsByTagName("row")
        val result = mutableListOf<List<String>>()
        for (r in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(r) as? Element ?: continue
            val cellNodes = rowEl.getElementsByTagName("c")
            if (cellNodes.length == 0) continue

            val rowMap = LinkedHashMap<Int, String>()
            var maxCol = -1
            var fallbackCol = 0

            for (ci in 0 until cellNodes.length) {
                val cEl = cellNodes.item(ci) as? Element ?: continue
                val ref = cEl.getAttribute("r")
                val colIdx = if (ref.isNotBlank()) parseColIndex(ref) else fallbackCol
                fallbackCol = colIdx + 1
                if (colIdx > maxCol) maxCol = colIdx

                val type = cEl.getAttribute("t")
                val value = when (type) {
                    "s" -> {
                        val idxStr = firstChildText(cEl, "v").trim()
                        val idx = idxStr.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    "inlineStr" -> {
                        val tNodes = cEl.getElementsByTagName("t")
                        val sb = StringBuilder()
                        for (k in 0 until tNodes.length) sb.append(tNodes.item(k).textContent.orEmpty())
                        sb.toString()
                    }
                    "b" -> if (firstChildText(cEl, "v").trim() == "1") "TRUE" else "FALSE"
                    else -> firstChildText(cEl, "v")
                }
                rowMap[colIdx] = value
            }

            if (maxCol >= 0) {
                val rowList = MutableList(maxCol + 1) { idx -> rowMap[idx].orEmpty() }
                result.add(rowList)
            }
        }
        return result
    }

    /**
     * Auto-detects .xlsx vs .csv / .tsv and parses product rows ready for BILLQIVA bulk import.
     */
    fun parseProductsFromBytes(bytes: ByteArray, fileName: String = ""): CsvParseResult {
        if (bytes.isEmpty()) return CsvParseResult(emptyList(), 0, listOf("Selected file is empty."))
        return if (isZipBytes(bytes) || fileName.lowercase().endsWith(".xlsx")) {
            runCatching {
                val rows = parseXlsxToRows(bytes)
                CsvCodec.parseProductRecords(rows)
            }.getOrElse { err ->
                CsvParseResult(emptyList(), 0, listOf("Could not read Excel (.xlsx) file: ${err.localizedMessage ?: "Invalid format"}"))
            }
        } else {
            val rawText = bytes.toString(Charsets.UTF_8)
            CsvCodec.parseProducts(rawText)
        }
    }

    // =========================================================================
    // 1. EXCEL FULL SAMPLE WORKBOOK (.xlsx) — For PC / Microsoft Excel / Sheets
    // =========================================================================
    fun buildExcelProductTemplateXlsx(): ByteArray {
        val headers = listOf(
            "Product Name",
            "Barcode",
            "Category",
            "Unit",
            "Selling Price",
            "Purchase Cost",
            "Wholesale Price",
            "Stock Qty",
            "Min Stock",
            "Brand",
            "SKU",
            "Supplier"
        )
        val sampleRows = listOf(
            listOf("Keeri Samba Rice (කීරි සම්බා 1kg)", "4791000000019", "Groceries", "kg", "260.00", "230.00", "245.00", "50", "10", "Araliya", "RICE-01", "Lanka Mills"),
            listOf("Anchor Full Cream Milk 400g", "4791000000026", "Dairy", "pkt", "1050.00", "960.00", "1010.00", "24", "5", "Anchor", "MLK-400", "Fonterra"),
            listOf("Coconut Oil (පොල් තෙල් 1L)", "4791000000033", "Groceries", "l", "780.00", "690.00", "740.00", "20", "5", "Marina", "OIL-1L", "Marina Foods"),
            listOf("Sunlight Soap 115g", "4791000000040", "Personal Care", "pcs", "155.00", "135.00", "145.00", "60", "12", "Unilever", "SOP-01", "Unilever SL"),
            listOf("Red Dhal (පරිප්පු 1kg)", "4791000000057", "Groceries", "kg", "320.00", "280.00", "300.00", "35", "8", "Local", "DHL-01", "Pettah Wholesale")
        )
        val guideHeaders = listOf("Column", "Required?", "Example / Valid Values", "සිංහල උපදෙස්")
        val guideRows = listOf(
            listOf("Product Name", "YES", "Keeri Samba Rice / කීරි සම්බා", "භාණ්ඩයේ නම (අනිවාර්යයි)"),
            listOf("Barcode", "Optional", "4791000000019 (leave empty to auto-generate later)", "බාර්කෝඩ් අංකය (හිස්ව තැබිය හැක)"),
            listOf("Category", "Optional", "Groceries, Beverages, Dairy, Pharmacy, Hardware", "භාණ්ඩ වර්ගය (Report වලට වැදගත්)"),
            listOf("Unit", "Optional", "pcs, kg, g, l, ml, m, cm, pkt, box, btl, doz", "මිනුම් ඒකකය (kg/g/pcs/l/m)"),
            listOf("Selling Price", "Recommended", "260.00 (numbers only, no Rs.)", "විකුණුම් මිල (ඉලක්කම් පමණි)"),
            listOf("Purchase Cost", "Optional", "230.00 (used for exact Profit calculation)", "ගත් මිල (ලාභය ගණනය කිරීමට)"),
            listOf("Wholesale Price", "Optional", "245.00", "තොග මිල"),
            listOf("Stock Qty", "Optional", "50 or 12.5", "දැනට ඇති තොග ප්‍රමාණය"),
            listOf("Min Stock", "Optional", "10 (low stock alert threshold)", "අවම තොග සීමාව"),
            listOf("How to Import", "Step", "Edit Sheet 1 'Products' -> Save .xlsx -> Open BILLQIVA -> Inventory -> Import / Templates -> Import File", "Products පිටුව පුරවා Save කර BILLQIVA ඇප් එකට Import කරන්න!")
        )
        return writeMultiSheetXlsx(
            listOf(
                XlsxSheet("Products", headers, sampleRows, numericColumns = setOf(4, 5, 6, 7, 8)),
                XlsxSheet("Guide", guideHeaders, guideRows)
            )
        )
    }

    // =========================================================================
    // 2. PHONE COMPACT SHEET (.xlsx) — 7 Essential Columns for Mobile Sheets
    // =========================================================================
    fun buildPhoneCompactTemplateXlsx(): ByteArray {
        val headers = listOf(
            "Product Name",
            "Selling Price",
            "Purchase Cost",
            "Unit",
            "Stock Qty",
            "Category",
            "Barcode"
        )
        val rows = listOf(
            listOf("Keeri Samba Rice 1kg", "260", "230", "kg", "50", "Groceries", "4791000000019"),
            listOf("Anchor Milk 400g", "1050", "960", "pkt", "24", "Dairy", "4791000000026"),
            listOf("Sunlight Soap 115g", "155", "135", "pcs", "60", "Personal Care", "4791000000040")
        )
        return writeSingleSheetXlsx(
            sheetName = "PhoneProducts",
            headers = headers,
            rows = rows,
            numericColumns = setOf(1, 2, 4)
        )
    }

    // =========================================================================
    // 3. PHONE EASY-FILL INTERACTIVE FORM (.html) — No Excel Needed!
    // =========================================================================
    fun buildPhoneEasyFillHtml(
        shopName: String,
        currency: String = "LKR",
        categories: List<String> = UnitUtils.DEFAULT_CATEGORIES
    ): ByteArray {
        val cleanShop = escHtml(shopName.ifBlank { "BILLQIVA Shop" })
        val cleanCur = escHtml(currency.ifBlank { "LKR" })
        val catList = (categories.filter { it != "All" && it.isNotBlank() } + UnitUtils.DEFAULT_CATEGORIES)
            .distinctBy { it.lowercase() }
        val catJsArray = catList.joinToString(",") { "\"${escJs(it)}\"" }

        val html = """<!DOCTYPE html>
<html lang="si">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
<title>BILLQIVA Phone Product Fill Form — $cleanShop</title>
<style>
  :root { --blue:#1d4ed8; --blue-dark:#1e3a8a; --green:#059669; --bg:#f1f5f9; --card:#ffffff; --text:#0f172a; --muted:#64748b; --border:#cbd5e1; }
  * { box-sizing:border-box; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Noto Sans Sinhala',sans-serif; }
  body { margin:0; background:var(--bg); color:var(--text); padding:12px 12px 110px; }
  .hero { background:linear-gradient(135deg,#1d4ed8,#1e3a8a); color:#fff; border-radius:18px; padding:16px; margin-bottom:12px; box-shadow:0 8px 20px rgba(29,78,216,.2); }
  .hero h1 { margin:0 0 4px; font-size:19px; font-weight:800; }
  .hero p { margin:0; font-size:12.5px; opacity:.92; line-height:1.45; }
  .steps { background:#eff6ff; border:1px solid #bfdbfe; border-radius:14px; padding:12px; margin-bottom:12px; font-size:12.5px; color:#1e3a8a; line-height:1.5; }
  .toolbar { display:flex; gap:8px; margin-bottom:12px; flex-wrap:wrap; }
  .btn { border:none; border-radius:12px; padding:10px 14px; font-weight:800; font-size:13.5px; cursor:pointer; display:inline-flex; align-items:center; justify-content:center; gap:6px; }
  .btn-blue { background:var(--blue); color:#fff; }
  .btn-green { background:var(--green); color:#fff; }
  .btn-outline { background:#fff; color:var(--text); border:1.5px solid var(--border); }
  .btn-red { background:#fef2f2; color:#dc2626; border:1px solid #fecaca; padding:6px 10px; font-size:12px; }
  .card { background:var(--card); border:1.5px solid #e2e8f0; border-radius:16px; padding:14px; margin-bottom:12px; box-shadow:0 2px 8px rgba(15,23,42,.04); }
  .card-head { display:flex; justify-content:space-between; align-items:center; margin-bottom:10px; }
  .badge { background:#dbeafe; color:#1e40af; padding:3px 10px; border-radius:999px; font-size:12px; font-weight:800; }
  .grid2 { display:grid; grid-template-columns:1fr 1fr; gap:8px; }
  .field { margin-bottom:8px; }
  label { display:block; font-size:11.5px; font-weight:700; color:var(--muted); margin-bottom:3px; }
  input, select { width:100%; padding:10px 11px; border:1.5px solid var(--border); border-radius:11px; font-size:15px; background:#fff; color:var(--text); }
  input:focus, select:focus { outline:none; border-color:var(--blue); box-shadow:0 0 0 3px rgba(29,78,216,.12); }
  .row-bc { display:flex; gap:6px; }
  .row-bc input { flex:1; }
  .sticky-bar { position:fixed; left:0; right:0; bottom:0; background:#fff; border-top:1.5px solid #e2e8f0; padding:10px 12px; display:flex; gap:8px; box-shadow:0 -6px 20px rgba(15,23,42,.08); z-index:99; }
  .sticky-bar .btn { flex:1; padding:13px 12px; font-size:14.5px; border-radius:14px; }
  .toast { position:fixed; top:14px; left:50%; transform:translateX(-50%); background:#0f172a; color:#fff; padding:10px 16px; border-radius:999px; font-size:13px; font-weight:700; display:none; z-index:200; }
</style>
</head>
<body>
<div id="toast" class="toast"></div>
<div class="hero">
  <h1>BILLQIVA Phone Product Fill ($cleanShop)</h1>
  <p>Excel නැතුව Phone එකෙන්ම බඩු ටික පහසුවෙන් Type කරලා එක පාර BILLQIVA App එකට Import කරගන්න!</p>
</div>

<div class="steps">
  <strong>භාවිතා කරන ආකාරය / Quick Guide:</strong><br/>
  1️⃣ පහළින් භාණ්ඩ වල නම, මිල, ඒකකය (kg/pcs/l) හා තොගය Type කරන්න.<br/>
  2️⃣ <strong>+ ඊළඟ භාණ්ඩය (+ Next)</strong> ඔබලා ඕන තරම් බඩු ඇඩ් කරන්න (Auto-Save වෙනවා).<br/>
  3️⃣ ඉවර වුණාම කොළ පාට <strong>BILLQIVA File Save</strong> බටන් එක ඔබලා Download වෙන file එක BILLQIVA App → Inventory → Import තැනින් තෝරන්න!
</div>

<div class="toolbar">
  <span class="badge" id="countBadge">0 Items Ready</span>
  <button type="button" class="btn btn-outline" style="padding:6px 11px;font-size:12px;" onclick="clearSamples()">Clear All / හිස් කරන්න</button>
</div>

<div id="itemsContainer"></div>

<div class="sticky-bar">
  <button type="button" class="btn btn-blue" onclick="addItem()">+ Next Item / ඊළඟ</button>
  <button type="button" class="btn btn-green" onclick="downloadReadyFile()">✓ Save for BILLQIVA</button>
</div>

<script>
const CATEGORIES = [$catJsArray];
const UNITS = ['pcs','kg','g','l','ml','m','cm','pkt','box','btl','tin','doz'];
const STORAGE_KEY = 'zelvo_phone_bulk_fill_v1';
const SAMPLES = [
  { name: 'Keeri Samba Rice (කීරි සම්බා 1kg)', sell: '260', cost: '230', ws: '245', unit: 'kg', stock: '50', minStock: '10', category: 'Groceries', barcode: '4791000000019', brand: 'Araliya', supplier: '' },
  { name: 'Sunlight Soap 115g', sell: '155', cost: '135', ws: '145', unit: 'pcs', stock: '60', minStock: '12', category: 'Personal Care', barcode: '4791000000040', brand: 'Unilever', supplier: '' }
];

let items = [];
try {
  const saved = localStorage.getItem(STORAGE_KEY);
  items = saved ? JSON.parse(saved) : JSON.parse(JSON.stringify(SAMPLES));
  if (!Array.isArray(items) || items.length === 0) items = JSON.parse(JSON.stringify(SAMPLES));
} catch (e) {
  items = JSON.parse(JSON.stringify(SAMPLES));
}

function showToast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg;
  t.style.display = 'block';
  clearTimeout(window.__tt);
  window.__tt = setTimeout(() => { t.style.display = 'none'; }, 2600);
}

function saveLocal() {
  try { localStorage.setItem(STORAGE_KEY, JSON.stringify(items)); } catch (e) {}
  const valid = items.filter(x => (x.name || '').trim().length > 0).length;
  document.getElementById('countBadge').textContent = valid + ' Items Ready';
}

function genEan13(idx) {
  const base = '20' + String(Date.now() + idx * 137).slice(-10).padStart(10, '0');
  let sum = 0;
  for (let i = 0; i < 12; i++) sum += Number(base[i]) * (i % 2 === 0 ? 1 : 3);
  const check = (10 - (sum % 10)) % 10;
  return base + String(check);
}

function escAttr(v) {
  return String(v || '').replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;').replace(/>/g,'&gt;');
}

function updateField(idx, key, val) {
  items[idx][key] = val;
  saveLocal();
}

function removeItem(idx) {
  items.splice(idx, 1);
  if (items.length === 0) addItem(false);
  else { saveLocal(); render(); }
}

function clearSamples() {
  if (!confirm('Clear all rows and start fresh?')) return;
  items = [{ name:'', sell:'', cost:'', ws:'', unit:'pcs', stock:'', minStock:'5', category: CATEGORIES[0] || 'General', barcode:'', brand:'', supplier:'' }];
  saveLocal();
  render();
}

function addItem(scroll = true) {
  const prevCat = items.length > 0 ? items[items.length - 1].category : (CATEGORIES[0] || 'General');
  items.push({ name:'', sell:'', cost:'', ws:'', unit:'pcs', stock:'', minStock:'5', category: prevCat, barcode:'', brand:'', supplier:'' });
  saveLocal();
  render();
  if (scroll) {
    setTimeout(() => {
      window.scrollTo({ top: document.body.scrollHeight, behavior: 'smooth' });
      const el = document.getElementById('name_' + (items.length - 1));
      if (el) el.focus();
    }, 60);
  }
}

function autoBarcode(idx) {
  items[idx].barcode = genEan13(idx);
  saveLocal();
  render();
}

function render() {
  const box = document.getElementById('itemsContainer');
  box.innerHTML = items.map((it, idx) => {
    const catOpts = Array.from(new Set([it.category || 'General', ...CATEGORIES])).map(c =>
      '<option value="' + escAttr(c) + '"' + (c === it.category ? ' selected' : '') + '>' + escAttr(c) + '</option>'
    ).join('');
    const unitOpts = UNITS.map(u =>
      '<option value="' + u + '"' + (u === (it.unit || 'pcs') ? ' selected' : '') + '>' + u + '</option>'
    ).join('');
    return '<div class="card">' +
      '<div class="card-head"><span class="badge">Item #' + (idx + 1) + '</span>' +
      '<button type="button" class="btn btn-red" onclick="removeItem(' + idx + ')">Remove</button></div>' +
      '<div class="field"><label>Product Name / භාණ්ඩයේ නම *</label>' +
      '<input id="name_' + idx + '" placeholder="e.g. Keeri Samba 1kg" value="' + escAttr(it.name) + '" oninput="updateField(' + idx + ',\'name\',this.value)" /></div>' +
      '<div class="grid2">' +
        '<div class="field"><label>Selling Price ($cleanCur) *</label>' +
        '<input type="number" step="0.01" inputmode="decimal" placeholder="260" value="' + escAttr(it.sell) + '" oninput="updateField(' + idx + ',\'sell\',this.value)" /></div>' +
        '<div class="field"><label>Purchase Cost ($cleanCur)</label>' +
        '<input type="number" step="0.01" inputmode="decimal" placeholder="230" value="' + escAttr(it.cost) + '" oninput="updateField(' + idx + ',\'cost\',this.value)" /></div>' +
      '</div>' +
      '<div class="grid2">' +
        '<div class="field"><label>Unit / ඒකකය</label><select onchange="updateField(' + idx + ',\'unit\',this.value)">' + unitOpts + '</select></div>' +
        '<div class="field"><label>Stock Qty / තොගය</label>' +
        '<input type="number" step="0.01" inputmode="decimal" placeholder="50" value="' + escAttr(it.stock) + '" oninput="updateField(' + idx + ',\'stock\',this.value)" /></div>' +
      '</div>' +
      '<div class="grid2">' +
        '<div class="field"><label>Category / වර්ගය</label><select onchange="updateField(' + idx + ',\'category\',this.value)">' + catOpts + '</select></div>' +
        '<div class="field"><label>Wholesale Price</label>' +
        '<input type="number" step="0.01" inputmode="decimal" placeholder="Optional" value="' + escAttr(it.ws) + '" oninput="updateField(' + idx + ',\'ws\',this.value)" /></div>' +
      '</div>' +
      '<div class="field"><label>Barcode (Optional)</label><div class="row-bc">' +
        '<input placeholder="Scan or tap Auto" value="' + escAttr(it.barcode) + '" oninput="updateField(' + idx + ',\'barcode\',this.value)" />' +
        '<button type="button" class="btn btn-outline" style="padding:8px 11px;font-size:12px;" onclick="autoBarcode(' + idx + ')">Auto EAN</button>' +
      '</div></div>' +
    '</div>';
  }).join('');
  saveLocal();
}

function csvEsc(v) { return '"' + String(v || '').replace(/"/g, '""') + '"'; }

function downloadReadyFile() {
  const valid = items.filter(x => (x.name || '').trim().length > 0);
  if (valid.length === 0) {
    showToast('Please enter at least 1 product name!');
    return;
  }
  const headers = ['Product Name','Barcode','Category','Unit','Selling Price','Purchase Cost','Wholesale Price','Stock Qty','Min Stock','Brand','SKU','Supplier'];
  const lines = [headers.map(csvEsc).join(',')];
  valid.forEach(it => {
    lines.push([
      it.name.trim(),
      (it.barcode || '').trim(),
      (it.category || 'General').trim(),
      (it.unit || 'pcs').trim(),
      (it.sell || '0').trim(),
      (it.cost || '0').trim(),
      (it.ws || '0').trim(),
      (it.stock || '0').trim(),
      (it.minStock || '5').trim(),
      (it.brand || '').trim(),
      '',
      (it.supplier || '').trim()
    ].map(csvEsc).join(','));
  });
  const csvContent = '\uFEFF' + lines.join('\r\n');
  const fileName = 'BILLQIVA-Phone-Products-' + valid.length + '.csv';
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 1500);
  showToast('Saved ' + valid.length + ' products! Now import ' + fileName + ' in BILLQIVA ✓');
}

render();
</script>
</body>
</html>"""
        return html.toByteArray(Charsets.UTF_8)
    }

    // =========================================================================
    // TUITION STUDENTS — BULK IMPORT (.xlsx / .csv) & SEPARATE SAMPLE TEMPLATES
    // =========================================================================

    data class StudentImportRow(
        val name: String,
        val studentCode: String = "",
        val grade: String = "",
        val classNames: List<String> = emptyList(),
        val parentName: String = "",
        val parentPhone: String = "",
        val phone: String = "",
        val schoolName: String = "",
        val feeConcessionPercent: Double = 0.0,
        val notes: String = ""
    )

    data class StudentImportParseResult(
        val rows: List<StudentImportRow>,
        val skipped: Int,
        val errors: List<String>
    )

    fun parseStudentsFromBytes(bytes: ByteArray, fileName: String = ""): StudentImportParseResult {
        if (bytes.isEmpty()) return StudentImportParseResult(emptyList(), 0, listOf("Selected file is empty."))
        val rawRows = if (isZipBytes(bytes) || fileName.lowercase().endsWith(".xlsx")) {
            runCatching { parseXlsxToRows(bytes) }.getOrElse { err ->
                return StudentImportParseResult(emptyList(), 0, listOf("Could not read Excel (.xlsx): ${err.localizedMessage ?: "Invalid format"}"))
            }
        } else {
            CsvCodec.parseRawCsvToRows(bytes.toString(Charsets.UTF_8))
        }
        return parseStudentRecords(rawRows)
    }

    fun parseStudentRecords(rawRecords: List<List<String>>): StudentImportParseResult {
        val records = rawRecords.filter { row -> row.any { it.isNotBlank() } }
        if (records.isEmpty()) return StudentImportParseResult(emptyList(), 0, listOf("File is empty."))

        val headerRowIdx = records.indexOfFirst { row ->
            val lower = row.map { it.trim().lowercase() }
            lower.any { cell ->
                cell == "student name" || cell == "member name" || cell == "employee name" || cell == "staff name" || cell == "worker name" ||
                    cell == "name" || cell == "full name" || cell.contains("student name") || cell.contains("employee name") ||
                    cell.contains("ළමයා") || cell.contains("සේවක") || cell == "නම"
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

        val iName = col("employee name", "staff name", "worker name", "student name", "member name", "full name", "name", "සේවක නම", "ළමයාගේ නම", "සිසුවාගේ නම", "නම")
        if (iName < 0) {
            return StudentImportParseResult(
                emptyList(),
                (records.size - 1).coerceAtLeast(0),
                listOf("Missing 'Name' column (e.g. Employee Name / Student Name). Please use the BILLQIVA sample template.")
            )
        }
        val iCode = col("emp no", "emp id", "employee id", "employee no", "epf no", "epf", "staff id", "student id", "student code", "member id", "id code", "barcode", "index no", "admission no", "code", "id")
        val iGrade = col("designation", "role", "job title", "position", "grade", "batch", "year", "තනතුර", "ශ්‍රේණිය")
        val iClass = col("department", "dept", "shift", "team", "site", "line", "class name", "classes", "class", "subject", "plan", "enrolled", "අංශය", "පන්තිය")
        val iParentName = col("emergency contact", "emergency name", "parent name", "guardian name", "parent", "guardian", "දෙමාපිය නම")
        val iParentPhone = col("emergency phone", "parent phone", "parent whatsapp", "guardian phone", "whatsapp", "දෙමාපිය දුරකථන")
        val iPhone = col("phone", "mobile", "student phone", "tel", "contact", "දුරකථන")
        val iSchool = col("nic", "nic no", "id number", "school name", "school", "institute", "පාසල")
        val iCard = col("fee card", "card type", "concession", "discount", "කාඩ්")
        val iNotes = col("notes", "note", "remarks", "address", "සටහන්")

        fun parseConcession(raw: String): Double {
            val v = raw.trim().lowercase()
            if (v.isEmpty()) return 0.0
            return when {
                v.contains("free") || v.contains("නොමිලේ") -> 100.0
                v.contains("half") || v.contains("භාග") -> 50.0
                v.contains("full") -> 0.0
                else -> v.replace("%", "").trim().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
            }
        }

        val parsed = mutableListOf<StudentImportRow>()
        var skipped = 0
        for (idx in (headerRowIdx + 1) until records.size) {
            val r = records[idx]
            fun str(c: Int): String = if (c in r.indices) r[c].trim() else ""
            val name = str(iName)
            if (name.isBlank()) {
                skipped++
                continue
            }
            val classList = str(iClass)
                .split(",", ";", "|")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val pPhone = str(iParentPhone)
            val sPhone = str(iPhone)
            parsed += StudentImportRow(
                name = name.take(120),
                studentCode = str(iCode).take(40),
                grade = str(iGrade).take(50),
                classNames = classList,
                parentName = str(iParentName).take(100),
                parentPhone = pPhone.take(30),
                phone = sPhone.ifBlank { pPhone }.take(30),
                schoolName = str(iSchool).take(120),
                feeConcessionPercent = parseConcession(str(iCard)),
                notes = str(iNotes).take(250)
            )
        }
        return StudentImportParseResult(parsed, skipped, emptyList())
    }

    fun buildExcelStudentTemplateXlsx(classNames: List<String> = emptyList()): ByteArray {
        val c1 = classNames.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "Grade 11 Mathematics"
        val c2 = classNames.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Grade 11 Science"
        val headers = listOf(
            "Student Name",
            "Student ID",
            "Grade",
            "Class Name",
            "Parent Name",
            "Parent Phone",
            "Student Phone",
            "School",
            "Fee Card",
            "Notes"
        )
        val sampleRows = listOf(
            listOf("Kavindu Perera (කවිඳු පෙරේරා)", "", "Grade 11 (O/L)", c1, "Mr. Sunil Perera", "0771234567", "0771234567", "Royal College", "Full Fee", ""),
            listOf("Nethmi Fernando (නෙත්මි ප්‍රනාන්දු)", "", "Grade 11 (O/L)", "$c1, $c2", "Mrs. Kumari Fernando", "0712345678", "", "Visakha Vidyalaya", "Half Card (50%)", "Sibling discount"),
            listOf("Dinithi Silva (දිනිති සිල්වා)", "ST2001", "Grade 11 (O/L)", c1, "Mr. Ruwan Silva", "0763456789", "0763456789", "Ananda Balika", "Free Card (100%)", "Scholarship"),
            listOf("Tharindu Jayasinghe", "", "2027 A/L", c2, "Mrs. Malani", "0784567890", "", "Nalanda College", "Full Fee", "")
        )
        val guideRows = listOf(
            listOf("Student Name*", "Required (අනිවාර්යයි)", "සිසුවාගේ නම English හෝ සිංහලෙන් ලියන්න."),
            listOf("Student ID", "Optional", "හිස්ව තැබුවොත් BILLQIVA මගින් ST1001, ST1002... ඉබේම සාදයි."),
            listOf("Grade", "Optional", "උදා: Grade 10 (O/L), Grade 11 (O/L), 2027 A/L"),
            listOf("Class Name", "Recommended", "පන්ති නම (පන්ති කිහිපයක් නම් කොමා ',' දමා ලියන්න). නැති පන්ති BILLQIVA auto සාදයි!"),
            listOf("Parent Phone", "Recommended", "දෙමාපිය WhatsApp අංකය (0771234567) — ගාස්තු මතක් කිරීම් සඳහා."),
            listOf("Fee Card", "Optional", "Full Fee / Half Card (50%) / Free Card (100%) හෝ 0–100 අගයක්.")
        )
        return writeMultiSheetXlsx(
            listOf(
                XlsxSheet("Students", headers, sampleRows),
                XlsxSheet("Guide (උපදෙස්)", listOf("Column", "Status", "Instructions (සිංහල උපදෙස්)"), guideRows)
            )
        )
    }

    fun buildExcelEmployeeTemplateXlsx(departmentNames: List<String> = emptyList()): ByteArray {
        val d1 = departmentNames.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "Administration"
        val d2 = departmentNames.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Operations"
        val headers = listOf(
            "Employee Name",
            "Emp No",
            "Department",
            "Designation",
            "Phone",
            "NIC",
            "Emergency Contact",
            "Emergency Phone",
            "Notes"
        )
        val sampleRows = listOf(
            listOf("Kasun Perera", "EMP001", d1, "Manager", "0771234567", "901234567V", "Mrs. Perera", "0777654321", ""),
            listOf("Nimali Silva", "EMP002", d1, "Accounts Clerk", "0712345678", "956781234V", "", "", ""),
            listOf("Ruwan Bandara", "", d2, "Supervisor", "0763456789", "199212345678", "", "", "Day Shift"),
            listOf("Saman Kumara", "", d2, "Operator", "0784567890", "", "", "", "")
        )
        val guideRows = listOf(
            listOf("Employee Name*", "Required (අනිවාර්යයි)", "සේවකයාගේ නම English හෝ සිංහලෙන් ලියන්න."),
            listOf("Emp No", "Optional", "EPF / සේවක අංකය. හිස්ව තැබුවොත් EMP1001, EMP1002... ඉබේම සාදයි."),
            listOf("Department", "Recommended", "අංශය / Shift නම. නැති Departments BILLQIVA මගින් auto සාදයි!"),
            listOf("Designation", "Optional", "තනතුර (උදා: Manager, Supervisor, Operator, Clerk, Driver)."),
            listOf("Phone", "Recommended", "සේවකයාගේ දුරකථන / WhatsApp අංකය."),
            listOf("NIC", "Optional", "ජාතික හැඳුනුම්පත් අංකය (NIC).")
        )
        return writeMultiSheetXlsx(
            listOf(
                XlsxSheet("Employees", headers, sampleRows),
                XlsxSheet("Guide", listOf("Column", "Status", "Instructions"), guideRows)
            )
        )
    }

    // =========================================================================
    // COMPANY ATTENDANCE — PRE-FILLED TEMPLATE (.xlsx) & BULK IMPORT (.xlsx/.csv)
    // =========================================================================

    data class AttendanceImportRow(
        val dateKey: String,
        val empCode: String,
        val empName: String,
        val department: String = "",
        val shiftNo: Int = 1,
        val shiftLabel: String = "",
        val status: String = CompanyAttendanceHelpers.STATUS_PRESENT,
        val checkIn: String = "",
        val checkOut: String = "",
        val otHours: Double = 0.0,
        val remark: String = ""
    )

    data class AttendanceImportParseResult(
        val rows: List<AttendanceImportRow>,
        val skipped: Int,
        val errors: List<String>
    )

    /**
     * Generates a pre-filled Attendance Excel (.xlsx) template already populated with the
     * company's existing employees, Emp Nos, Departments, Designations, and default Shifts.
     */
    fun buildPreFilledAttendanceTemplateXlsx(
        companyName: String,
        dateKey: String,
        employees: List<com.lankapos.app.data.local.TuitionStudentEntity>,
        departments: List<com.lankapos.app.data.local.TuitionClassEntity>
    ): ByteArray {
        val deptMap = departments.associateBy { it.id }
        val headers = listOf(
            "Date (YYYY-MM-DD)",
            "Emp No",
            "Employee Name",
            "Department",
            "Designation",
            "Shift No",
            "Shift",
            "Status (P/L/H/LV/A)",
            "Check-In",
            "Check-Out",
            "OT Hours",
            "Remarks"
        )
        val rows = if (employees.isNotEmpty()) {
            employees.map { emp ->
                val empDept = TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                    .firstOrNull()?.let { deptMap[it] }
                val defaultShift = empDept?.schedule?.takeIf { it.isNotBlank() }
                    ?: BusinessProfileCatalog.COMPANY_SHIFTS.first()
                listOf(
                    dateKey,
                    emp.studentCode,
                    emp.name,
                    empDept?.name.orEmpty(),
                    emp.grade,
                    "1",
                    defaultShift,
                    "P",
                    "08:30",
                    "17:00",
                    "0",
                    ""
                )
            }
        } else {
            val d1 = departments.firstOrNull()?.name ?: "Operations"
            val s1 = departments.firstOrNull()?.schedule?.ifBlank { BusinessProfileCatalog.COMPANY_SHIFTS.first() }
                ?: BusinessProfileCatalog.COMPANY_SHIFTS.first()
            listOf(
                listOf(dateKey, "EMP1001", "Sample Employee 1", d1, "Staff", "1", s1, "P", "08:30", "17:00", "0", ""),
                listOf(dateKey, "EMP1002", "Sample Employee 2", d1, "Supervisor", "1", s1, "L", "08:50", "17:30", "1.5", "Traffic")
            )
        }
        val guideRows = listOf(
            listOf("Company", companyName.ifBlank { "BILLQIVA Company" }),
            listOf("Date (YYYY-MM-DD)", "Use YYYY-MM-DD format (e.g. $dateKey). You can copy rows for multiple dates or shifts."),
            listOf("Emp No / Employee Name", "Pre-filled from your app. Keep Emp No matching your employees for automatic linking."),
            listOf("Shift No", "Use 1 for normal shift, 2 or 3 when an employee works multiple shifts on the same day."),
            listOf("Status (P/L/H/LV/A)", "P = Present, L = Late, H = Half Day, LV = Leave, A = Absent."),
            listOf("Check-In / Check-Out", "24h format HH:mm (e.g. 08:30, 17:00). Optional."),
            listOf("OT Hours", "Number of overtime hours (e.g. 0, 1.5, 2)."),
            listOf("How to Import", "Edit & save this .xlsx file, then open BILLQIVA -> Attendance -> Monthly Sheet -> Import Attendance (.xlsx).")
        )
        return writeMultiSheetXlsx(
            listOf(
                XlsxSheet("Attendance", headers, rows, numericColumns = setOf(5, 10)),
                XlsxSheet("Guide", listOf("Field", "Instructions"), guideRows)
            )
        )
    }

    fun parseCompanyAttendanceFromBytes(bytes: ByteArray, fileName: String = ""): AttendanceImportParseResult {
        if (bytes.isEmpty()) return AttendanceImportParseResult(emptyList(), 0, listOf("Selected file is empty."))
        val rawRows = if (isZipBytes(bytes) || fileName.lowercase().endsWith(".xlsx")) {
            runCatching { parseXlsxToRows(bytes) }.getOrElse { err ->
                return AttendanceImportParseResult(emptyList(), 0, listOf("Could not read Excel (.xlsx): ${err.localizedMessage ?: "Invalid format"}"))
            }
        } else {
            CsvCodec.parseRawCsvToRows(bytes.toString(Charsets.UTF_8))
        }
        return parseCompanyAttendanceRecords(rawRows)
    }

    fun parseCompanyAttendanceRecords(rawRecords: List<List<String>>): AttendanceImportParseResult {
        val records = rawRecords.filter { row -> row.any { it.isNotBlank() } }
        if (records.isEmpty()) return AttendanceImportParseResult(emptyList(), 0, listOf("File is empty."))

        val headerIdx = records.indexOfFirst { row ->
            val lower = row.map { it.trim().lowercase() }
            lower.any { it.contains("emp no") || it.contains("employee") || it.contains("status") } &&
                lower.any { it.contains("date") || it.contains("status") }
        }.let { if (it >= 0) it else 0 }

        val header = records[headerIdx].map { it.trim().lowercase() }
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

        val iDate = col("date (yyyy-mm-dd)", "date", "day")
        val iCode = col("emp no", "emp id", "employee id", "employee no", "code", "epf")
        val iName = col("employee name", "staff name", "worker name", "name")
        val iDept = col("department", "dept", "team", "site")
        val iShiftNo = col("shift no", "shift #", "shift number")
        val iShiftLabel = col("shift", "working hours", "schedule")
        val iStatus = col("status (p/l/h/lv/a)", "status", "attendance")
        val iIn = col("check-in", "check in", "in time", "in")
        val iOut = col("check-out", "check out", "out time", "out")
        val iOt = col("ot hours", "ot", "overtime")
        val iRemark = col("remarks", "remark", "notes", "note")

        if (iStatus < 0 || (iCode < 0 && iName < 0)) {
            return AttendanceImportParseResult(
                emptyList(),
                (records.size - 1).coerceAtLeast(0),
                listOf("Missing required columns (Emp No / Employee Name & Status). Please use the BILLQIVA Attendance Template.")
            )
        }

        val todayFallback = TuitionHelpers.todayDateKey()
        val parsed = mutableListOf<AttendanceImportRow>()
        var skipped = 0

        for (rIdx in (headerIdx + 1) until records.size) {
            val row = records[rIdx]
            fun str(c: Int): String = if (c in row.indices) row[c].trim() else ""
            val code = str(iCode).uppercase()
            val name = str(iName)
            if (code.isBlank() && name.isBlank()) {
                skipped++
                continue
            }
            val parsedStatus = CompanyAttendanceHelpers.parseStatusInput(str(iStatus))
            if (parsedStatus == null) {
                skipped++
                continue
            }
            val rawDate = normalizeAttendanceDateKey(str(iDate), todayFallback)
            val shiftNo = str(iShiftNo).toDoubleOrNull()?.toInt()?.coerceIn(1, 9) ?: 1
            val shiftLabel = if (iShiftLabel >= 0 && iShiftLabel != iShiftNo) str(iShiftLabel).take(60) else ""
            val ot = str(iOt).replace("h", "", true).trim().toDoubleOrNull()?.coerceIn(0.0, 24.0) ?: 0.0
            parsed += AttendanceImportRow(
                dateKey = rawDate,
                empCode = code.take(40),
                empName = name.take(120),
                department = str(iDept).take(80),
                shiftNo = shiftNo,
                shiftLabel = shiftLabel,
                status = parsedStatus,
                checkIn = str(iIn).take(16),
                checkOut = str(iOut).take(16),
                otHours = ot,
                remark = str(iRemark).take(140)
            )
        }
        return AttendanceImportParseResult(parsed, skipped, emptyList())
    }

    private fun normalizeAttendanceDateKey(raw: String, fallback: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return fallback
        // Standard YYYY-MM-DD or YYYY/MM/DD
        val ymd = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})""").find(clean)
        if (ymd != null) {
            val y = ymd.groupValues[1].toIntOrNull() ?: return fallback
            val m = (ymd.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 12)
            val d = (ymd.groupValues[3].toIntOrNull() ?: 1).coerceIn(1, 31)
            return "%04d-%02d-%02d".format(y, m, d)
        }
        // DD/MM/YYYY or DD-MM-YYYY
        val dmy = Regex("""^(\d{1,2})[-/](\d{1,2})[-/](\d{4})""").find(clean)
        if (dmy != null) {
            val d = (dmy.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 31)
            val m = (dmy.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 12)
            val y = dmy.groupValues[3].toIntOrNull() ?: return fallback
            return "%04d-%02d-%02d".format(y, m, d)
        }
        // Excel numeric serial date (days since 1899-12-30)
        val serial = clean.toDoubleOrNull()
        if (serial != null && serial in 30000.0..80000.0) {
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                set(1899, java.util.Calendar.DECEMBER, 30, 0, 0, 0)
                add(java.util.Calendar.DAY_OF_YEAR, serial.toInt())
            }
            return "%04d-%02d-%02d".format(
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            )
        }
        return fallback
    }

    fun buildPhoneCompactStudentTemplateXlsx(classNames: List<String> = emptyList()): ByteArray {
        val c1 = classNames.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "Grade 11 Mathematics"
        val headers = listOf("Student Name", "Grade", "Class Name", "Parent Phone", "Fee Card")
        val sampleRows = listOf(
            listOf("Kavindu Perera", "Grade 11 (O/L)", c1, "0771234567", "Full Fee"),
            listOf("Nethmi Fernando", "Grade 11 (O/L)", c1, "0712345678", "Half Card"),
            listOf("Dinithi Silva", "Grade 11 (O/L)", c1, "0763456789", "Free Card")
        )
        return writeSingleSheetXlsx("Phone Students", headers, sampleRows)
    }

    fun buildPhoneEasyFillStudentsHtml(instituteName: String, classNames: List<String>): ByteArray {
        val classesJson = (classNames.filter { it.isNotBlank() }.ifEmpty { listOf("Grade 11 Mathematics", "Grade 11 Science", "O/L English") })
            .distinct()
            .joinToString(",") { "\"${escJs(it)}\"" }
        val gradesJson = BusinessProfileCatalog.TUITION_GRADES.joinToString(",") { "\"${escJs(it)}\"" }
        val safeShop = escHtml(instituteName.ifBlank { "BILLQIVA Academy" })

        val html = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>BILLQIVA — Phone Easy Student Fill</title>
<style>
  * { box-sizing: border-box; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
  body { margin: 0; background: #f1f5f9; color: #0f172a; padding-bottom: 92px; }
  .top { background: linear-gradient(135deg, #1d4ed8, #2563eb); color: #fff; padding: 16px; position: sticky; top: 0; z-index: 10; box-shadow: 0 2px 10px rgba(0,0,0,0.12); }
  .top h1 { margin: 0; font-size: 18px; font-weight: 800; }
  .top p { margin: 4px 0 0; font-size: 12px; opacity: 0.92; }
  .wrap { padding: 12px; max-width: 640px; margin: 0 auto; }
  .guide { background: #eff6ff; border: 1px solid #bfdbfe; border-radius: 12px; padding: 11px 12px; font-size: 12.5px; color: #1e3a8a; margin-bottom: 12px; line-height: 1.45; }
  .card { background: #fff; border: 1px solid #e2e8f0; border-radius: 14px; padding: 12px; margin-bottom: 10px; box-shadow: 0 1px 3px rgba(0,0,0,0.04); }
  .card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
  .badge { background: #dbeafe; color: #1d4ed8; font-weight: 800; font-size: 12px; padding: 3px 9px; border-radius: 999px; }
  .del { background: #fee2e2; color: #dc2626; border: none; border-radius: 8px; padding: 5px 10px; font-size: 12px; font-weight: 700; cursor: pointer; }
  label { display: block; font-size: 11px; font-weight: 700; color: #475569; margin: 6px 0 3px; }
  input, select { width: 100%; padding: 10px 11px; border: 1.5px solid #cbd5e1; border-radius: 10px; font-size: 14px; background: #fff; color: #0f172a; }
  input:focus, select:focus { outline: none; border-color: #2563eb; }
  .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .bar { position: fixed; left: 0; right: 0; bottom: 0; background: #fff; border-top: 1px solid #e2e8f0; padding: 10px 12px; display: flex; gap: 8px; z-index: 20; }
  .btn { flex: 1; padding: 13px 12px; border: none; border-radius: 12px; font-size: 14px; font-weight: 800; cursor: pointer; }
  .btn-add { background: #eff6ff; color: #1d4ed8; border: 1.5px solid #93c5fd; }
  .btn-save { background: #059669; color: #fff; flex: 1.4; }
  .toast { position: fixed; top: 72px; left: 50%; transform: translateX(-50%); background: #0f172a; color: #fff; padding: 9px 16px; border-radius: 999px; font-size: 12.5px; font-weight: 700; display: none; z-index: 30; }
</style>
</head>
<body>
<div class="top">
  <h1>🎓 $safeShop — Phone Student Fill</h1>
  <p>පෝන් එකෙන්ම සිසුන් ටික Fill කරලා එක පාර BILLQIVA ඇප් එකට Import කරන්න</p>
</div>
<div class="toast" id="toast"></div>
<div class="wrap">
  <div class="guide">
    <strong>භාවිතා කරන විදිහ:</strong><br>
    1. පහළ Default Class/Grade තෝරලා <strong>+ Next Student</strong> ඔබමින් සිසුන් ඇඩ් කරන්න.<br>
    2. <strong>Save Import File (.csv)</strong> ඔබන්න.<br>
    3. BILLQIVA ඇප් එකේ <strong>Students → Excel / Import</strong> වෙත ගොස් ඒ file එක තෝරන්න!
  </div>
  <div class="card">
    <div class="grid2">
      <div><label>Default Class</label><select id="defClass" onchange="applyDef()"></select></div>
      <div><label>Default Grade</label><select id="defGrade" onchange="applyDef()"></select></div>
    </div>
  </div>
  <div id="list"></div>
</div>
<div class="bar">
  <button class="btn btn-add" onclick="addRow()">+ Next Student</button>
  <button class="btn btn-save" onclick="downloadCsv()">Save Import File (<span id="cnt">0</span>)</button>
</div>
<script>
const CLASSES = [$classesJson];
const GRADES = [$gradesJson];
const CARDS = ['Full Fee','Half Card (50%)','Free Card (100%)'];
const defClassEl = document.getElementById('defClass');
const defGradeEl = document.getElementById('defGrade');
CLASSES.forEach(c => { const o = document.createElement('option'); o.value = c; o.textContent = c; defClassEl.appendChild(o); });
GRADES.forEach(g => { const o = document.createElement('option'); o.value = g; o.textContent = g; if (g.includes('11')) o.selected = true; defGradeEl.appendChild(o); });

let students = [
  { name:'', code:'', grade: defGradeEl.value, cls: defClassEl.value, parentName:'', parentPhone:'', school:'', card:'Full Fee' }
];
function esc(v){ return String(v||'').replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;'); }
function csvEsc(v){ return '"' + String(v||'').replace(/"/g,'""') + '"'; }
function showToast(m){ const t=document.getElementById('toast'); t.textContent=m; t.style.display='block'; setTimeout(()=>t.style.display='none',2800); }
function applyDef(){ if(students.length===1 && !students[0].name){ students[0].cls=defClassEl.value; students[0].grade=defGradeEl.value; render(); } }
function addRow(){
  students.push({ name:'', code:'', grade: defGradeEl.value, cls: defClassEl.value, parentName:'', parentPhone:'', school:'', card:'Full Fee' });
  render();
  setTimeout(()=>window.scrollTo({top:document.body.scrollHeight,behavior:'smooth'}),60);
}
function delRow(i){ if(students.length===1){ students[0].name=''; render(); return; } students.splice(i,1); render(); }
function upd(i,k,v){ students[i][k]=v; updateCount(); }
function updateCount(){ document.getElementById('cnt').textContent = students.filter(s=>(s.name||'').trim().length>0).length; }
function render(){
  const root=document.getElementById('list');
  root.innerHTML='';
  students.forEach((s,i)=>{
    const cOpts=Array.from(new Set([s.cls,...CLASSES])).map(c=>'<option value="'+esc(c)+'"'+(s.cls===c?' selected':'')+'>'+esc(c)+'</option>').join('');
    const gOpts=Array.from(new Set([s.grade,...GRADES])).map(g=>'<option value="'+esc(g)+'"'+(s.grade===g?' selected':'')+'>'+esc(g)+'</option>').join('');
    const kOpts=CARDS.map(k=>'<option value="'+esc(k)+'"'+(s.card===k?' selected':'')+'>'+esc(k)+'</option>').join('');
    const d=document.createElement('div'); d.className='card';
    d.innerHTML='<div class="card-head"><span class="badge">Student #'+(i+1)+'</span><button class="del" onclick="delRow('+i+')">Remove</button></div>'+
      '<label>Student Name *</label><input placeholder="e.g. Kavindu Perera" value="'+esc(s.name)+'" oninput="upd('+i+',\'name\',this.value)">'+
      '<div class="grid2"><div><label>Parent WhatsApp / Phone</label><input type="tel" placeholder="0771234567" value="'+esc(s.parentPhone)+'" oninput="upd('+i+',\'parentPhone\',this.value)"></div>'+
      '<div><label>Student ID (Auto if blank)</label><input placeholder="ST1001" value="'+esc(s.code)+'" oninput="upd('+i+',\'code\',this.value)"></div></div>'+
      '<div class="grid2"><div><label>Class</label><select onchange="upd('+i+',\'cls\',this.value)">'+cOpts+'</select></div>'+
      '<div><label>Grade</label><select onchange="upd('+i+',\'grade\',this.value)">'+gOpts+'</select></div></div>'+
      '<div class="grid2"><div><label>School</label><input placeholder="School name" value="'+esc(s.school)+'" oninput="upd('+i+',\'school\',this.value)"></div>'+
      '<div><label>Fee Card</label><select onchange="upd('+i+',\'card\',this.value)">'+kOpts+'</select></div></div>';
    root.appendChild(d);
  });
  updateCount();
}
function downloadCsv(){
  const valid=students.filter(s=>(s.name||'').trim().length>0);
  if(!valid.length){ showToast('Please enter at least 1 student name!'); return; }
  const hdr=['Student Name','Student ID','Grade','Class Name','Parent Name','Parent Phone','Student Phone','School','Fee Card','Notes'];
  const lines=[hdr.map(csvEsc).join(',')];
  valid.forEach(s=>lines.push([s.name.trim(),s.code.trim(),s.grade,s.cls,s.parentName,s.parentPhone.trim(),s.parentPhone.trim(),s.school.trim(),s.card,''].map(csvEsc).join(',')));
  const blob=new Blob(['\uFEFF'+lines.join('\r\n')],{type:'text/csv;charset=utf-8'});
  const fn='BILLQIVA-Phone-Students-'+valid.length+'.csv';
  const a=document.createElement('a'); a.href=URL.createObjectURL(blob); a.download=fn; document.body.appendChild(a); a.click();
  setTimeout(()=>{URL.revokeObjectURL(a.href);a.remove();},1500);
  showToast('Saved '+valid.length+' students! Import '+fn+' in BILLQIVA ✓');
}
render();
</script>
</body>
</html>"""
        return html.toByteArray(Charsets.UTF_8)
    }

    private fun firstChildText(parent: Element, tag: String): String {
        val nodes = parent.getElementsByTagName(tag)
        return if (nodes.length > 0) nodes.item(0).textContent.orEmpty() else ""
    }

    private fun parseColIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    internal fun colLetter(zeroBasedIndex: Int): String {
        var n = zeroBasedIndex + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun sanitizeSheetName(name: String, index: Int): String {
        val cleaned = name.replace(Regex("[\\\\/?*\\[\\]:]"), " ").trim().take(31)
        return cleaned.ifBlank { "Sheet$index" }
    }

    private fun escXml(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\t', '\n', '\r' -> sb.append(ch)
                else -> if (ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun escHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun escJs(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")
}
