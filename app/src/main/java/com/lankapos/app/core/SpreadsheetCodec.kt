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
    val footerRow: List<String>? = null
)

/**
 * Zero-dependency native Office Open XML (.xlsx) writer & reader,
 * plus separate sample templates for PC/Excel users and Mobile/Phone users.
 *
 * - Full UTF-8 support for English, Sinhala, and Tamil.
 * - Opens cleanly in Microsoft Excel, Google Sheets, WPS Office, LibreOffice, and Apple Numbers.
 * - Imports .xlsx, .csv, and .tsv files seamlessly.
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
            // Style 0 = normal, 1 = navy header (white bold), 2 = bold total row (light blue fill), 3 = bold text
            putText(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
                    """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
                    """<fonts count="3">""" +
                    """<font><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" +
                    """<font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" +
                    """</fonts>""" +
                    """<fills count="4">""" +
                    """<fill><patternFill patternType="none"/></fill>""" +
                    """<fill><patternFill patternType="gray125"/></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FF1D4ED8"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """<fill><patternFill patternType="solid"><fgColor rgb="FFEFF6FF"/><bgColor indexed="64"/></patternFill></fill>""" +
                    """</fills>""" +
                    """<borders count="2">""" +
                    """<border><left/><right/><top/><bottom/><diagonal/></border>""" +
                    """<border><left style="thin"><color rgb="FFCBD5E1"/></left><right style="thin"><color rgb="FFCBD5E1"/></right><top style="thin"><color rgb="FFCBD5E1"/></top><bottom style="thin"><color rgb="FFCBD5E1"/></bottom><diagonal/></border>""" +
                    """</borders>""" +
                    """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
                    """<cellXfs count="4">""" +
                    """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0"/>""" +
                    """<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>""" +
                    """<xf numFmtId="0" fontId="2" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1"/>""" +
                    """</cellXfs>""" +
                    """</styleSheet>"""
            )

            // Worksheets
            sheets.forEachIndexed { idx, sheet ->
                putText("xl/worksheets/sheet${idx + 1}.xml", buildSheetXml(sheet))
            }
        }
        return baos.toByteArray()
    }

    private fun buildSheetXml(sheet: XlsxSheet): String {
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
            (maxLen + 5).coerceIn(11, 44)
        }

        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        for (c in 0 until colCount) {
            sb.append("""<col min="${c + 1}" max="${c + 1}" width="${widths[c]}" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")

        var rowNum = 1
        fun appendRow(values: List<String>, styleIdx: Int, allowNumeric: Boolean) {
            sb.append("""<row r="$rowNum">""")
            for (c in values.indices) {
                val cellRef = "${colLetter(c)}$rowNum"
                val raw = values[c]
                val asNum = if (allowNumeric && c in sheet.numericColumns) {
                    raw.replace(",", "").trim().toDoubleOrNull()
                } else null
                if (asNum != null && asNum.isFinite()) {
                    sb.append("""<c r="$cellRef" s="$styleIdx"><v>${raw.replace(",", "").trim()}</v></c>""")
                } else {
                    sb.append("""<c r="$cellRef" t="inlineStr" s="$styleIdx"><is><t xml:space="preserve">${escXml(raw)}</t></is></c>""")
                }
            }
            sb.append("</row>")
            rowNum++
        }

        if (sheet.headers.isNotEmpty()) {
            appendRow(sheet.headers, styleIdx = 1, allowNumeric = false)
        }
        for (row in sheet.rows) {
            appendRow(row, styleIdx = 0, allowNumeric = true)
        }
        sheet.footerRow?.let { footer ->
            appendRow(footer, styleIdx = 2, allowNumeric = true)
        }

        sb.append("</sheetData></worksheet>")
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
     * Auto-detects .xlsx vs .csv / .tsv and parses product rows ready for ZELVO bulk import.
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
            listOf("How to Import", "Step", "Edit Sheet 1 'Products' -> Save .xlsx -> Open ZELVO -> Inventory -> Import / Templates -> Import File", "Products පිටුව පුරවා Save කර ZELVO ඇප් එකට Import කරන්න!")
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
        val cleanShop = escHtml(shopName.ifBlank { "ZELVO Shop" })
        val cleanCur = escHtml(currency.ifBlank { "LKR" })
        val catList = (categories.filter { it != "All" && it.isNotBlank() } + UnitUtils.DEFAULT_CATEGORIES)
            .distinctBy { it.lowercase() }
        val catJsArray = catList.joinToString(",") { "\"${escJs(it)}\"" }

        val html = """<!DOCTYPE html>
<html lang="si">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
<title>ZELVO Phone Product Fill Form — $cleanShop</title>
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
  <h1>ZELVO Phone Product Fill ($cleanShop)</h1>
  <p>Excel නැතුව Phone එකෙන්ම බඩු ටික පහසුවෙන් Type කරලා එක පාර ZELVO App එකට Import කරගන්න!</p>
</div>

<div class="steps">
  <strong>භාවිතා කරන ආකාරය / Quick Guide:</strong><br/>
  1️⃣ පහළින් භාණ්ඩ වල නම, මිල, ඒකකය (kg/pcs/l) හා තොගය Type කරන්න.<br/>
  2️⃣ <strong>+ ඊළඟ භාණ්ඩය (+ Next)</strong> ඔබලා ඕන තරම් බඩු ඇඩ් කරන්න (Auto-Save වෙනවා).<br/>
  3️⃣ ඉවර වුණාම කොළ පාට <strong>ZELVO File Save</strong> බටන් එක ඔබලා Download වෙන file එක ZELVO App → Inventory → Import තැනින් තෝරන්න!
</div>

<div class="toolbar">
  <span class="badge" id="countBadge">0 Items Ready</span>
  <button type="button" class="btn btn-outline" style="padding:6px 11px;font-size:12px;" onclick="clearSamples()">Clear All / හිස් කරන්න</button>
</div>

<div id="itemsContainer"></div>

<div class="sticky-bar">
  <button type="button" class="btn btn-blue" onclick="addItem()">+ Next Item / ඊළඟ</button>
  <button type="button" class="btn btn-green" onclick="downloadReadyFile()">✓ Save for ZELVO</button>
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
  const fileName = 'ZELVO-Phone-Products-' + valid.length + '.csv';
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 1500);
  showToast('Saved ' + valid.length + ' products! Now import ' + fileName + ' in ZELVO ✓');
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
