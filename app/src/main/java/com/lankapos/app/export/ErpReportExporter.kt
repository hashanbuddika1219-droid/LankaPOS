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
 * Enterprise Microsoft Excel (.xlsx) & A4 PDF Exporter for ALL 7 Manufacturing ERP Report Categories (A–G):
 * A. ORDERS      - Order Summary, Progress, Variance Status
 * B. INVENTORY   - Current Stock, Low Stock Alerts, Warehouse Valuation
 * C. MATERIALS   - Requests, Received, Issued, Extra Usage, Damaged, Returns
 * D. PRODUCTION  - Planned vs Actual Output, Rejected, Efficiency %
 * E. QUALITY     - Inspection Results, Approved/Rejected, Pass/Fail
 * F. WASTAGE     - Floor/Process Loss, Samples, Damaged, Returns & Recovery
 * G. FINANCE     - Order-wise Production Cost, Overheads, Cost/Unit, Revenue & Gross Profit/Loss
 * ALL            - Executive Summary (Sheet 1) + all 7 detailed worksheets in one workbook.
 */
object ErpReportExporter {
    private const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val MIME_PDF = "application/pdf"

    private fun todayTag(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun safeName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "Company" }.take(28)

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

    // ==================== 7 CATEGORY SHEET BUILDERS ====================

    private fun buildExecutiveSummarySheet(
        companyName: String,
        currency: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>,
        items: List<ErpInventoryItemEntity>
    ): XlsxSheet {
        val activeItems = items.filter { !it.isArchived }
        val lowStock = activeItems.count { it.minStock > 0.0 && it.currentStock <= it.minStock }
        val stockVal = activeItems.sumOf { (it.currentStock * it.unitCostCents).toLong().coerceAtLeast(0L) }
        val activeOrders = jobOrders.count { !ErpVarianceCalculator.isOrderClosed(it.status) }
        val completedOrders = jobOrders.count { it.status == "COMPLETED" || it.status == "DELIVERED" || ErpVarianceCalculator.isOrderClosed(it.status) }
        val summaries = jobOrders.map { j -> j to ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id }) }
        val overLimit = summaries.count { it.second.statusColor == "RED" }
        val totalProduced = summaries.sumOf { it.second.producedQty }
        val totalLoss = jobLines.sumOf { it.sweepingLossQty + it.processLossQty + it.sampleQty + it.damagedQty }
        val qcLines = jobLines.filter { it.lineCategory == "QUALITY_CHECK" }
        val qcFailed = qcLines.count { it.approvalStatus == "REJECTED" || it.rejectedQty > 0.0 }
        val totalCost = summaries.sumOf { it.second.totalCostCents }
        val totalRev = jobOrders.sumOf { it.orderRevenueCents }
        val priced = summaries.filter { it.first.orderRevenueCents > 0L }
        val grossPnl = priced.sumOf { it.first.orderRevenueCents - it.second.totalCostCents }

        return XlsxSheet(
            name = "0. Executive Summary",
            titleBanner = "$companyName — Manufacturing ERP Executive Summary",
            subtitleBanner = "Generated: ${todayTag()}   |   Currency: $currency   |   Contains 7 Detailed Category Worksheets",
            headers = listOf("Category", "Metric", "Value", "Status / Notes"),
            rows = listOf(
                listOf("A. Orders", "Total Orders", "${jobOrders.size}", "$activeOrders active • $completedOrders completed/closed"),
                listOf("A. Orders", "Material Variance Alerts", "$overLimit", if (overLimit > 0) "OVER LIMIT" else "ON TARGET"),
                listOf("B. Inventory", "Active Stock Items", "${activeItems.size}", if (lowStock > 0) "LOW STOCK" else "OK"),
                listOf("B. Inventory", "Low Stock Items", "$lowStock", if (lowStock > 0) "Reorder required" else "All stock healthy"),
                listOf("B. Inventory", "Total Stock Valuation ($currency)", Money.formatPlain(stockVal), "Based on unit cost"),
                listOf("C. Materials", "Material Transactions Logged", "${jobLines.count { it.lineCategory == "MATERIAL" || it.lineCategory == "BATCH_INPUT" }}", "Requests, receiving, issues, returns"),
                listOf("D. Production", "Total Produced Output", Money.formatQty(totalProduced), "${jobLines.count { it.lineCategory == "PRODUCTION_OUTPUT" }} production runs"),
                listOf("E. Quality Control", "Total QC Inspections", "${qcLines.size}", if (qcFailed > 0) "FAILED" else if (qcLines.isNotEmpty()) "PASSED" else "PENDING"),
                listOf("F. Wastage & Loss", "Total Wastage & Samples", Money.formatQty(totalLoss), "Floor + process + samples + damaged"),
                listOf("G. Finance", "Total Production Cost ($currency)", Money.formatPlain(totalCost), "Materials + overheads"),
                listOf("G. Finance", "Total Sales Revenue ($currency)", Money.formatPlain(totalRev), "${priced.size} order(s) with revenue"),
                listOf("G. Finance", "Gross Profit / Loss ($currency)", if (priced.isNotEmpty()) Money.formatPlain(grossPnl) else "Not calculated", if (priced.isEmpty()) "Enter order revenue to calculate P&L" else if (grossPnl >= 0L) "OK" else "LOSS")
            ),
            autoFilter = false
        )
    }

    private fun buildOrdersSheet(
        companyName: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val headers = listOf(
            "Order No", "Customer / Ref", "Order Type", "Status", "Start Date",
            "Planned Qty", "Unit", "Allowance %", "Issued", "Extra",
            "Returned", "Net Used", "Variance %", "Result"
        )
        var sumPlanned = 0.0; var sumIssued = 0.0; var sumExtra = 0.0; var sumReturn = 0.0; var sumNet = 0.0
        val rows = jobOrders.map { j ->
            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            sumPlanned += v.baseQty; sumIssued += v.issuedQty; sumExtra += v.extraRequestedQty
            sumReturn += v.returnedToWarehouseQty; sumNet += v.netConsumedQty
            listOf(
                j.jobNumber,
                j.customerOrRef.ifBlank { "-" },
                j.orderType,
                ErpVarianceCalculator.formatOrderStatus(j.status),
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
                    else -> "PENDING"
                }
            )
        }
        return XlsxSheet(
            name = "A. Order Reports",
            titleBanner = "$companyName — Order Summary & Material Variance Report",
            subtitleBanner = "Generated: ${todayTag()}   |   Orders: ${jobOrders.size}",
            headers = headers,
            rows = rows,
            numericColumns = setOf(5, 7, 8, 9, 10, 11, 12),
            sumFormulaColumns = setOf(5, 8, 9, 10, 11),
            footerRow = listOf(
                "TOTAL (${jobOrders.size})", "", "", "", "",
                Money.formatQty(sumPlanned), "", "",
                Money.formatQty(sumIssued), Money.formatQty(sumExtra),
                Money.formatQty(sumReturn), Money.formatQty(sumNet), "", ""
            )
        )
    }

    private fun buildInventorySheet(
        companyName: String,
        currency: String,
        items: List<ErpInventoryItemEntity>
    ): XlsxSheet {
        val active = items.filter { !it.isArchived }
        var totalQty = 0.0; var totalVal = 0L
        val rows = active.map { i ->
            val low = i.minStock > 0.0 && i.currentStock <= i.minStock
            val valCents = (i.currentStock * i.unitCostCents).toLong().coerceAtLeast(0L)
            totalQty += i.currentStock; totalVal += valCents
            listOf(
                i.code.ifBlank { "-" },
                i.name,
                i.itemType,
                i.warehouseName.ifBlank { "General Warehouse" },
                Money.formatQty(i.currentStock),
                i.unit,
                Money.formatQty(i.minStock),
                if (low) "LOW STOCK" else "OK",
                Money.formatPlain(i.unitCostCents),
                Money.formatPlain(valCents)
            )
        }
        return XlsxSheet(
            name = "B. Inventory Reports",
            titleBanner = "$companyName — Inventory Balances & Stock Valuation Report",
            subtitleBanner = "Generated: ${todayTag()}   |   Active Items: ${active.size}   |   Currency: $currency",
            headers = listOf("Code", "Item Name", "Category", "Warehouse", "Current Stock", "Unit", "Min Level", "Status", "Unit Cost ($currency)", "Stock Value ($currency)"),
            rows = rows,
            numericColumns = setOf(4, 6),
            currencyColumns = setOf(8, 9),
            sumFormulaColumns = setOf(4, 9),
            footerRow = listOf("TOTAL (${active.size})", "", "", "", Money.formatQty(totalQty), "", "", "", "", Money.formatPlain(totalVal))
        )
    }

    private fun buildMaterialsSheet(
        companyName: String,
        currency: String,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val matLines = jobLines
            .filter { it.lineCategory == "MATERIAL" || it.lineCategory == "BATCH_INPUT" }
            .sortedByDescending { it.eventDate }
        var sumQty = 0.0; var sumRet = 0.0; var sumVal = 0L
        val rows = matLines.map { l ->
            val valCents = (l.qty * l.unitCostCents).toLong().coerceAtLeast(0L)
            sumQty += l.qty; sumRet += l.returnQty; sumVal += valCents
            listOf(
                l.eventDate,
                l.jobNumber.ifBlank { "-" },
                l.stage.replace("_", " "),
                l.itemName,
                Money.formatQty(l.qty),
                Money.formatQty(l.returnQty),
                l.unit,
                l.warehouseName.ifBlank { "-" },
                l.approvalStatus,
                Money.formatPlain(valCents),
                l.performedBy.ifBlank { "-" },
                l.remarks
            )
        }
        return XlsxSheet(
            name = "C. Material Reports",
            titleBanner = "$companyName — Material Movements (Requests, Receiving, Issues & Returns)",
            subtitleBanner = "Generated: ${todayTag()}   |   Transactions: ${matLines.size}",
            headers = listOf("Date", "Order No", "Transaction", "Material", "Qty", "Return Qty", "Unit", "Warehouse", "Approval", "Value ($currency)", "Employee", "Remarks"),
            rows = rows,
            numericColumns = setOf(4, 5),
            currencyColumns = setOf(9),
            sumFormulaColumns = setOf(4, 5, 9),
            footerRow = listOf("TOTAL (${matLines.size})", "", "", "", Money.formatQty(sumQty), Money.formatQty(sumRet), "", "", "", Money.formatPlain(sumVal), "", "")
        )
    }

    private fun buildProductionSheet(
        companyName: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        var sumPlanned = 0.0; var sumProduced = 0.0; var sumRej = 0.0; var sumRem = 0.0
        val rows = jobOrders.map { j ->
            val pLines = jobLines.filter { it.jobOrderId == j.id && it.lineCategory == "PRODUCTION_OUTPUT" }
            val produced = pLines.sumOf { it.qty }
            val rejected = pLines.sumOf { it.rejectedQty + it.damagedQty }
            val rem = (j.plannedQty - produced).coerceAtLeast(0.0)
            val eff = if (j.plannedQty > 0.0 && produced > 0.0) (produced / j.plannedQty) * 100.0 else 0.0
            sumPlanned += j.plannedQty; sumProduced += produced; sumRej += rejected; sumRem += rem
            listOf(
                j.jobNumber,
                j.batchOrBlendName.ifBlank { j.orderType },
                j.productionAreaName.ifBlank { "-" },
                j.startDate,
                Money.formatQty(j.plannedQty),
                Money.formatQty(produced),
                Money.formatQty(rejected),
                Money.formatQty(rem),
                j.unit,
                String.format(Locale.US, "%.1f", eff),
                ErpVarianceCalculator.formatOrderStatus(j.status)
            )
        }
        return XlsxSheet(
            name = "D. Production Reports",
            titleBanner = "$companyName — Production Planned vs Actual & Efficiency Report",
            subtitleBanner = "Generated: ${todayTag()}   |   Production Orders: ${jobOrders.size}",
            headers = listOf("Order No", "Product / Batch", "Line / Area", "Start Date", "Planned Qty", "Actual Good", "Rejected", "Remaining", "Unit", "Efficiency %", "Status"),
            rows = rows,
            numericColumns = setOf(4, 5, 6, 7, 9),
            sumFormulaColumns = setOf(4, 5, 6, 7),
            footerRow = listOf("TOTAL", "", "", "", Money.formatQty(sumPlanned), Money.formatQty(sumProduced), Money.formatQty(sumRej), Money.formatQty(sumRem), "", "", "")
        )
    }

    private fun buildQualitySheet(
        companyName: String,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        val qcLines = jobLines.filter { it.lineCategory == "QUALITY_CHECK" }.sortedByDescending { it.eventDate }
        var sumApp = 0.0; var sumRej = 0.0
        val rows = qcLines.map { l ->
            sumApp += l.approvedQty; sumRej += l.rejectedQty
            val result = when {
                l.approvalStatus == "REJECTED" || l.rejectedQty > 0.0 -> "FAILED"
                l.approvalStatus == "PENDING" -> "PENDING"
                else -> "PASSED"
            }
            listOf(
                l.eventDate,
                l.jobNumber.ifBlank { "-" },
                l.batchRef.ifBlank { "Inspection" },
                l.itemName,
                Money.formatQty(l.approvedQty),
                Money.formatQty(l.rejectedQty),
                l.unit,
                result,
                l.performedBy.ifBlank { "-" },
                l.remarks
            )
        }
        return XlsxSheet(
            name = "E. Quality Reports",
            titleBanner = "$companyName — Quality Control Inspections, Rejections & Rework Report",
            subtitleBanner = "Generated: ${todayTag()}   |   Inspections: ${qcLines.size}",
            headers = listOf("Date", "Order No", "Check Stage", "Item / Product", "Approved Qty", "Rejected / Rework", "Unit", "Result", "Inspector", "Quality Notes"),
            rows = rows,
            numericColumns = setOf(4, 5),
            sumFormulaColumns = setOf(4, 5),
            footerRow = listOf("TOTAL (${qcLines.size})", "", "", "", Money.formatQty(sumApp), Money.formatQty(sumRej), "", "", "", "")
        )
    }

    private fun buildWastageSheet(
        companyName: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        var sFl = 0.0; var sPr = 0.0; var sSm = 0.0; var sDm = 0.0; var sRet = 0.0
        val rows = jobOrders.map { j ->
            val lns = jobLines.filter { it.jobOrderId == j.id }
            val fl = lns.sumOf { it.sweepingLossQty }
            val pr = lns.sumOf { it.processLossQty }
            val sm = lns.sumOf { it.sampleQty }
            val dm = lns.sumOf { it.damagedQty }
            val ret = lns.sumOf { if (it.stage == "RETURN_TO_WAREHOUSE") (if (it.returnQty > 0.0) it.returnQty else it.qty) else it.returnQty }
            val tot = fl + pr + sm + dm
            sFl += fl; sPr += pr; sSm += sm; sDm += dm; sRet += ret
            val pct = if (j.plannedQty > 0.0) (tot / j.plannedQty) * 100.0 else 0.0
            val flag = when {
                pct > j.allowancePercent + 0.01 -> "OVER LIMIT"
                tot > 0.0 -> "ATTENTION"
                else -> "OK"
            }
            listOf(
                j.jobNumber, j.startDate, Money.formatQty(j.plannedQty), j.unit,
                Money.formatQty(fl), Money.formatQty(pr), Money.formatQty(sm),
                Money.formatQty(dm), Money.formatQty(tot), Money.formatQty(ret),
                String.format(Locale.US, "%.1f", pct), flag
            )
        }
        return XlsxSheet(
            name = "F. Wastage Reports",
            titleBanner = "$companyName — Material Wastage, Production Loss & Returns Report",
            subtitleBanner = "Generated: ${todayTag()}   |   Orders Analysed: ${jobOrders.size}",
            headers = listOf("Order No", "Start Date", "Planned Qty", "Unit", "Floor Loss", "Process Loss", "Samples", "Damaged", "Total Loss", "Returned", "Loss %", "Status"),
            rows = rows,
            numericColumns = setOf(2, 4, 5, 6, 7, 8, 9, 10),
            sumFormulaColumns = setOf(4, 5, 6, 7, 8, 9),
            footerRow = listOf("TOTAL", "", "", "", Money.formatQty(sFl), Money.formatQty(sPr), Money.formatQty(sSm), Money.formatQty(sDm), Money.formatQty(sFl + sPr + sSm + sDm), Money.formatQty(sRet), "", "")
        )
    }

    private fun buildFinanceSheet(
        companyName: String,
        currency: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>
    ): XlsxSheet {
        var sMat = 0L; var sLab = 0L; var sPkg = 0L; var sMac = 0L; var sElec = 0L; var sOth = 0L
        var sTot = 0L; var sRev = 0L; var sPnl = 0L
        val rows = jobOrders.map { j ->
            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            sMat += v.materialCostCents; sLab += j.labourCostCents; sPkg += j.packagingCostCents
            sMac += j.machineCostCents; sElec += j.electricityCostCents; sOth += j.otherCostCents
            sTot += v.totalCostCents; sRev += j.orderRevenueCents
            val pnl = v.profitOrLossCents
            if (pnl != null) sPnl += pnl
            listOf(
                j.jobNumber,
                j.customerOrRef.ifBlank { j.orderType },
                j.startDate,
                Money.formatPlain(v.materialCostCents),
                Money.formatPlain(j.labourCostCents),
                Money.formatPlain(j.packagingCostCents),
                Money.formatPlain(j.machineCostCents),
                Money.formatPlain(j.electricityCostCents),
                Money.formatPlain(j.otherCostCents),
                Money.formatPlain(v.totalCostCents),
                Money.formatPlain(v.costPerUnitCents),
                if (j.orderRevenueCents > 0L) Money.formatPlain(j.orderRevenueCents) else "",
                pnl?.let { Money.formatPlain(it) } ?: "",
                if (pnl == null) "PENDING" else if (pnl >= 0L) "OK" else "LOSS"
            )
        }
        return XlsxSheet(
            name = "G. Financial Reports",
            titleBanner = "$companyName — Production Costing, Cost Per Unit & Gross Profit/Loss",
            subtitleBanner = "Generated: ${todayTag()}   |   Currency: $currency   |   Note: P&L calculated strictly on orders with Sales Value entered",
            headers = listOf("Order No", "Customer / Type", "Date", "Material", "Labour", "Packaging", "Machine", "Electricity", "Other", "Total Cost", "Cost / Unit", "Sales Value", "Gross Profit/Loss", "Basis"),
            rows = rows,
            currencyColumns = setOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            sumFormulaColumns = setOf(3, 4, 5, 6, 7, 8, 9, 11, 12),
            footerRow = listOf("TOTAL", "", "", Money.formatPlain(sMat), Money.formatPlain(sLab), Money.formatPlain(sPkg), Money.formatPlain(sMac), Money.formatPlain(sElec), Money.formatPlain(sOth), Money.formatPlain(sTot), "", Money.formatPlain(sRev), Money.formatPlain(sPnl), "")
        )
    }

    // ==================== PUBLIC EXCEL EXPORTS ====================

    fun exportReportExcel(
        context: Context,
        companyName: String,
        currency: String,
        reportKey: String, // ORDERS | INVENTORY | MATERIALS | PRODUCTION | QUALITY | WASTAGE | FINANCE | ALL (also supports legacy JOBS|STOCK|LOSS|COST)
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>,
        items: List<ErpInventoryItemEntity>
    ): Result<String> {
        val norm = when (reportKey) {
            "JOBS" -> "ORDERS"
            "STOCK" -> "INVENTORY"
            "LOSS" -> "WASTAGE"
            "COST" -> "FINANCE"
            else -> reportKey
        }
        val sheets = when (norm) {
            "ORDERS" -> listOf(buildOrdersSheet(companyName, jobOrders, jobLines))
            "INVENTORY" -> listOf(buildInventorySheet(companyName, currency, items))
            "MATERIALS" -> listOf(buildMaterialsSheet(companyName, currency, jobLines))
            "PRODUCTION" -> listOf(buildProductionSheet(companyName, jobOrders, jobLines))
            "QUALITY" -> listOf(buildQualitySheet(companyName, jobLines))
            "WASTAGE" -> listOf(buildWastageSheet(companyName, jobOrders, jobLines))
            "FINANCE" -> listOf(buildFinanceSheet(companyName, currency, jobOrders, jobLines))
            else -> listOf(
                buildExecutiveSummarySheet(companyName, currency, jobOrders, jobLines, items),
                buildOrdersSheet(companyName, jobOrders, jobLines),
                buildInventorySheet(companyName, currency, items),
                buildMaterialsSheet(companyName, currency, jobLines),
                buildProductionSheet(companyName, jobOrders, jobLines),
                buildQualitySheet(companyName, jobLines),
                buildWastageSheet(companyName, jobOrders, jobLines),
                buildFinanceSheet(companyName, currency, jobOrders, jobLines)
            )
        }
        val tag = when (norm) {
            "ORDERS" -> "Order-Report"
            "INVENTORY" -> "Inventory-Report"
            "MATERIALS" -> "Material-Report"
            "PRODUCTION" -> "Production-Report"
            "QUALITY" -> "Quality-Report"
            "WASTAGE" -> "Wastage-Report"
            "FINANCE" -> "Financial-Report"
            else -> "Executive-Complete-ERP-Report"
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
            name = "1. Order Summary",
            titleBanner = "$companyName — Order #${job.jobNumber} Summary",
            subtitleBanner = "Order Type: ${job.orderType}   |   Status: ${ErpVarianceCalculator.formatOrderStatus(job.status)}   |   Generated: ${todayTag()}",
            headers = listOf("Field", "Value"),
            rows = listOf(
                listOf("Order Number", job.jobNumber),
                listOf("Customer / Ref", job.customerOrRef.ifBlank { "-" }),
                listOf("Order Type", job.orderType),
                listOf("Status", ErpVarianceCalculator.formatOrderStatus(job.status)),
                listOf("Start Date", job.startDate),
                listOf("Delivery / Target Date", job.expectedDate.ifBlank { "-" }),
                listOf("Planned Quantity", "${Money.formatQty(summary.baseQty)} ${job.unit}"),
                listOf("Allowance %", "${summary.allowancePercent}%"),
                listOf("Issued + Extra", "${Money.formatQty(summary.issuedQty + summary.extraRequestedQty)} ${job.unit}"),
                listOf("Returned to Warehouse", "${Money.formatQty(summary.returnedToWarehouseQty)} ${job.unit}"),
                listOf("Wastage & Samples", "${Money.formatQty(summary.totalWastageAndSamplesQty)} ${job.unit}"),
                listOf("Net Consumed", "${Money.formatQty(summary.netConsumedQty)} ${job.unit}"),
                listOf("Material Variance", if (summary.statusColor == "RED") "OVER LIMIT" else if (summary.statusColor == "GREEN") "ON TARGET" else "PENDING"),
                listOf("Produced Good Qty", "${Money.formatQty(summary.producedQty)} ${job.unit}"),
                listOf("Total Production Cost ($currency)", Money.formatPlain(summary.totalCostCents)),
                listOf("Cost Per Unit ($currency)", Money.formatPlain(summary.costPerUnitCents)),
                listOf("Sales Value ($currency)", if (job.orderRevenueCents > 0L) Money.formatPlain(job.orderRevenueCents) else "Not entered"),
                listOf("Gross Profit / Loss ($currency)", summary.profitOrLossCents?.let { Money.formatPlain(it) } ?: "Not calculated")
            ),
            autoFilter = false
        )
        val sortedLines = lines.sortedBy { it.eventDate }
        val moveSheet = XlsxSheet(
            name = "2. All Transactions",
            titleBanner = "Order #${job.jobNumber} — Complete Transaction History",
            subtitleBanner = "Materials, Production, Quality & Wastage Entries (${sortedLines.size})",
            headers = listOf("Date", "Category", "Step", "Item / Material", "Qty", "Return Qty", "Floor Loss", "Process Loss", "Samples", "Damaged", "Unit", "Warehouse", "Unit Cost ($currency)", "Approval", "Notes"),
            rows = sortedLines.map { l ->
                listOf(
                    l.eventDate, l.lineCategory.replace("_", " "), l.stage.replace("_", " "), l.itemName,
                    Money.formatQty(l.qty), Money.formatQty(l.returnQty),
                    Money.formatQty(l.sweepingLossQty), Money.formatQty(l.processLossQty),
                    Money.formatQty(l.sampleQty), Money.formatQty(l.damagedQty),
                    l.unit, l.warehouseName, Money.formatPlain(l.unitCostCents), l.approvalStatus, l.remarks
                )
            },
            numericColumns = setOf(4, 5, 6, 7, 8, 9),
            currencyColumns = setOf(12),
            sumFormulaColumns = setOf(4, 5, 6, 7, 8, 9),
            footerRow = listOf("TOTAL (${sortedLines.size})", "", "", "", "", "", "", "", "", "", "", "", "", "", "")
        )
        val fileName = "BILLQIVA-Order-${safeName(job.jobNumber)}-${todayTag()}.xlsx"
        val bytes = SpreadsheetCodec.writeMultiSheetXlsx(listOf(summarySheet, moveSheet))
        return saveAndShare(context, fileName, bytes, MIME_XLSX, "Save / Share Order #${job.jobNumber} Excel (.xlsx)")
    }

    // ==================== PUBLIC A4 PDF EXPORTS ====================

    fun exportReportPdf(
        context: Context,
        companyName: String,
        currency: String,
        reportKey: String,
        jobOrders: List<ErpJobOrderEntity>,
        jobLines: List<ErpJobLineEntity>,
        items: List<ErpInventoryItemEntity>
    ): Result<String> {
        val norm = when (reportKey) {
            "JOBS" -> "ORDERS"
            "STOCK" -> "INVENTORY"
            "LOSS" -> "WASTAGE"
            "COST" -> "FINANCE"
            else -> reportKey
        }
        val sheet = when (norm) {
            "ORDERS" -> buildOrdersSheet(companyName, jobOrders, jobLines)
            "INVENTORY" -> buildInventorySheet(companyName, currency, items)
            "MATERIALS" -> buildMaterialsSheet(companyName, currency, jobLines)
            "PRODUCTION" -> buildProductionSheet(companyName, jobOrders, jobLines)
            "QUALITY" -> buildQualitySheet(companyName, jobLines)
            "WASTAGE" -> buildWastageSheet(companyName, jobOrders, jobLines)
            else -> buildFinanceSheet(companyName, currency, jobOrders, jobLines)
        }
        val maxCols = 7
        val pdfHeaders = sheet.headers.take(maxCols)
        val usableW = 523f
        val colW = usableW / pdfHeaders.size.coerceAtLeast(1)
        val pdfRows = sheet.rows.map { r -> r.take(maxCols).map { it.take(18) } }
        val bytes = renderTablePdf(
            companyName = companyName,
            title = sheet.name,
            kpiLine = sheet.subtitleBanner ?: "Generated: ${todayTag()}",
            headers = pdfHeaders,
            colWidths = List(pdfHeaders.size) { colW },
            rows = pdfRows
        )
        val fileName = "BILLQIVA-${safeName(companyName)}-$norm-Report-${todayTag()}.pdf"
        return saveAndShare(context, fileName, bytes, MIME_PDF, "Print / Share ${sheet.name} (PDF)")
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
        val bytes = renderTablePdf(companyName, "Order Sheet — #${job.jobNumber} (${job.orderType})", kpi, headers, colWidths, rows)
        val fileName = "BILLQIVA-Order-${safeName(job.jobNumber)}-${todayTag()}.pdf"
        return saveAndShare(context, fileName, bytes, MIME_PDF, "Print / Share Order #${job.jobNumber} PDF")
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
        val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 8.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B"); textSize = 8.2f }
        val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DC2626"); textSize = 8.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#059669"); textSize = 8.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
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
                canvas.drawText(h.take(14), x, y + 13.5f, headerTextPaint)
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
                        cell.startsWith("OVER") || cell.contains("LOW") || cell == "FAILED" || cell == "LOSS" -> redPaint
                        cell == "OK" || cell == "PASSED" || cell == "ON TARGET" -> greenPaint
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
