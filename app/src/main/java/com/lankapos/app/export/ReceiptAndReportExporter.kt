package com.lankapos.app.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ReceiptAndReportExporter {
    private fun cacheDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun shareFile(context: Context, file: File, mime: String, title: String): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareReceiptText(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> = runCatching {
        val cur = shop.currency
        val txt = buildString {
            appendLine("*${shop.name}*")
            if (shop.headerNote.isNotBlank()) appendLine(shop.headerNote)
            if (shop.showAddress && shop.address.isNotBlank()) appendLine(shop.address)
            if (shop.showPhone && shop.phone.isNotBlank()) appendLine("Tel: ${shop.phone}")
            appendLine("Invoice: ${sale.invoiceNumber}")
            if (shop.showDateTime) appendLine("Date: ${Money.formatDateTime(sale.createdAt, shop.timeZone)}")
            appendLine("------------------------")
            items.forEach {
                appendLine("${it.name} (${Money.formatQty(it.qty)} ${it.unit}) — ${Money.format(it.totalCents, cur)}")
            }
            appendLine("------------------------")
            appendLine("*TOTAL: ${Money.format(sale.grandTotalCents, cur)}*")
            if (sale.changeAmountCents > 0L) appendLine("Change: ${Money.format(sale.changeAmountCents, cur)}")
            if (sale.creditAmountCents > 0L) appendLine("Balance Due: ${Money.format(sale.creditAmountCents, cur)}")
            if (shop.receiptFooter.isNotBlank()) appendLine(shop.receiptFooter)
            if (shop.showAppBranding) appendLine("Powered by BILLQIVA")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, txt)
        }
        context.startActivity(Intent.createChooser(intent, "Share Receipt").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun saveToDownloadsIfPossible(context: Context, fileName: String, bytes: ByteArray, mime: String): Boolean =
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, mime)
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/BILLQIVA")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    return@runCatching true
                }
            }
            false
        }.getOrDefault(false)

    private fun saveAndShareBytes(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        mime: String,
        chooserTitle: String
    ): Result<Boolean> = runCatching {
        val savedInDownloads = saveToDownloadsIfPossible(context, fileName, bytes, mime)
        val file = File(cacheDir(context), fileName)
        file.writeBytes(bytes)
        shareFile(context, file, mime, chooserTitle).getOrThrow()
        savedInDownloads
    }

    fun exportInventoryExcelCsv(context: Context, products: List<ProductEntity>): Result<Unit> = runCatching {
        val headers = listOf("Name", "Barcode", "SKU", "Category", "Brand", "Purchase Price", "Selling Price", "Wholesale Price", "Stock", "Min Stock", "Unit", "Supplier")
        val rows = products.map {
            listOf(
                it.name, it.barcode, it.sku, it.category, it.brand,
                Money.formatPlain(it.purchasePriceCents), Money.formatPlain(it.sellingPriceCents),
                Money.formatPlain(it.wholesalePriceCents), Money.formatQty(it.stockQty),
                Money.formatQty(it.minStock), it.unit, it.supplierName
            )
        }
        val file = File(cacheDir(context), "billqiva_inventory_${System.currentTimeMillis()}.csv")
        file.writeBytes(CsvCodec.exportExcelCsv(headers, rows))
        shareFile(context, file, "text/csv", "Export Inventory CSV / Excel").getOrThrow()
    }

    fun exportInventoryExcelXlsx(context: Context, products: List<ProductEntity>): Result<Boolean> {
        val headers = listOf("Product Name", "Barcode", "Category", "Unit", "Selling Price", "Purchase Cost", "Wholesale Price", "Stock Qty", "Min Stock", "Brand", "SKU", "Supplier")
        val rows = products.map {
            listOf(
                it.name, it.barcode, it.category, it.unit,
                Money.formatPlain(it.sellingPriceCents),
                Money.formatPlain(it.purchasePriceCents),
                Money.formatPlain(it.wholesalePriceCents),
                Money.formatQty(it.stockQty),
                Money.formatQty(it.minStock),
                it.brand, it.sku, it.supplierName
            )
        }
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeSingleSheetXlsx(
            sheetName = "Inventory",
            headers = headers,
            rows = rows,
            numericColumns = setOf(4, 5, 6, 7, 8)
        )
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Inventory-${products.size}.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share Inventory Excel (.xlsx)"
        )
    }

    fun downloadExcelProductTemplate(context: Context): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildExcelProductTemplateXlsx()
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Excel-Product-Template.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Excel Sample Template"
        )
    }

    fun downloadPhoneCompactTemplate(context: Context): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildPhoneCompactTemplateXlsx()
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Phone-Sheet-Template.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Phone Sheet Template"
        )
    }

    fun downloadPhoneEasyFillForm(
        context: Context,
        shopName: String,
        currency: String,
        categories: List<String>
    ): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildPhoneEasyFillHtml(shopName, currency, categories)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Phone-Product-Fill.html",
            bytes = bytes,
            mime = "text/html",
            chooserTitle = "Open in Chrome / Save Phone Fill Form"
        )
    }

    fun exportStudentsExcelXlsx(
        context: Context,
        students: List<TuitionStudentEntity>,
        classes: List<TuitionClassEntity>
    ): Result<Boolean> {
        val classMap = classes.associateBy { it.id }
        val headers = listOf("Student Name", "Student ID", "Grade", "Class Name", "Parent Name", "Parent Phone", "Student Phone", "School", "Fee Card", "Notes")
        val rows = students.map { st ->
            val clsNames = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(st.enrolledClassIds)
                .mapNotNull { classMap[it]?.name }
                .joinToString(", ")
            listOf(
                st.name,
                st.studentCode,
                st.grade,
                clsNames,
                st.parentName,
                st.parentPhone,
                st.phone,
                st.schoolName,
                com.lankapos.app.core.TuitionHelpers.concessionLabel(st.feeConcessionPercent),
                st.notes
            )
        }
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeSingleSheetXlsx(
            sheetName = "Students",
            headers = headers,
            rows = rows
        )
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Students-${students.size}.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share Students Excel (.xlsx)"
        )
    }

    fun downloadExcelStudentTemplate(context: Context, classNames: List<String>): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildExcelStudentTemplateXlsx(classNames)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Excel-Student-Template.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Excel Student Template"
        )
    }

    fun downloadPhoneCompactStudentTemplate(context: Context, classNames: List<String>): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildPhoneCompactStudentTemplateXlsx(classNames)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Phone-Student-Sheet.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Phone Student Sheet"
        )
    }

    fun downloadExcelEmployeeTemplate(context: Context, departmentNames: List<String>): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildExcelEmployeeTemplateXlsx(departmentNames)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Employee-Import-Template.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Employee Excel Template"
        )
    }

    fun exportEmployeesExcelXlsx(
        context: Context,
        employees: List<TuitionStudentEntity>,
        departments: List<TuitionClassEntity>
    ): Result<Boolean> {
        val deptMap = departments.associateBy { it.id }
        val headers = listOf("Emp No", "Employee Name", "Department", "Designation", "Phone", "NIC", "Emergency Contact", "Emergency Phone", "Notes")
        val rows = employees.map { emp ->
            val deptNames = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                .mapNotNull { deptMap[it]?.name }
                .joinToString(", ")
            listOf(
                emp.studentCode,
                emp.name,
                deptNames,
                emp.grade,
                emp.phone,
                emp.schoolName,
                emp.parentName,
                emp.parentPhone,
                emp.notes
            )
        }
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeSingleSheetXlsx(
            sheetName = "Employees",
            headers = headers,
            rows = rows
        )
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Employees-${employees.size}.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share Employees Excel (.xlsx)"
        )
    }

    fun exportCompanyMonthlyAttendanceXlsx(
        context: Context,
        companyName: String,
        monthKey: String,
        departments: List<TuitionClassEntity>,
        employees: List<TuitionStudentEntity>,
        attendance: List<TuitionAttendanceEntity>
    ): Result<Boolean> = exportCompanyAttendanceRangeXlsx(
        context = context,
        companyName = companyName,
        fromDateKey = com.lankapos.app.core.CompanyAttendanceHelpers.monthStartDateKey(monthKey),
        toDateKey = com.lankapos.app.core.CompanyAttendanceHelpers.monthEndDateKey(monthKey),
        periodLabel = monthKey,
        departments = departments,
        employees = employees,
        attendance = attendance
    )

    fun exportCompanyAttendanceRangeXlsx(
        context: Context,
        companyName: String,
        fromDateKey: String,
        toDateKey: String,
        periodLabel: String,
        departments: List<TuitionClassEntity>,
        employees: List<TuitionStudentEntity>,
        attendance: List<TuitionAttendanceEntity>
    ): Result<Boolean> {
        val deptMap = departments.associateBy { it.id }
        val rangeAtt = attendance.filter {
            com.lankapos.app.core.CompanyAttendanceHelpers.isDateInRange(it.dateKey, fromDateKey, toDateKey)
        }
        val byEmp = rangeAtt.groupBy { it.studentId }
        val dates = rangeAtt.map { it.dateKey }.distinct().sorted()

        val summaryHeaders = listOf(
            "Emp No", "Employee Name", "Department", "Designation",
            "Shifts", "Present", "Late", "Half Day", "Leave", "Absent",
            "Payable Days", "Worked (hrs)", "Late (min)", "OT Hours", "Attendance %"
        ) + dates.map { it.takeLast(5) }

        val summaryRows = employees.map { emp ->
            val empRecords = byEmp[emp.id].orEmpty()
            val summary = com.lankapos.app.core.CompanyAttendanceHelpers.summarizeRecords(
                empRecords.map { it.status to it.note }
            )
            val deptName = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                .mapNotNull { deptMap[it]?.name }
                .joinToString(", ")
                .ifBlank { empRecords.firstOrNull()?.className.orEmpty() }
            val byDate = empRecords.groupBy { it.dateKey }
            val workedHrs = summary.totalWorkedMinutes / 60.0
            listOf(
                emp.studentCode,
                emp.name,
                deptName,
                emp.grade,
                summary.totalShiftsWorked.toString(),
                summary.presentDays.toString(),
                summary.lateDays.toString(),
                summary.halfDays.toString(),
                summary.leaveDays.toString(),
                summary.absentDays.toString(),
                com.lankapos.app.core.CompanyAttendanceHelpers.formatDays(summary.payableDays),
                if (workedHrs > 0.0) com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(workedHrs) else "0",
                summary.totalLateMinutes.toString(),
                com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(summary.totalOtHours),
                "${summary.attendancePercent}%"
            ) + dates.map { dk ->
                val dayRecs = byDate[dk].orEmpty()
                when {
                    dayRecs.isEmpty() -> ""
                    dayRecs.size == 1 -> com.lankapos.app.core.CompanyAttendanceHelpers.statusCellCode(dayRecs.first().status)
                    else -> dayRecs.joinToString("+") { com.lankapos.app.core.CompanyAttendanceHelpers.statusCellCode(it.status) }
                }
            }
        }

        val dailyHeaders = listOf("Date", "Emp No", "Employee Name", "Department", "Shift No", "Shift", "Status", "Check-In", "Check-Out", "Late (min)", "Worked (hrs)", "OT Hours", "Remarks")
        val dailyRows = rangeAtt
            .sortedWith(compareBy<TuitionAttendanceEntity> { it.dateKey }.thenBy { it.studentName }.thenBy { com.lankapos.app.core.CompanyAttendanceHelpers.parseMeta(it.note).shiftNo })
            .map { rec ->
                val meta = com.lankapos.app.core.CompanyAttendanceHelpers.parseMeta(rec.note)
                listOf(
                    rec.dateKey,
                    rec.studentCode,
                    rec.studentName,
                    rec.className,
                    meta.shiftNo.toString(),
                    meta.shiftLabel,
                    com.lankapos.app.core.CompanyAttendanceHelpers.statusShortLabel(rec.status),
                    meta.checkIn,
                    meta.checkOut,
                    if (meta.lateMinutes > 0) meta.lateMinutes.toString() else "",
                    if (meta.workedMinutes > 0) com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(meta.workedMinutes / 60.0) else "",
                    if (meta.otHours > 0.0) com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(meta.otHours) else "",
                    meta.remark
                )
            }

        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeMultiSheetXlsx(
            listOf(
                com.lankapos.app.core.XlsxSheet("Attendance Summary", summaryHeaders, summaryRows, numericColumns = setOf(4, 5, 6, 7, 8, 9, 10, 11, 12, 13)),
                com.lankapos.app.core.XlsxSheet("Daily Shift Log", dailyHeaders, dailyRows, numericColumns = setOf(4, 9, 10, 11))
            )
        )
        val safeComp = companyName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(22).ifBlank { "Company" }
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").take(26).ifBlank { fromDateKey }
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Attendance-$safeComp-$safePeriod.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share Attendance Excel (.xlsx)"
        )
    }

    fun exportSingleEmployeeAttendanceXlsx(
        context: Context,
        companyName: String,
        employee: TuitionStudentEntity,
        departments: List<TuitionClassEntity>,
        attendance: List<TuitionAttendanceEntity>,
        fromDateKey: String,
        toDateKey: String,
        periodLabel: String
    ): Result<Boolean> {
        val deptMap = departments.associateBy { it.id }
        val deptNames = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(employee.enrolledClassIds)
            .mapNotNull { deptMap[it]?.name }.joinToString(", ")
        val empRecords = attendance
            .filter { it.studentId == employee.id && com.lankapos.app.core.CompanyAttendanceHelpers.isDateInRange(it.dateKey, fromDateKey, toDateKey) }
            .sortedWith(compareBy<TuitionAttendanceEntity> { it.dateKey }.thenBy { com.lankapos.app.core.CompanyAttendanceHelpers.parseMeta(it.note).shiftNo })
        val summary = com.lankapos.app.core.CompanyAttendanceHelpers.summarizeRecords(empRecords.map { it.status to it.note })

        val overviewSheet = com.lankapos.app.core.XlsxSheet(
            name = "Employee Summary",
            headers = listOf("Field", "Value"),
            rows = listOf(
                listOf("Company", companyName),
                listOf("Period", "$periodLabel ($fromDateKey to $toDateKey)"),
                listOf("Emp No", employee.studentCode),
                listOf("Employee Name", employee.name),
                listOf("Department", deptNames.ifBlank { "-" }),
                listOf("Designation", employee.grade.ifBlank { "-" }),
                listOf("Total Shifts Worked", summary.totalShiftsWorked.toString()),
                listOf("Payable Days", com.lankapos.app.core.CompanyAttendanceHelpers.formatDays(summary.payableDays)),
                listOf("Present", summary.presentDays.toString()),
                listOf("Late", summary.lateDays.toString()),
                listOf("Half Day", summary.halfDays.toString()),
                listOf("Leave", summary.leaveDays.toString()),
                listOf("Absent", summary.absentDays.toString()),
                listOf("Total Worked Hours", com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(summary.totalWorkedMinutes / 60.0)),
                listOf("Total Late Minutes", summary.totalLateMinutes.toString()),
                listOf("Total OT Hours", com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(summary.totalOtHours)),
                listOf("Attendance %", "${summary.attendancePercent}%")
            )
        )
        val detailSheet = com.lankapos.app.core.XlsxSheet(
            name = "Daily Log",
            headers = listOf("Date", "Shift No", "Shift", "Department", "Status", "Check-In", "Check-Out", "Late (min)", "Worked (hrs)", "OT Hours", "Remarks"),
            rows = empRecords.map { rec ->
                val meta = com.lankapos.app.core.CompanyAttendanceHelpers.parseMeta(rec.note)
                listOf(
                    rec.dateKey,
                    meta.shiftNo.toString(),
                    meta.shiftLabel,
                    rec.className,
                    com.lankapos.app.core.CompanyAttendanceHelpers.statusShortLabel(rec.status),
                    meta.checkIn,
                    meta.checkOut,
                    if (meta.lateMinutes > 0) meta.lateMinutes.toString() else "",
                    if (meta.workedMinutes > 0) com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(meta.workedMinutes / 60.0) else "",
                    if (meta.otHours > 0.0) com.lankapos.app.core.CompanyAttendanceHelpers.formatHours(meta.otHours) else "",
                    meta.remark
                )
            },
            numericColumns = setOf(1, 7, 8, 9)
        )
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeMultiSheetXlsx(listOf(overviewSheet, detailSheet))
        val safeEmp = "${employee.studentCode}_${employee.name}".replace(Regex("[^A-Za-z0-9_-]"), "_").take(26)
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").take(20)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Emp-$safeEmp-$safePeriod.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share ${employee.name} Attendance Excel"
        )
    }

    fun downloadPreFilledAttendanceTemplate(
        context: Context,
        companyName: String,
        dateKey: String,
        employees: List<TuitionStudentEntity>,
        departments: List<TuitionClassEntity>
    ): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildPreFilledAttendanceTemplateXlsx(
            companyName = companyName,
            dateKey = dateKey,
            employees = employees,
            departments = departments
        )
        val safeComp = companyName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(20).ifBlank { "Company" }
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Attendance-Template-$safeComp-$dateKey.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Open Pre-Filled Attendance Template"
        )
    }

    /**
     * Generates a print-ready A4 PDF sheet containing standard-sized Employee Attendance QR ID cards
     * (3 columns x 3 rows = 9 cards per page) for 1, selected, or all employees.
     */
    fun exportEmployeeQrSheetPdf(
        context: Context,
        shop: ShopEntity,
        employees: List<TuitionStudentEntity>,
        departments: List<TuitionClassEntity>
    ): Result<Int> = runCatching {
        require(employees.isNotEmpty()) { "Select at least 1 employee to print QR codes." }
        val deptMap = departments.associateBy { it.id }
        val pageW = 595
        val pageH = 842
        val cols = 3
        val rows = 3
        val perPage = cols * rows
        val marginX = 24f
        val marginY = 30f
        val gapX = 12f
        val gapY = 14f
        val cellW = (pageW - marginX * 2f - gapX * (cols - 1)) / cols
        val cellH = (pageH - marginY * 2f - gapY * (rows - 1)) / rows

        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var canvas = page.canvas

        employees.forEachIndexed { index, emp ->
            if (index > 0 && index % perPage == 0) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                canvas = page.canvas
            }
            val slot = index % perPage
            val r = slot / cols
            val c = slot % cols
            val left = marginX + c * (cellW + gapX)
            val top = marginY + r * (cellH + gapY)
            val deptName = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                .mapNotNull { deptMap[it]?.name }.joinToString(", ")
            val cardBmp = BarcodeUtils.generateEmployeeQrCardBitmap(
                companyName = shop.name,
                employeeName = emp.name,
                empCode = emp.studentCode,
                department = deptName,
                designation = emp.grade,
                widthPx = 360,
                heightPx = 420
            )
            try {
                val dst = Rect(left.toInt(), top.toInt(), (left + cellW).toInt(), (top + cellH).toInt())
                canvas.drawBitmap(cardBmp, null, dst, null)
            } finally {
                cardBmp.recycle()
            }
        }
        doc.finishPage(page)
        val file = File(cacheDir(context), "BILLQIVA-Employee-QR-${employees.size}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Print / Share Employee QR Sheet (${employees.size})").getOrThrow()
        employees.size
    }

    fun downloadPhoneEasyFillStudentsForm(
        context: Context,
        shopName: String,
        classNames: List<String>
    ): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildPhoneEasyFillStudentsHtml(shopName, classNames)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Phone-Student-Fill.html",
            bytes = bytes,
            mime = "text/html",
            chooserTitle = "Open in Chrome / Save Phone Student Fill Form"
        )
    }

    fun shareCategoryReportWhatsApp(
        context: Context,
        shop: ShopEntity,
        report: com.lankapos.app.core.CategoryReportData
    ): Result<Unit> = runCatching {
        val cur = shop.currency
        val msg = buildString {
            appendLine("*${shop.name} — Category Sales Report*")
            appendLine("Period: ${report.periodLabel}")
            appendLine("Bills: ${report.billsCount} | Qty: ${Money.formatQty(report.totalQtySold)}")
            appendLine("--------------------------------")
            appendLine("Net Sales: *${Money.format(report.netRevenueCents, cur)}*")
            appendLine("Gross Profit: ${Money.format(report.grossProfitCents, cur)} (${String.format(java.util.Locale.US, "%.1f", report.marginPercent)}%)")
            appendLine("Expenses: ${Money.format(report.expensesCents, cur)}")
            appendLine("*Net Profit: ${Money.format(report.netProfitCents, cur)}*")
            appendLine("--------------------------------")
            appendLine("*Category Breakdown:*")
            if (report.categories.isEmpty()) {
                appendLine("No sales in selected period.")
            } else {
                report.categories.forEachIndexed { idx, row ->
                    val sh = String.format(java.util.Locale.US, "%.1f", row.sharePercent)
                    appendLine("${idx + 1}. *${row.category}* ($sh%) — ${Money.format(row.revenueCents, cur)} | Qty ${Money.formatQty(row.qtySold)} | Profit ${Money.format(row.profitCents, cur)}")
                }
            }
            appendLine("--------------------------------")
            appendLine("Cash: ${Money.formatPlain(report.cashCents)} | Bank: ${Money.formatPlain(report.bankCents)} | Card: ${Money.formatPlain(report.cardCents)} | Credit: ${Money.formatPlain(report.creditCents)}")
            appendLine("Powered by BILLQIVA")
        }

        val waIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val waBizIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
            setPackage("com.whatsapp.w4b")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        when {
            waIntent.resolveActivity(context.packageManager) != null -> context.startActivity(waIntent)
            waBizIntent.resolveActivity(context.packageManager) != null -> context.startActivity(waBizIntent)
            else -> {
                val fallback = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, msg)
                }
                context.startActivity(Intent.createChooser(fallback, "Share Category Report via WhatsApp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun exportCategoryReportExcelXlsx(
        context: Context,
        shop: ShopEntity,
        report: com.lankapos.app.core.CategoryReportData
    ): Result<Boolean> {
        val cur = shop.currency
        val catSheet = com.lankapos.app.core.XlsxSheet(
            name = "Category Report",
            headers = listOf("Category", "Items", "Qty Sold", "Sales ($cur)", "Cost ($cur)", "Profit ($cur)", "Margin %", "Share %"),
            rows = report.categories.map { r ->
                listOf(
                    r.category,
                    r.itemCount.toString(),
                    Money.formatQty(r.qtySold),
                    Money.formatPlain(r.revenueCents),
                    Money.formatPlain(r.costCents),
                    Money.formatPlain(r.profitCents),
                    String.format(java.util.Locale.US, "%.1f", r.marginPercent),
                    String.format(java.util.Locale.US, "%.1f", r.sharePercent)
                )
            },
            numericColumns = setOf(1, 2, 3, 4, 5, 6, 7),
            footerRow = listOf(
                "TOTAL (${report.categories.size} Categories)",
                "",
                Money.formatQty(report.totalQtySold),
                Money.formatPlain(report.netRevenueCents),
                Money.formatPlain(report.totalCostCents),
                Money.formatPlain(report.grossProfitCents),
                String.format(java.util.Locale.US, "%.1f", report.marginPercent),
                "100.0"
            )
        )
        val summarySheet = com.lankapos.app.core.XlsxSheet(
            name = "Summary",
            headers = listOf("Metric", "Value"),
            rows = listOf(
                listOf("Shop Name", shop.name),
                listOf("Report Period", report.periodLabel),
                listOf("Bills Count", report.billsCount.toString()),
                listOf("Net Sales ($cur)", Money.formatPlain(report.netRevenueCents)),
                listOf("Cost of Goods ($cur)", Money.formatPlain(report.totalCostCents)),
                listOf("Gross Profit ($cur)", Money.formatPlain(report.grossProfitCents)),
                listOf("Operating Expenses ($cur)", Money.formatPlain(report.expensesCents)),
                listOf("Net Profit ($cur)", Money.formatPlain(report.netProfitCents)),
                listOf("Gross Margin %", "${String.format(java.util.Locale.US, "%.1f", report.marginPercent)}%"),
                listOf("Cash ($cur)", Money.formatPlain(report.cashCents)),
                listOf("Bank / LankaQR ($cur)", Money.formatPlain(report.bankCents)),
                listOf("Card ($cur)", Money.formatPlain(report.cardCents)),
                listOf("Credit ($cur)", Money.formatPlain(report.creditCents))
            )
        )
        val invSheet = com.lankapos.app.core.XlsxSheet(
            name = "Invoices",
            headers = listOf("Invoice", "Date", "Customer", "Status", "Payment", "Total ($cur)", "Profit ($cur)"),
            rows = report.filteredSales.map { sl ->
                listOf(
                    sl.invoiceNumber,
                    Money.formatDateTime(sl.createdAt, shop.timeZone),
                    sl.customerName.ifBlank { "Walk-in" },
                    sl.status,
                    sl.paymentMethod,
                    Money.formatPlain(sl.grandTotalCents - sl.returnedTotalCents),
                    Money.formatPlain(sl.profitCents)
                )
            },
            numericColumns = setOf(5, 6)
        )
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeMultiSheetXlsx(listOf(catSheet, summarySheet, invSheet))
        val safePeriod = report.periodLabel.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(32)
        return saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Category-Report-$safePeriod.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = "Save / Share Excel Category Report"
        )
    }

    fun exportCategoryReportPdf(
        context: Context,
        shop: ShopEntity,
        report: com.lankapos.app.core.CategoryReportData
    ): Result<Boolean> = runCatching {
        val cur = shop.currency
        val pageW = 595
        val pageH = 842
        val margin = 34f
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var c = page.canvas

        val palette = intArrayOf(
            Color.parseColor("#2563EB"),
            Color.parseColor("#059669"),
            Color.parseColor("#D97706"),
            Color.parseColor("#7C3AED"),
            Color.parseColor("#DB2777"),
            Color.parseColor("#0891B2"),
            Color.parseColor("#EA580C"),
            Color.parseColor("#4F46E5")
        )
        val pHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 19f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569"); textSize = 10.5f }
        val pSecTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 13f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pBody = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 10f }
        val pBodyBold = Paint(pBody).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pRight = Paint(pBody).apply { textAlign = Paint.Align.RIGHT }
        val pRightBold = Paint(pBodyBold).apply { textAlign = Paint.Align.RIGHT }
        val pMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 9.5f }
        val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#CBD5E1"); strokeWidth = 0.9f }

        var y = 42f
        fun ensureSpace(needed: Float) {
            if (y + needed > pageH - 42f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                c = page.canvas
                y = 40f
                c.drawText("${shop.name} — Category Report (${report.periodLabel}) • Page $pageNum", margin, y, pMuted)
                y += 18f
            }
        }

        // Top Title Bar
        c.drawText(shop.name, margin, y, pHeader)
        c.drawText("Period: ${report.periodLabel}", pageW - margin, y, Paint(pBodyBold).apply { textAlign = Paint.Align.RIGHT; color = Color.parseColor("#1E3A8A") })
        y += 16f
        c.drawText("Category-Wise Sales & Profit Executive Report", margin, y, pSub)
        c.drawText("Generated: ${Money.formatDateTime(System.currentTimeMillis(), shop.timeZone)}", pageW - margin, y, Paint(pMuted).apply { textAlign = Paint.Align.RIGHT })
        y += 10f
        c.drawLine(margin, y, pageW - margin, y, Paint().apply { color = Color.parseColor("#1D4ED8"); strokeWidth = 1.6f })
        y += 16f

        // 4 KPI Boxes
        val kpiGap = 8f
        val kpiW = (pageW - margin * 2f - kpiGap * 3f) / 4f
        val kpiH = 48f
        val kpis = listOf(
            Triple("NET SALES (${report.billsCount})", Money.format(report.netRevenueCents, cur), "#EFF6FF" to "#1D4ED8"),
            Triple("NET PROFIT", Money.format(report.netProfitCents, cur), "#ECFDF5" to if (report.netProfitCents >= 0L) "#059669" else "#DC2626"),
            Triple("GROSS MARGIN", "${String.format(java.util.Locale.US, "%.1f", report.marginPercent)}%", "#F8FAFC" to "#0F172A"),
            Triple("EXPENSES", Money.format(report.expensesCents, cur), "#FEF2F2" to "#DC2626")
        )
        kpis.forEachIndexed { i, (lbl, valTxt, colors) ->
            val left = margin + i * (kpiW + kpiGap)
            pFill.color = Color.parseColor(colors.first)
            c.drawRoundRect(left, y, left + kpiW, y + kpiH, 8f, 8f, pFill)
            c.drawRoundRect(left, y, left + kpiW, y + kpiH, 8f, 8f, pStroke)
            c.drawText(lbl, left + 8f, y + 16f, Paint(pMuted).apply { textSize = 8.2f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) })
            c.drawText(valTxt.take(18), left + 8f, y + 36f, Paint(pBodyBold).apply { textSize = 11.5f; color = Color.parseColor(colors.second) })
        }
        y += kpiH + 20f

        // Visual Category Horizontal Bar Chart
        c.drawText("Category Sales Distribution Chart", margin, y, pSecTitle)
        y += 14f
        if (report.categories.isEmpty()) {
            c.drawText("No sales recorded in the selected date period.", margin, y + 10f, pMuted)
            y += 28f
        } else {
            val maxRev = report.categories.maxOf { it.revenueCents }.coerceAtLeast(1L)
            val barTrackW = pageW - margin * 2f
            report.categories.take(12).forEachIndexed { idx, row ->
                ensureSpace(32f)
                val shareTxt = String.format(java.util.Locale.US, "%.1f%%", row.sharePercent)
                c.drawText("${row.category.take(28)} ($shareTxt)", margin, y + 10f, pBodyBold)
                c.drawText("${Money.format(row.revenueCents, cur)}  •  Qty ${Money.formatQty(row.qtySold)}", pageW - margin, y + 10f, pRight)
                y += 15f
                pFill.color = Color.parseColor("#E2E8F0")
                c.drawRoundRect(margin, y, margin + barTrackW, y + 9f, 4.5f, 4.5f, pFill)
                val fillW = (barTrackW * (row.revenueCents.toFloat() / maxRev.toFloat())).coerceAtLeast(6f)
                pFill.color = palette[idx % palette.size]
                c.drawRoundRect(margin, y, margin + fillW, y + 9f, 4.5f, 4.5f, pFill)
                y += 16f
            }
        }

        y += 8f
        ensureSpace(70f)
        c.drawText("Category Breakdown Table", margin, y, pSecTitle)
        y += 12f

        // Table Header
        val colXCat = margin + 6f
        val colXQty = margin + 205f
        val colXSales = margin + 295f
        val colXCost = margin + 382f
        val colXProfit = margin + 470f
        val colXShare = pageW - margin - 6f

        fun drawTableHeader() {
            pFill.color = Color.parseColor("#1D4ED8")
            c.drawRect(margin, y, pageW - margin, y + 22f, pFill)
            val pTh = Paint(pBodyBold).apply { color = Color.WHITE; textSize = 9.5f }
            val pThR = Paint(pTh).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("Category", colXCat, y + 14.5f, pTh)
            c.drawText("Qty", colXQty, y + 14.5f, pThR)
            c.drawText("Sales", colXSales, y + 14.5f, pThR)
            c.drawText("Cost", colXCost, y + 14.5f, pThR)
            c.drawText("Profit", colXProfit, y + 14.5f, pThR)
            c.drawText("Share", colXShare, y + 14.5f, pThR)
            y += 22f
        }

        drawTableHeader()
        report.categories.forEachIndexed { idx, row ->
            if (y + 22f > pageH - 48f) {
                ensureSpace(40f)
                drawTableHeader()
            }
            if (idx % 2 == 1) {
                pFill.color = Color.parseColor("#F8FAFC")
                c.drawRect(margin, y, pageW - margin, y + 20f, pFill)
            }
            c.drawText(row.category.take(26), colXCat, y + 13.5f, pBodyBold)
            c.drawText(Money.formatQty(row.qtySold), colXQty, y + 13.5f, pRight)
            c.drawText(Money.formatPlain(row.revenueCents), colXSales, y + 13.5f, pRightBold)
            c.drawText(Money.formatPlain(row.costCents), colXCost, y + 13.5f, pRight)
            val pProf = Paint(pRightBold).apply {
                color = if (row.profitCents >= 0L) Color.parseColor("#059669") else Color.parseColor("#DC2626")
            }
            c.drawText(Money.formatPlain(row.profitCents), colXProfit, y + 13.5f, pProf)
            c.drawText(String.format(java.util.Locale.US, "%.1f%%", row.sharePercent), colXShare, y + 13.5f, pRight)
            c.drawLine(margin, y + 20f, pageW - margin, y + 20f, Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.6f })
            y += 20f
        }

        // Totals Row
        ensureSpace(48f)
        pFill.color = Color.parseColor("#EFF6FF")
        c.drawRect(margin, y, pageW - margin, y + 24f, pFill)
        c.drawLine(margin, y, pageW - margin, y, Paint().apply { color = Color.parseColor("#1D4ED8"); strokeWidth = 1.2f })
        c.drawText("TOTAL (${report.categories.size} Categories)", colXCat, y + 15.5f, pBodyBold)
        c.drawText(Money.formatQty(report.totalQtySold), colXQty, y + 15.5f, pRightBold)
        c.drawText(Money.formatPlain(report.netRevenueCents), colXSales, y + 15.5f, pRightBold)
        c.drawText(Money.formatPlain(report.totalCostCents), colXCost, y + 15.5f, pRightBold)
        c.drawText(
            Money.formatPlain(report.grossProfitCents),
            colXProfit,
            y + 15.5f,
            Paint(pRightBold).apply { color = if (report.grossProfitCents >= 0L) Color.parseColor("#059669") else Color.parseColor("#DC2626") }
        )
        c.drawText("100%", colXShare, y + 15.5f, pRightBold)
        y += 34f

        // Payment breakdown footer
        c.drawText(
            "Cash: ${Money.format(report.cashCents, cur)}  •  Bank: ${Money.format(report.bankCents, cur)}  •  Card: ${Money.format(report.cardCents, cur)}  •  Credit: ${Money.format(report.creditCents, cur)}",
            margin,
            y,
            pMuted
        )
        c.drawText("Powered by BILLQIVA", pageW - margin, y, Paint(pMuted).apply { textAlign = Paint.Align.RIGHT })

        doc.finishPage(page)
        val baos = java.io.ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        val safePeriod = report.periodLabel.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(32)
        saveAndShareBytes(
            context = context,
            fileName = "BILLQIVA-Category-Report-$safePeriod.pdf",
            bytes = baos.toByteArray(),
            mime = "application/pdf",
            chooserTitle = "Save / Share Category Report PDF"
        ).getOrThrow()
    }

    fun exportPdfReport(context: Context, title: String, subtitle: String, rows: List<Pair<String, String>>): Result<Unit> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 11f }
        val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f }
        val pBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        var y = 48f
        c.drawText(title, 36f, y, pTitle); y += 20f
        c.drawText(subtitle, 36f, y, pSub); y += 24f
        c.drawLine(36f, y, 559f, y, pSub); y += 20f
        for ((label, value) in rows.take(36)) {
            c.drawText(label.take(48), 36f, y, pText)
            c.drawText(value.take(28), 559f, y, pBold)
            y += 19f
        }
        doc.finishPage(page)
        val file = File(cacheDir(context), "billqiva_report_${System.currentTimeMillis()}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Share PDF Report").getOrThrow()
    }

    /**
     * Shares any formatted report text directly via WhatsApp (or fallback chooser if WhatsApp is not installed).
     */
    fun shareWhatsAppText(context: Context, message: String, chooserTitle: String = "Share via WhatsApp"): Result<Unit> = runCatching {
        val waIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val waBizIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage("com.whatsapp.w4b")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        when {
            waIntent.resolveActivity(context.packageManager) != null -> context.startActivity(waIntent)
            waBizIntent.resolveActivity(context.packageManager) != null -> context.startActivity(waBizIntent)
            else -> {
                val fallback = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                }
                context.startActivity(Intent.createChooser(fallback, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /**
     * Exports any multi-sheet structured business report as a styled native Excel (.xlsx) workbook.
     */
    fun exportStructuredReportExcelXlsx(
        context: Context,
        fileBaseName: String,
        sheets: List<com.lankapos.app.core.XlsxSheet>,
        chooserTitle: String = "Save / Share Excel Report (.xlsx)"
    ): Result<Boolean> {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.writeMultiSheetXlsx(sheets)
        val safeBase = fileBaseName.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(46).ifBlank { "BILLQIVA-Report" }
        return saveAndShareBytes(
            context = context,
            fileName = "$safeBase.xlsx",
            bytes = bytes,
            mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            chooserTitle = chooserTitle
        )
    }

    /**
     * Exports a polished multi-page A4 PDF business report with KPI cards and tabular sections.
     */
    fun exportStructuredReportPdf(
        context: Context,
        shopName: String,
        reportTitle: String,
        periodLabel: String,
        filterSummary: String,
        kpis: List<Pair<String, String>>,
        sections: List<Triple<String, List<String>, List<List<String>>>>,
        fileBaseName: String
    ): Result<Boolean> = runCatching {
        val pageW = 595
        val pageH = 842
        val margin = 32f
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var c = page.canvas

        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569"); textSize = 10f }
        val pSec = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 12f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pCell = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A"); textSize = 8.8f }
        val pCellBold = Paint(pCell).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pTh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 8.8f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); textSize = 8.5f }
        val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#CBD5E1"); strokeWidth = 0.8f }
        val pRule = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.6f }

        var y = 42f
        fun newPage() {
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            c = page.canvas
            y = 38f
            c.drawText("$shopName — $reportTitle ($periodLabel) • Page $pageNum", margin, y, pMuted)
            y += 16f
        }
        fun ensure(needed: Float) {
            if (y + needed > pageH - 38f) newPage()
        }

        // Header
        c.drawText(shopName, margin, y, pTitle)
        c.drawText(periodLabel.take(32), pageW - margin, y, Paint(pCellBold).apply { textAlign = Paint.Align.RIGHT; textSize = 10f; color = Color.parseColor("#1E3A8A") })
        y += 15f
        c.drawText(reportTitle, margin, y, Paint(pSec).apply { textSize = 11.5f })
        if (filterSummary.isNotBlank()) {
            c.drawText(filterSummary.take(44), pageW - margin, y, Paint(pMuted).apply { textAlign = Paint.Align.RIGHT })
        }
        y += 9f
        c.drawLine(margin, y, pageW - margin, y, Paint().apply { color = Color.parseColor("#1D4ED8"); strokeWidth = 1.5f })
        y += 14f

        // KPI grid (up to 4 across)
        if (kpis.isNotEmpty()) {
            val cols = minOf(4, kpis.size)
            val gap = 7f
            val boxW = (pageW - margin * 2f - gap * (cols - 1)) / cols
            val boxH = 42f
            kpis.chunked(cols).forEach { chunk ->
                ensure(boxH + 10f)
                chunk.forEachIndexed { idx, (lbl, v) ->
                    val left = margin + idx * (boxW + gap)
                    pFill.color = Color.parseColor("#F8FAFC")
                    c.drawRoundRect(left, y, left + boxW, y + boxH, 6f, 6f, pFill)
                    c.drawRoundRect(left, y, left + boxW, y + boxH, 6f, 6f, pStroke)
                    c.drawText(lbl.take(20), left + 7f, y + 14f, pMuted)
                    c.drawText(v.take(20), left + 7f, y + 31f, Paint(pCellBold).apply { textSize = 10.5f; color = Color.parseColor("#1D4ED8") })
                }
                y += boxH + 10f
            }
            y += 4f
        }

        // Sections with dynamic column widths
        val tableW = pageW - margin * 2f
        for ((secTitle, headers, rows) in sections) {
            ensure(54f)
            c.drawText(secTitle, margin, y, pSec)
            y += 10f
            if (headers.isEmpty()) continue
            val colCount = headers.size
            val colW = tableW / colCount

            fun drawHeader() {
                pFill.color = Color.parseColor("#1D4ED8")
                c.drawRect(margin, y, pageW - margin, y + 19f, pFill)
                headers.forEachIndexed { ci, h ->
                    val clipped = android.text.TextUtils.ellipsize(h, android.text.TextPaint(pTh), colW - 8f, android.text.TextUtils.TruncateAt.END).toString()
                    c.drawText(clipped, margin + ci * colW + 4f, y + 13f, pTh)
                }
                y += 19f
            }

            drawHeader()
            if (rows.isEmpty()) {
                c.drawText("No records in selected period / filter.", margin + 4f, y + 13f, pMuted)
                y += 22f
            } else {
                rows.take(250).forEachIndexed { rIdx, row ->
                    if (y + 18f > pageH - 42f) {
                        newPage()
                        drawHeader()
                    }
                    if (rIdx % 2 == 1) {
                        pFill.color = Color.parseColor("#F8FAFC")
                        c.drawRect(margin, y, pageW - margin, y + 17f, pFill)
                    }
                    for (ci in 0 until colCount) {
                        val txt = row.getOrNull(ci).orEmpty()
                        val paint = if (ci == 0) pCellBold else pCell
                        val clipped = android.text.TextUtils.ellipsize(txt, android.text.TextPaint(paint), colW - 8f, android.text.TextUtils.TruncateAt.END).toString()
                        c.drawText(clipped, margin + ci * colW + 4f, y + 12f, paint)
                    }
                    c.drawLine(margin, y + 17f, pageW - margin, y + 17f, pRule)
                    y += 17f
                }
            }
            y += 14f
        }

        ensure(18f)
        c.drawText("Generated by BILLQIVA", pageW - margin, pageH - 22f, Paint(pMuted).apply { textAlign = Paint.Align.RIGHT })
        doc.finishPage(page)

        val baos = java.io.ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        val safeBase = fileBaseName.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(46).ifBlank { "BILLQIVA-Report" }
        saveAndShareBytes(
            context = context,
            fileName = "$safeBase.pdf",
            bytes = baos.toByteArray(),
            mime = "application/pdf",
            chooserTitle = "Save / Share $reportTitle PDF"
        ).getOrThrow()
    }

    fun exportInvoicePdf(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> = runCatching {
        val cur = shop.currency
        val pageW = 595
        val pageH = 842
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var c = page.canvas
        val align = if (shop.headerAlign == "LEFT") Paint.Align.LEFT else Paint.Align.CENTER
        val xHeader = if (shop.headerAlign == "LEFT") 40f else pageW / 2f
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 20f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = align }
        val pMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 11f; textAlign = align }
        val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11.5f }
        val pRight = Paint(pText).apply { textAlign = Paint.Align.RIGHT }
        val pBoldR = Paint(pRight).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pLine = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }
        var y = 48f

        fun ensureSpace(needed: Float) {
            if (y + needed > pageH - 42f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                c = page.canvas
                y = 44f
                c.drawText("${shop.name} — ${sale.invoiceNumber} (Page $pageNum)", 40f, y, pMeta.apply { textAlign = Paint.Align.LEFT })
                y += 14f; c.drawLine(40f, y, 555f, y, pLine); y += 18f
            }
        }

        if (shop.showLogo && shop.logoPath.isNotBlank()) {
            MediaStoreHelper.loadBitmapUncached(shop.logoPath)?.let { bmp ->
                val maxH = when (shop.logoSize) { "SMALL" -> 48f; "LARGE" -> 92f; else -> 68f }
                val maxW = when (shop.logoSize) { "SMALL" -> 150f; "LARGE" -> 240f; else -> 195f }
                val scale = minOf(maxW / bmp.width.coerceAtLeast(1), maxH / bmp.height.coerceAtLeast(1))
                val lw = (bmp.width * scale).toInt().coerceAtLeast(24)
                val lh = (bmp.height * scale).toInt().coerceAtLeast(24)
                val left = if (shop.headerAlign == "LEFT") 40 else (pageW - lw) / 2
                c.drawBitmap(bmp, null, Rect(left, y.toInt(), left + lw, y.toInt() + lh), null)
                bmp.recycle()
                y += lh + 20f
            }
        }
        c.drawText(shop.name, xHeader, y, pTitle); y += 18f
        if (shop.headerNote.isNotBlank()) { c.drawText(shop.headerNote, xHeader, y, pMeta); y += 14f }
        if (shop.showAddress && shop.address.isNotBlank()) { c.drawText(shop.address, xHeader, y, pMeta); y += 14f }
        if (shop.showPhone && shop.phone.isNotBlank()) { c.drawText("Tel: ${shop.phone}", xHeader, y, pMeta); y += 14f }
        val reg = buildList {
            if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
            if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
        }.joinToString("  •  ")
        if (reg.isNotBlank()) { c.drawText(reg, xHeader, y, pMeta); y += 14f }
        y += 8f; c.drawLine(40f, y, 555f, y, pLine); y += 18f

        c.drawText("Invoice: ${sale.invoiceNumber}", 40f, y, pText)
        if (shop.showDateTime) c.drawText(Money.formatDateTime(sale.createdAt, shop.timeZone), 555f, y, pRight)
        y += 16f
        if (shop.showCashier) { c.drawText("Cashier: ${sale.cashierName}", 40f, y, pText); y += 16f }
        if (shop.showCustomer && sale.customerName.isNotBlank()) { c.drawText("Customer: ${sale.customerName}", 40f, y, pText); y += 16f }
        c.drawLine(40f, y, 555f, y, pLine); y += 18f

        items.forEach { it ->
            ensureSpace(22f)
            val totalStr = Money.format(it.totalCents, cur)
            val maxLeftW = 515f - pBoldR.measureText(totalStr) - 12f
            val lineLabel = "${it.name} (${Money.formatQty(it.qty)} ${it.unit} × ${Money.formatPlain(it.unitPriceCents)})"
            val clipped = android.text.TextUtils.ellipsize(lineLabel, android.text.TextPaint(pText), maxLeftW, android.text.TextUtils.TruncateAt.END).toString()
            c.drawText(clipped, 40f, y, pText)
            c.drawText(totalStr, 555f, y, pBoldR)
            y += 18f
        }
        ensureSpace(190f)
        c.drawLine(40f, y, 555f, y, pLine); y += 20f
        c.drawText("Subtotal", 40f, y, pText); c.drawText(Money.format(sale.subtotalCents, cur), 555f, y, pRight); y += 16f
        val disc = sale.itemDiscountCents + sale.billDiscountCents
        if (shop.showDiscounts && disc > 0L) { c.drawText("Discount", 40f, y, pText); c.drawText("-${Money.format(disc, cur)}", 555f, y, pRight); y += 16f }
        if (sale.taxCents > 0L) { c.drawText("Tax (${shop.taxRate}%)", 40f, y, pText); c.drawText(Money.format(sale.taxCents, cur), 555f, y, pRight); y += 16f }
        val pTot = Paint(pBoldR).apply { textSize = 15f; color = Color.parseColor("#1D4ED8") }
        val pTotL = Paint(pText).apply { textSize = 15f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        c.drawText("GRAND TOTAL", 40f, y + 4f, pTotL); c.drawText(Money.format(sale.grandTotalCents, cur), 555f, y + 4f, pTot); y += 26f
        if (shop.showPaymentBreakdown) {
            c.drawText("Paid (${sale.paymentMethod})", 40f, y, pText); c.drawText(Money.format(sale.paidAmountCents, cur), 555f, y, pRight); y += 16f
            if (sale.changeAmountCents > 0L) { c.drawText("Change", 40f, y, pText); c.drawText(Money.format(sale.changeAmountCents, cur), 555f, y, pRight); y += 16f }
            if (sale.creditAmountCents > 0L) { c.drawText("Balance Due", 40f, y, pText); c.drawText(Money.format(sale.creditAmountCents, cur), 555f, y, pRight); y += 16f }
        }
        val pCenter = Paint(pMeta).apply { textAlign = Paint.Align.CENTER }
        if (shop.showDiscounts && disc > 0L) {
            val pSave = Paint(pCenter).apply { color = Color.parseColor("#047857"); typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
            c.drawText("You Saved ${Money.format(disc, cur)} today!", pageW / 2f, y + 10f, pSave)
            y += 20f
        }
        val footerText = shop.receiptFooter.trim().ifBlank { "Thank you! Come again." }
        c.drawText(footerText, pageW / 2f, y + 10f, pCenter); y += 18f
        if (shop.showAppBranding) c.drawText("Powered by BILLQIVA", pageW / 2f, y + 8f, pCenter)

        doc.finishPage(page)
        val file = File(cacheDir(context), "billqiva_inv_${sale.invoiceNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Share Invoice PDF").getOrThrow()
    }

    /**
     * Generates a multi-page A4 Barcode Sticker Sheet PDF automatically sized to fit the selected
     * label format and exact copy quantities across one or many products.
     */
    fun exportBarcodeLabelsPdf(
        context: Context,
        shop: ShopEntity,
        jobs: List<com.lankapos.app.core.BarcodePrintJobItem>,
        config: com.lankapos.app.core.BarcodeLabelConfig = com.lankapos.app.core.BarcodeLabelConfig()
    ): Result<Int> = runCatching {
        val cleanJobs = jobs.filter { it.copies > 0 }.map { it.copy(copies = it.copies.coerceAtMost(500)) }
        require(cleanJobs.isNotEmpty()) { "Select at least 1 label to export." }

        val dims = com.lankapos.app.hardware.ThermalPrinter.resolveEffectiveLabelDimensions(shop, config)
        val wMm = dims.widthMm.coerceIn(20, 80)
        val hMm = dims.heightMm.coerceIn(12, 60)
        // Auto-fit exact sticker count onto A4 (196mm x 277mm printable area) proportional to chosen size!
        val cols = (192 / (wMm + 4)).coerceIn(2, 5)
        val rows = (272 / (hMm + 4)).coerceIn(5, 14)
        val pageW = 595
        val pageH = 842
        val marginX = 22f
        val marginY = 24f
        val gapX = 6f
        val gapY = 6f
        val cellW = (pageW - marginX * 2f - gapX * (cols - 1)) / cols
        val cellH = (pageH - marginY * 2f - gapY * (rows - 1)) / rows
        val perPage = cols * rows

        val doc = PdfDocument()
        val cur = shop.currency
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 4f), 0f)
        }

        // Pre-render 1 high-res aspect-accurate sticker bitmap per unique job
        val rendered = cleanJobs.map { job ->
            val priceStr = if (!config.showPrice) "" else {
                val base = Money.format(job.product.sellingPriceCents, cur)
                if (config.showUnit && job.product.unit.isNotBlank()) "$base / ${job.product.unit}" else base
            }
            val bmp = BarcodeUtils.generateLabelBitmap(
                shopName = shop.name,
                productName = job.product.name,
                priceText = priceStr,
                barcodeValue = job.barcodeValue,
                widthPx = if (dims.isTwoUp) 280 else dims.dotWidthPx,
                heightPx = if (dims.isTwoUp) 216 else dims.dotHeightPx,
                config = config
            )
            bmp to job.copies
        }

        val totalLabels = rendered.sumOf { it.second }
        try {
            var slot = 0
            var pageNum = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            var canvas = page.canvas

            for ((bmp, count) in rendered) {
                repeat(count) {
                    if (slot > 0 && slot % perPage == 0) {
                        doc.finishPage(page)
                        pageNum++
                        page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                        canvas = page.canvas
                    }
                    val idxOnPage = slot % perPage
                    val r = idxOnPage / cols
                    val col = idxOnPage % cols
                    val left = marginX + col * (cellW + gapX)
                    val top = marginY + r * (cellH + gapY)
                    val dst = Rect(left.toInt() + 2, top.toInt() + 2, (left + cellW).toInt() - 2, (top + cellH).toInt() - 2)
                    canvas.drawRect(left, top, left + cellW, top + cellH, borderPaint)
                    canvas.drawBitmap(bmp, null, dst, null)
                    slot++
                }
            }
            doc.finishPage(page)
        } finally {
            rendered.forEach { it.first.recycle() }
        }

        val file = File(cacheDir(context), "billqiva_barcodes_${totalLabels}x_${System.currentTimeMillis()}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Print / Share Barcode Labels PDF ($totalLabels)").getOrThrow()
        totalLabels
    }

    fun exportCustomerStatementPdf(context: Context, shop: ShopEntity, customer: CustomerEntity, ledger: List<LedgerEntryEntity>): Result<Unit> {
        val rows = buildList {
            add("Customer" to customer.name)
            if (customer.phone.isNotBlank()) add("Phone" to customer.phone)
            add("Total Purchases" to Money.format(customer.totalPurchasesCents, shop.currency))
            add("Total Paid" to Money.format(customer.totalPaidCents, shop.currency))
            add("Balance Due" to Money.format(customer.outstandingCents, shop.currency))
            add("----" to "----")
            ledger.take(28).forEach { e ->
                add("${Money.formatDate(e.createdAt)} • ${e.entryType}" to Money.format(e.amountCents, shop.currency))
            }
        }
        return exportPdfReport(context, "${shop.name} — Customer Statement", customer.name, rows)
    }

    fun exportPurchaseOrderPdf(
        context: Context,
        shop: ShopEntity,
        po: PurchaseEntity,
        items: List<PurchaseItemEntity>
    ): Result<Boolean> {
        val cur = shop.currency
        val kpis = listOf(
            "PO Number" to po.purchaseNumber,
            "Status" to po.status,
            "Total" to Money.format(po.totalCents, cur),
            "Balance Due" to Money.format(po.outstandingCents, cur)
        )
        val itemRows = items.mapIndexed { idx, it ->
            listOf(
                (idx + 1).toString(),
                it.productName,
                Money.formatQty(it.qty),
                Money.format(it.unitCostCents, cur),
                Money.format(it.totalCents, cur)
            )
        }
        val summaryRows = listOfNotNull(
            listOf("Supplier", po.supplierName),
            listOf("Date", Money.formatDateTime(po.createdAt, shop.timeZone)),
            listOf("Total Amount", Money.format(po.totalCents, cur)),
            listOf("Paid Amount", Money.format(po.paidCents, cur)),
            listOf("Balance Due", Money.format(po.outstandingCents, cur)),
            po.notes.takeIf { it.isNotBlank() }?.let { listOf("Notes / Ref", it) }
        )
        return exportStructuredReportPdf(
            context = context,
            shopName = shop.name,
            reportTitle = "Purchase Order — ${po.purchaseNumber}",
            periodLabel = Money.formatDate(po.createdAt),
            filterSummary = "Supplier: ${po.supplierName}",
            kpis = kpis,
            sections = listOf(
                Triple("Purchased Items (${items.size})", listOf("#", "Item Name", "Qty", "Unit Cost", "Line Total"), itemRows),
                Triple("Payment & Order Summary", listOf("Field", "Details"), summaryRows)
            ),
            fileBaseName = "BILLQIVA-${po.purchaseNumber}-${po.supplierName}"
        )
    }

    fun sharePurchaseOrderText(
        context: Context,
        shop: ShopEntity,
        po: PurchaseEntity,
        items: List<PurchaseItemEntity>
    ): Result<Unit> {
        val cur = shop.currency
        val text = buildString {
            appendLine("*${shop.name} — Purchase Order*")
            appendLine("${po.purchaseNumber} • ${po.status}")
            appendLine("Supplier: ${po.supplierName}")
            appendLine("Date: ${Money.formatDateTime(po.createdAt, shop.timeZone)}")
            if (po.notes.isNotBlank()) appendLine("Note: ${po.notes}")
            appendLine("--------------------------------")
            items.forEachIndexed { idx, it ->
                appendLine("${idx + 1}. ${it.productName}")
                appendLine("   ${Money.formatQty(it.qty)} × ${Money.format(it.unitCostCents, cur)} = ${Money.format(it.totalCents, cur)}")
            }
            appendLine("--------------------------------")
            appendLine("Total: *${Money.format(po.totalCents, cur)}*")
            appendLine("Paid: ${Money.format(po.paidCents, cur)}")
            if (po.outstandingCents > 0L) appendLine("Balance Due: *${Money.format(po.outstandingCents, cur)}*")
            appendLine("Powered by BILLQIVA")
        }
        return shareWhatsAppText(context, text, "Share ${po.purchaseNumber}")
    }

    private suspend fun buildBackupJson(db: LankaPosDatabase, shopId: String): Pair<JSONObject, String> {
        db.checkpointSafely()
        val shop = db.shopDao().getShop(shopId)
        val products = db.productDao().getAllNow(shopId)
        val allCustomers = db.partyDao().observeCustomers(shopId).firstOrNull() ?: emptyList()
        val allSuppliers = db.partyDao().observeSuppliers(shopId).firstOrNull() ?: emptyList()
        val salesCount = runCatching { db.saleDao().getSalesCountNow(shopId) }.getOrDefault(0)
        val root = JSONObject().apply {
            put("app", "BILLQIVA"); put("version", 5); put("exportedAt", System.currentTimeMillis())
            put("shopName", shop?.name ?: "")
            put("salesCount", salesCount)
            if (shop != null) {
                put("shop", JSONObject().apply {
                    put("name", shop.name); put("businessType", shop.businessType)
                    put("address", shop.address); put("phone", shop.phone)
                    put("brn", shop.brn); put("tin", shop.tin)
                    put("invoicePrefix", shop.invoicePrefix); put("receiptFooter", shop.receiptFooter)
                    put("headerNote", shop.headerNote)
                })
            }
            put("products", JSONArray().apply {
                products.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id); put("name", p.name); put("barcode", p.barcode); put("sku", p.sku)
                        put("extraBarcodes", p.extraBarcodes); put("category", p.category); put("brand", p.brand); put("unit", p.unit)
                        put("purchasePriceCents", p.purchasePriceCents); put("sellingPriceCents", p.sellingPriceCents)
                        put("wholesalePriceCents", p.wholesalePriceCents); put("wholesaleMinQty", p.wholesaleMinQty)
                        put("stockQty", p.stockQty); put("minStock", p.minStock); put("supplierName", p.supplierName)
                        put("isFavorite", p.isFavorite); put("soldCount", p.soldCount)
                        put("batchNumber", p.batchNumber)
                        if (p.expiryDateMillis != null) put("expiryDateMillis", p.expiryDateMillis)
                    })
                }
            })
            put("customers", JSONArray().apply {
                allCustomers.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id); put("name", c.name); put("phone", c.phone); put("address", c.address)
                        put("creditLimitCents", c.creditLimitCents); put("discountPercent", c.discountPercent)
                        put("totalPurchasesCents", c.totalPurchasesCents); put("totalPaidCents", c.totalPaidCents)
                        put("outstandingCents", c.outstandingCents)
                    })
                }
            })
            put("suppliers", JSONArray().apply {
                allSuppliers.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("name", s.name); put("phone", s.phone); put("address", s.address)
                        put("totalPurchasedCents", s.totalPurchasedCents); put("totalPaidCents", s.totalPaidCents)
                        put("outstandingCents", s.outstandingCents)
                    })
                }
            })
        }
        val summary = "${products.size} items • ${allCustomers.size} customers • $salesCount bills"
        return root to summary
    }

    /**
     * Automatically checkpoints SQLite WAL and saves a rotating local pre-update safety snapshot
     * under `filesDir/backups/` BEFORE Android replaces the APK. Keeps the 5 newest snapshots.
     */
    suspend fun createPreUpdateSafetyBackup(
        context: Context,
        db: LankaPosDatabase,
        shopId: String,
        fromVersion: String,
        toVersion: String
    ): Result<Pair<File, String>> = runCatching {
        val (root, summary) = buildBackupJson(db, shopId)
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        val safeFrom = fromVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val safeTo = toVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val file = File(dir, "auto_pre_update_v${safeFrom}_to_v${safeTo}_${System.currentTimeMillis()}.json")
        file.writeText(root.toString(), Charsets.UTF_8)

        // Keep only the 5 newest pre-update snapshots so device storage stays lean
        val snapshots = dir.listFiles { f -> f.isFile && f.name.startsWith("auto_pre_update_") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        snapshots.drop(5).forEach { runCatching { it.delete() } }
        file to summary
    }

    fun getLatestPreUpdateBackup(context: Context): File? =
        File(context.filesDir, "backups")
            .listFiles { f -> f.isFile && f.name.startsWith("auto_pre_update_") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }

    suspend fun exportJsonBackup(context: Context, db: LankaPosDatabase, shopId: String): Result<Unit> = runCatching {
        val (root, _) = buildBackupJson(db, shopId)
        val file = File(cacheDir(context), "billqiva_backup_${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2), Charsets.UTF_8)
        shareFile(context, file, "application/json", "Save BILLQIVA Backup").getOrThrow()
    }

    suspend fun importJsonBackup(rawJson: String, db: LankaPosDatabase, shopId: String): Result<String> = runCatching {
        val root = JSONObject(rawJson)
        val appTag = root.optString("app")
        require(appTag == "BILLQIVA" || appTag == "ZELVO" || appTag == "LankaPOS" || root.has("products")) { "Not a valid BILLQIVA backup JSON file." }
        val now = System.currentTimeMillis()
        var prodCount = 0; var custCount = 0; var supCount = 0

        root.optJSONObject("shop")?.let { so ->
            val cur = db.shopDao().getShop(shopId)
            if (cur != null) {
                db.shopDao().upsert(
                    cur.copy(
                        name = so.optString("name", cur.name).ifBlank { cur.name },
                        businessType = so.optString("businessType", cur.businessType),
                        address = so.optString("address", cur.address),
                        phone = so.optString("phone", cur.phone),
                        brn = so.optString("brn", cur.brn),
                        tin = so.optString("tin", cur.tin),
                        invoicePrefix = so.optString("invoicePrefix", cur.invoicePrefix).ifBlank { cur.invoicePrefix },
                        receiptFooter = so.optString("receiptFooter", cur.receiptFooter),
                        headerNote = so.optString("headerNote", cur.headerNote),
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }

        root.optJSONArray("products")?.let { arr ->
            val list = mutableListOf<ProductEntity>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                list.add(
                    ProductEntity(
                        id = o.optString("id").ifBlank { "prd_imp_${now}_$i" },
                        shopId = shopId,
                        name = name,
                        barcode = o.optString("barcode"),
                        sku = o.optString("sku"),
                        extraBarcodes = o.optString("extraBarcodes"),
                        category = o.optString("category", "General").ifBlank { "General" },
                        brand = o.optString("brand"),
                        unit = o.optString("unit", "pcs").ifBlank { "pcs" },
                        purchasePriceCents = o.optLong("purchasePriceCents", 0L).coerceAtLeast(0L),
                        sellingPriceCents = o.optLong("sellingPriceCents", 0L).coerceAtLeast(0L),
                        wholesalePriceCents = o.optLong("wholesalePriceCents", 0L).coerceAtLeast(0L),
                        wholesaleMinQty = o.optDouble("wholesaleMinQty", 0.0).coerceAtLeast(0.0),
                        stockQty = o.optDouble("stockQty", 0.0),
                        minStock = o.optDouble("minStock", 5.0).coerceAtLeast(0.0),
                        soldCount = o.optDouble("soldCount", 0.0).coerceAtLeast(0.0),
                        isFavorite = o.optBoolean("isFavorite", false),
                        batchNumber = o.optString("batchNumber"),
                        expiryDateMillis = if (o.has("expiryDateMillis") && !o.isNull("expiryDateMillis")) o.optLong("expiryDateMillis") else null,
                        supplierName = o.optString("supplierName"),
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
            if (list.isNotEmpty()) {
                db.productDao().upsertAll(list)
                prodCount = list.size
            }
        }

        root.optJSONArray("customers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                db.partyDao().upsertCustomer(
                    CustomerEntity(
                        id = o.optString("id").ifBlank { "cus_imp_${now}_$i" },
                        shopId = shopId, name = name, phone = o.optString("phone"), address = o.optString("address"),
                        creditLimitCents = o.optLong("creditLimitCents", 0L).coerceAtLeast(0L),
                        discountPercent = o.optDouble("discountPercent", 0.0).coerceIn(0.0, 100.0),
                        totalPurchasesCents = o.optLong("totalPurchasesCents", 0L).coerceAtLeast(0L),
                        totalPaidCents = o.optLong("totalPaidCents", 0L).coerceAtLeast(0L),
                        outstandingCents = o.optLong("outstandingCents", 0L).coerceAtLeast(0L),
                        updatedAt = now, syncStatus = SyncStatus.PENDING
                    )
                )
                custCount++
            }
        }

        root.optJSONArray("suppliers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                db.partyDao().upsertSupplier(
                    SupplierEntity(
                        id = o.optString("id").ifBlank { "sup_imp_${now}_$i" },
                        shopId = shopId, name = name, phone = o.optString("phone"), address = o.optString("address"),
                        totalPurchasedCents = o.optLong("totalPurchasedCents", 0L).coerceAtLeast(0L),
                        totalPaidCents = o.optLong("totalPaidCents", 0L).coerceAtLeast(0L),
                        outstandingCents = o.optLong("outstandingCents", 0L).coerceAtLeast(0L),
                        updatedAt = now, syncStatus = SyncStatus.PENDING
                    )
                )
                supCount++
            }
        }
        "Restored $prodCount products, $custCount customers, $supCount suppliers"
    }
}
