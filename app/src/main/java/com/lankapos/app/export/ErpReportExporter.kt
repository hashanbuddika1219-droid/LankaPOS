package com.lankapos.app.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.lankapos.app.core.Money
import com.lankapos.app.core.SpreadsheetCodec
import com.lankapos.app.core.XlsxSheet
import com.lankapos.app.data.local.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Real Microsoft Excel (.xlsx) & A4 PDF Exporter for Manufacturing ERP Reports and Job Sheets.
 * Saves directly to Downloads/BILLQIVA/ (Android 10+) and opens Android Share / Open chooser
 * so users can open in Excel / Google Sheets, send via WhatsApp, or Print immediately.
 */
object ErpReportExporter {
    private const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val MIME_PDF = "application/pdf"

    private fun todayTag(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun safeName(raw: String): String = raw.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "Company" }.take(28)

    private fun saveToDownloads(context: Context, fileName: String, bytes: ByteArray, mime: String): Boolean =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BILLQIVA")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    return@runCatching true
                }
            }
            false
        }.getOrDefault(false)

    private fun saveAndShare(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        mime: String,
        chooserTitle: String
    ): Result<String> = runCatching {
        val savedInDownloads = saveToDownloads(context, fileName, bytes, mime)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (savedInDownloads) "Saved to Downloads/BILLQIVA/$fileName" else "Ready to share: $fileName"
    }

    // ==================== SHEET BUILDERS ====================

    private fun buildJobsSheet(
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val headers = listOf(
            "Job No", "Order Type", "Status", "Start Date",
            "Planned Qty", "Unit", "Allowance %", "Issued", "Extra",
            "Returned", "Net Used", "Variance %", "Result"
        )
        var sumPlanned = 0.0
        var sumIssued = 0.0
        var sumExtra = 0.0
        var sumReturn = 0.0
        var sumNet = 0.0
        val rows = jobOrders.map { j ->
            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            sumPlanned += v.baseQty
            sumIssued += v.issuedQty
            sumExtra += v.extraRequestedQty
            sumReturn += v.returnedToWarehouseQty
            sumNet += v.netConsumedQty
            listOf(
                j.jobNumber,
                j.orderType,
                j.status.replace("_", " "),
                j.startDate,
                Money.formatQty(v.baseQty),
                j.unit,
                String.format(Locale.US, "%.1f", v.allowancePercent),
                Money.formatQty(v.issuedQty),
                Money.formatQty(v.extraRequestedQty),
                Money.formatQty(v.returnedToWarehouseQty),
                Money.formatQty(v.netConsumedQty),
                String.format(Locale.US, "%.1f", v.extraUsedPercent),
                when (v.statusColor) {
                    "RED" -> "OVER LIMIT"
                    "GREEN" -> "ON TARGET"
                    else -> "OPEN"
                }
            )
        }
        val footer = listOf(
            "TOTAL (${jobOrders.size} Jobs)", "", "", "",
            Money.formatQty(sumPlanned), "", "",
            Money.formatQty(sumIssued), Money.formatQty(sumExtra),
            Money.formatQty(sumReturn), Money.formatQty(sumNet), "", ""
        )
        return XlsxSheet(
            name = "1. Job Report",
            headers = headers,
            rows = rows,
            numericColumns = setOf(4, 6, 7, 8, 9, 10, 11),
            footerRow = footer
        )
    }

    private fun buildStockSheet(
        currency: String,
        items: List<ErpInventoryItemEntity>
    ): XlsxSheet {
        val active = items.filter { !it.isArchived }
        val headers = listOf(
            "Item Name", "Code", "Category", "Warehouse / Store",
            "Current Stock", "Unit", "Min Level", "Status",
            "Unit Cost ($currency)", "Stock Value ($currency)"
        )
        var totalValCents = 0L
        val rows = active.map { i ->
            val low = i.minStock > 0.0 && i.currentStock <= i.minStock
            val valCents = (i.currentStock * i.unitCostCents).toLong().coerceAtLeast(0L)
            totalValCents += valCents
            listOf(
                i.name,
                i.code,
                i.itemType,
                i.warehouseName.ifBlank { "General Store" },
                Money.formatQty(i.currentStock),
                i.unit,
                Money.formatQty(i.minStock),
                if (low) "LOW STOCK" else "OK",
                Money.formatPlain(i.unitCostCents),
                Money.formatPlain(valCents)
            )
        }
        val footer = listOf(
            "TOTAL (${active.size} Items)", "", "", "", "", "", "", "", "",
            Money.formatPlain(totalValCents)
        )
        return XlsxSheet(
            name = "2. Stock Report",
            headers = headers,
            rows = rows,
            numericColumns = setOf(4, 6, 8, 9),
            footerRow = footer
        )
    }

    private fun buildLossSheet(
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val headers = listOf(
            "Job No", "Start Date", "Planned Qty", "Unit",
            "Floor Loss", "Process Loss", "Samples", "Damaged", "Total Loss", "Loss %"
        )
        var sumFl = 0.0
        var sumPr = 0.0
        var sumSm = 0.0
        var sumDm = 0.0
        val rows = jobOrders.map { j ->
            val lns = jobLines.filter { it.jobOrderId == j.id }
            val fl = lns.sumOf { it.sweepingLossQty }
            val pr = lns.sumOf { it.processLossQty }
            val sm = lns.sumOf { it.sampleQty }
            val dm = lns.sumOf { it.damagedQty }
            val tot = fl + pr + sm + dm
            sumFl += fl; sumPr += pr; sumSm += sm; sumDm += dm
            val pct = if (j.plannedQty > 0.0) (tot / j.plannedQty) * 100.0 else 0.0
            listOf(
                j.jobNumber,
                j.startDate,
                Money.formatQty(j.plannedQty),
                j.unit,
                Money.formatQty(fl),
                Money.formatQty(pr),
                Money.formatQty(sm),
                Money.formatQty(dm),
                Money.formatQty(tot),
                String.format(Locale.US, "%.1f", pct)
            )
        }
        val footer = listOf(
            "TOTAL", "", "", "",
            Money.formatQty(sumFl), Money.formatQty(sumPr),
            Money.formatQty(sumSm), Money.formatQty(sumDm),
            Money.formatQty(sumFl + sumPr + sumSm + sumDm), ""
        )
        return XlsxSheet(
            name = "3. Loss & Wastage",
            headers = headers,
            rows = rows,
            numericColumns = setOf(2, 4, 5, 6, 7, 8, 9),
            footerRow = footer
        )
    }

    private fun buildCostSheet(
        currency: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val headers = listOf(
            "Job No", "Order Type", "Start Date",
            "Material ($currency)", "Labour ($currency)", "Packaging ($currency)",
            "Machine ($currency)", "Electricity ($currency)", "Other ($currency)",
            "Total Cost ($currency)", "Revenue ($currency)", "Profit / Loss ($currency)"
        )
        var sumMat = 0L; var sumLab = 0L; var sumPkg = 0L; var sumMac = 0L; var sumElec = 0L; var sumOth = 0L
        var sumTot = 0L; var sumRev = 0L; var sumPnl = 0L
        val rows = jobOrders.map { j ->
            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            sumMat += v.materialCostCents
            sumLab += j.labourCostCents
            sumPkg += j.packagingCostCents
            sumMac += j.machineCostCents
            sumElec += j.electricityCostCents
            sumOth += j.otherCostCents
            sumTot += v.totalCostCents
            sumRev += j.orderRevenueCents
            val pnl = v.profitOrLossCents
            if (pnl != null) sumPnl += pnl
            listOf(
                j.jobNumber,
                j.orderType,
                j.startDate,
                Money.formatPlain(v.materialCostCents),
                Money.formatPlain(j.labourCostCents),
                Money.formatPlain(j.packagingCostCents),
                Money.formatPlain(j.machineCostCents),
                Money.formatPlain(j.electricityCostCents),
                Money.formatPlain(j.otherCostCents),
                Money.formatPlain(v.totalCostCents),
                if (j.orderRevenueCents > 0L) Money.formatPlain(j.orderRevenueCents) else "",
                pnl?.let { Money.formatPlain(it) } ?: ""
            )
        }
        val footer = listOf(
            "TOTAL", "", "",
            Money.formatPlain(sumMat), Money.formatPlain(sumLab), Money.formatPlain(sumPkg),
            Money.formatPlain(sumMac), Money.formatPlain(sumElec), Money.formatPlain(sumOth),
            Money.formatPlain(sumTot), Money.formatPlain(sumRev), Money.formatPlain(sumPnl)
        )
        return XlsxSheet(
            name = "4. Cost & Profit",
            headers = headers,
            rows = rows,
            numericColumns = setOf(3, 4, 5, 6, 7, 8, 9, 10, 11),
            footerRow = footer
        )
    }

    // ==================== PUBLIC EXCEL EXPORTS ====================

    fun exportReportExcel(
        context: Context,
        companyName: String,
        currency: String,
        reportKey: String, // JOBS | STOCK | LOSS | COST | ALL
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>,
        items: List<ErpInventoryItemEntity>
    ): Result<String> {
        val sheets = when (reportKey) {
            "JOBS" -> listOf(buildJobsSheet(jobOrders, jobLines))
            "STOCK" -> listOf(buildStockSheet(currency, items))
            "LOSS" -> listOf(buildLossSheet(jobOrders, jobLines))
            "COST" -> listOf(buildCostSheet(currency, jobOrders, jobLines))
            else -> listOf(
                buildJobsSheet(jobOrders, jobLines),
                buildStockSheet(currency, items),
                buildLossSheet(jobOrders, jobLines),
                buildCostSheet(currency, jobOrders, jobLines)
            )
        }
        val tag = when (reportKey) {
            "JOBS" -> "Job-Report"
            "STOCK" -> "Stock-Report"
            "LOSS" -> "Loss-Report"
            "COST" -> "Cost-Profit-Report"
            else -> "Complete-4-Reports"
        }
        val fileName = "BILLQIVA-${safeName(companyName)}-$tag-${todayTag()}.xlsx"
        val bytes = SpreadsheetCodec.writeMultiSheetXlsx(sheets)
        return saveAndShare(context, fileName, bytes, MIME_XLSX, "Save / Share Excel Report (.xlsx)")
    }

    fun exportSingleJobExcel(
        context: Context,
        companyName: String,
        currency: String,
        job: ErpJobOrderEntity,
        lines: List<ErpJobLineEntity>
    ): Result<String> {
        val summary = ErpVarianceCalculator.compute(job, lines)
        val summarySheet = XlsxSheet(
            name = "Job Summary",
            headers = listOf("Field", "Value"),
            rows = listOf(
                listOf("Company", companyName),
                listOf("Job Number", job.jobNumber),
                listOf("Order Type", job.orderType),
                listOf("Status", job.status.replace("_", " ")),
                listOf("Start Date", job.startDate),
                listOf("Planned Quantity", "${Money.formatQty(summary.baseQty)} ${job.unit}"),
                listOf("Allowance %", "${summary.allowancePercent}%"),
                listOf("Total Issued", "${Money.formatQty(summary.issuedQty + summary.extraRequestedQty)} ${job.unit}"),
                listOf("Returned to Store", "${Money.formatQty(summary.returnedToWarehouseQty)} ${job.unit}"),
                listOf("Loss & Samples", "${Money.formatQty(summary.totalWastageAndSamplesQty)} ${job.unit}"),
                listOf("Net Consumed", "${Money.formatQty(summary.netConsumedQty)} ${job.unit}"),
                listOf("Variance Result", "${summary.statusColor} (${summary.extraUsedPercent}%)"),
                listOf("Total Cost ($currency)", Money.formatPlain(summary.totalCostCents)),
                listOf("Order Revenue ($currency)", if (job.orderRevenueCents > 0L) Money.formatPlain(job.orderRevenueCents) else "Not entered"),
                listOf("Profit / Loss ($currency)", summary.profitOrLossCents?.let { Money.formatPlain(it) } ?: "Not calculated")
            )
        )
        val sortedLines = lines.sortedBy { it.eventDate }
        val moveSheet = XlsxSheet(
            name = "Dated Movements",
            headers = listOf(
                "Date", "Step", "Item / Material", "Qty", "Return Qty",
                "Floor Loss", "Process Loss", "Samples", "Damaged",
                "Unit", "Warehouse", "Unit Cost ($currency)", "Status", "Notes"
            ),
            rows = sortedLines.map { l ->
                listOf(
                    l.eventDate,
                    l.stage.replace("_", " "),
                    l.itemName,
                    Money.formatQty(l.qty),
                    Money.formatQty(l.returnQty),
                    Money.formatQty(l.sweepingLossQty),
                    Money.formatQty(l.processLossQty),
                    Money.formatQty(l.sampleQty),
                    Money.formatQty(l.damagedQty),
                    l.unit,
                    l.warehouseName,
                    Money.formatPlain(l.unitCostCents),
                    l.approvalStatus,
                    l.remarks
                )
            },
            numericColumns = setOf(3, 4, 5, 6, 7, 8, 11)
        )
        val fileName = "BILLQIVA-Job-${safeName(job.jobNumber)}-${todayTag()}.xlsx"
        val bytes = SpreadsheetCodec.writeMultiSheetXlsx(listOf(summarySheet, moveSheet))
        return saveAndShare(context, fileName, bytes, MIME_XLSX, "Save / Share Job #${job.jobNumber} Excel (.xlsx)")
    }

    // ==================== PUBLIC A4 PDF EXPORTS ====================

    fun exportReportPdf(
        context: Context,
        companyName: String,
        currency: String,
        reportKey: String, // JOBS | STOCK | LOSS | COST
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>,
        items: List<ErpInventoryItemEntity>
    ): Result<String> {
        val title = when (reportKey) {
            "JOBS" -> "Job Orders & Variance Report"
            "STOCK" -> "Stock & Warehouse Report"
            "LOSS" -> "Loss & Wastage Report"
            else -> "Cost & Profit Report"
        }
        val headers: List<String>
        val colWidths: List<Float>
        val rows: List<List<String>>
        val kpiLine: String

        when (reportKey) {
            "JOBS" -> {
                val red = jobOrders.count { ErpVarianceCalculator.compute(it, jobLines.filter { l -> l.jobOrderId == it.id }).statusColor == "RED" }
                kpiLine = "Total Jobs: ${jobOrders.size}   |   On Target: ${jobOrders.size - red}   |   Over Limit (RED): $red"
                headers = listOf("Job No", "Type", "Planned", "Issued", "Return", "Net Used", "Result")
                colWidths = listOf(82f, 88f, 68f, 64f, 64f, 70f, 84f)
                rows = jobOrders.map { j ->
                    val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
                    listOf(
                        j.jobNumber,
                        j.orderType.take(15),
                        "${Money.formatQty(v.baseQty)} ${j.unit}",
                        Money.formatQty(v.issuedQty + v.extraRequestedQty),
                        Money.formatQty(v.returnedToWarehouseQty),
                        Money.formatQty(v.netConsumedQty),
                        if (v.statusColor == "RED") "OVER +${v.extraUsedPercent}%" else if (v.statusColor == "GREEN") "OK ${v.extraUsedPercent}%" else "OPEN"
                    )
                }
            }
            "STOCK" -> {
                val active = items.filter { !it.isArchived }
                val low = active.count { it.minStock > 0.0 && it.currentStock <= it.minStock }
                val totalVal = active.sumOf { (it.currentStock * it.unitCostCents).toLong().coerceAtLeast(0L) }
                kpiLine = "Items: ${active.size}   |   Low Stock Alerts: $low   |   Total Value: ${Money.format(totalVal, currency)}"
                headers = listOf("Item Name", "Category", "Store", "Stock", "Min", "Value ($currency)")
                colWidths = listOf(130f, 95f, 85f, 72f, 52f, 86f)
                rows = active.map { i ->
                    val valCents = (i.currentStock * i.unitCostCents).toLong().coerceAtLeast(0L)
                    listOf(
                        i.name.take(22),
                        i.itemType.take(16),
                        i.warehouseName.ifBlank { "General" }.take(14),
                        "${Money.formatQty(i.currentStock)} ${i.unit}",
                        Money.formatQty(i.minStock),
                        Money.formatPlain(valCents)
                    )
                }
            }
            "LOSS" -> {
                val fl = jobLines.sumOf { it.sweepingLossQty }
                val pr = jobLines.sumOf { it.processLossQty }
                val sm = jobLines.sumOf { it.sampleQty }
                val dm = jobLines.sumOf { it.damagedQty }
                kpiLine = "Total Loss: ${Money.formatQty(fl + pr + sm + dm)}   |   Floor: ${Money.formatQty(fl)}   |   Process: ${Money.formatQty(pr)}   |   Samples/Dmg: ${Money.formatQty(sm + dm)}"
                headers = listOf("Job No", "Date", "Floor", "Process", "Samples", "Damaged", "Total Loss")
                colWidths = listOf(90f, 75f, 65f, 68f, 68f, 68f, 86f)
                rows = jobOrders.map { j ->
                    val lns = jobLines.filter { it.jobOrderId == j.id }
                    val jFl = lns.sumOf { it.sweepingLossQty }
                    val jPr = lns.sumOf { it.processLossQty }
                    val jSm = lns.sumOf { it.sampleQty }
                    val jDm = lns.sumOf { it.damagedQty }
                    listOf(
                        j.jobNumber, j.startDate,
                        Money.formatQty(jFl), Money.formatQty(jPr),
                        Money.formatQty(jSm), Money.formatQty(jDm),
                        "${Money.formatQty(jFl + jPr + jSm + jDm)} ${j.unit}"
                    )
                }
            }
            else -> {
                val totCost = jobOrders.sumOf { ErpVarianceCalculator.compute(it, jobLines.filter { l -> l.jobOrderId == it.id }).totalCostCents }
                val totRev = jobOrders.sumOf { it.orderRevenueCents }
                kpiLine = "Total Cost: ${Money.format(totCost, currency)}   |   Total Revenue: ${Money.format(totRev, currency)}"
                headers = listOf("Job No", "Material", "Overheads", "Total Cost", "Revenue", "Profit/Loss")
                colWidths = listOf(80f, 88f, 88f, 88f, 88f, 88f)
                rows = jobOrders.map { j ->
                    val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
                    val ov = j.labourCostCents + j.packagingCostCents + j.machineCostCents + j.electricityCostCents + j.otherCostCents
                    listOf(
                        j.jobNumber,
                        Money.formatPlain(v.materialCostCents),
                        Money.formatPlain(ov),
                        Money.formatPlain(v.totalCostCents),
                        if (j.orderRevenueCents > 0L) Money.formatPlain(j.orderRevenueCents) else "-",
                        v.profitOrLossCents?.let { Money.formatPlain(it) } ?: "-"
                    )
                }
            }
        }

        val bytes = renderTablePdf(companyName, title, kpiLine, headers, colWidths, rows)
        val fileName = "BILLQIVA-${safeName(companyName)}-$reportKey-Report-${todayTag()}.pdf"
        return saveAndShare(context, fileName, bytes, MIME_PDF, "Print / Share $title (PDF)")
    }

    fun exportSingleJobPdf(
        context: Context,
        companyName: String,
        currency: String,
        job: ErpJobOrderEntity,
        lines: List<ErpJobLineEntity>
    ): Result<String> {
        val v = ErpVarianceCalculator.compute(job, lines)
        val kpi = "Planned: ${Money.formatQty(v.baseQty)} ${job.unit}  |  Issued: ${Money.formatQty(v.issuedQty + v.extraRequestedQty)}  |  Return: ${Money.formatQty(v.returnedToWarehouseQty)}  |  Net: ${Money.formatQty(v.netConsumedQty)} (${v.statusColor} ${v.extraUsedPercent}%)  |  Cost: ${Money.format(v.totalCostCents, currency)}"
        val headers = listOf("Date", "Step", "Material / Item", "Qty", "Loss", "Return", "Notes")
        val colWidths = listOf(68f, 84f, 128f, 58f, 52f, 54f, 76f)
        val rows = lines.sortedBy { it.eventDate }.map { l ->
            val loss = l.sweepingLossQty + l.processLossQty + l.sampleQty + l.damagedQty
            listOf(
                l.eventDate,
                l.stage.replace("_", " ").take(14),
                l.itemName.take(22),
                if (l.qty > 0.0) "${Money.formatQty(l.qty)} ${l.unit}" else "-",
                if (loss > 0.0) Money.formatQty(loss) else "-",
                if (l.returnQty > 0.0) Money.formatQty(l.returnQty) else "-",
                l.remarks.take(14)
            )
        }
        val bytes = renderTablePdf(companyName, "Job Sheet — #${job.jobNumber} (${job.orderType})", kpi, headers, colWidths, rows)
        val fileName = "BILLQIVA-Job-${safeName(job.jobNumber)}-${todayTag()}.pdf"
        return saveAndShare(context, fileName, bytes, MIME_PDF, "Print / Share Job #${job.jobNumber} PDF")
    }

    private fun renderTablePdf(
        companyName: String,
        title: String,
        kpiLine: String,
        headers: List<String>,
        colWidths: List<Float>,
        rows: List<List<String>>
    ): ByteArray {
        val pageW = 595
        val pageH = 842
        val margin = 36f
        val doc = PdfDocument()

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 15f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569"); textSize = 9.5f }
        val kpiBgPaint = Paint().apply { color = Color.parseColor("#EFF6FF") }
        val kpiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 9.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val headerBgPaint = Paint().apply { color = Color.parseColor("#0F172A") }
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 8.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B"); textSize = 8.5f }
        val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DC2626"); textSize = 8.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#059669"); textSize = 8.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val linePaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 0.6f }

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var canvas = page.canvas
        var y = 42f

        fun drawHeaderBlock() {
            canvas.drawText(companyName, margin, y, titlePaint)
            y += 16f
            canvas.drawText("$title   •   Generated: ${todayTag()}", margin, y, subPaint)
            y += 12f
            canvas.drawRect(margin, y, pageW - margin, y + 22f, kpiBgPaint)
            canvas.drawText(kpiLine.take(102), margin + 8f, y + 14.5f, kpiPaint)
            y += 30f
            canvas.drawRect(margin, y, pageW - margin, y + 20f, headerBgPaint)
            var x = margin + 4f
            headers.forEachIndexed { idx, h ->
                canvas.drawText(h, x, y + 13.5f, headerTextPaint)
                x += colWidths.getOrElse(idx) { 70f }
            }
            y += 22f
        }

        drawHeaderBlock()

        if (rows.isEmpty()) {
            canvas.drawText("No records available.", margin + 6f, y + 16f, subPaint)
        } else {
            rows.forEachIndexed { rIdx, row ->
                if (y > pageH - 54f) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    canvas = page.canvas
                    y = 42f
                    drawHeaderBlock()
                }
                if (rIdx % 2 == 1) {
                    canvas.drawRect(margin, y - 2f, pageW - margin, y + 16f, zebraPaint)
                }
                var x = margin + 4f
                row.forEachIndexed { cIdx, cell ->
                    val p = when {
                        cell.startsWith("OVER") || cell.contains("LOW") -> redPaint
                        cell.startsWith("OK") -> greenPaint
                        else -> cellPaint
                    }
                    canvas.drawText(cell, x, y + 11f, p)
                    x += colWidths.getOrElse(cIdx) { 70f }
                }
                canvas.drawLine(margin, y + 16f, pageW - margin, y + 16f, linePaint)
                y += 18f
            }
        }

        doc.finishPage(page)
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }
}
