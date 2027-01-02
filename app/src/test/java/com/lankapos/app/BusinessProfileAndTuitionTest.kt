package com.lankapos.app

import com.lankapos.app.core.BusinessProfileCatalog
import com.lankapos.app.core.BusinessWorkspaceMode
import com.lankapos.app.core.TuitionHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BusinessProfileAndTuitionTest {

    @Test
    fun catalog_coversWorldwideIndustriesWithValidUniqueProfiles() {
        val all = BusinessProfileCatalog.ALL_PROFILES
        assertTrue("Expected at least 35 global business types, got ${all.size}", all.size >= 35)
        assertEquals("All business profile IDs must be unique", all.size, all.map { it.id }.distinct().size)
        all.forEach { p ->
            assertTrue("Display name blank for ${p.id}", p.displayName.isNotBlank())
            if (!p.isManufacturingErpMode) {
                assertTrue("Default categories empty for ${p.id}", p.defaultCategories.isNotEmpty())
            }
            assertTrue("Default units empty for ${p.id}", p.defaultUnits.isNotEmpty())
            assertTrue("Invoice prefix blank for ${p.id}", p.defaultInvoicePrefix.isNotBlank())
        }
    }

    @Test
    fun resolve_detectsTuitionAndGlobalModesIncludingTyposAndSinhala() {
        val tuitionExact = BusinessProfileCatalog.resolve("Tuition Class / Academy")
        assertTrue(tuitionExact.isTuitionMode)
        assertEquals(BusinessWorkspaceMode.TUITION_EDUCATION, tuitionExact.mode)
        assertEquals("Attendance", tuitionExact.terminology.navPrimary)
        assertEquals("Classes", tuitionExact.terminology.navCatalog)
        assertEquals("Students", tuitionExact.terminology.navPeople)
        assertEquals("FEE", tuitionExact.defaultInvoicePrefix)

        // Common user spelling & Sinhala keyword resolution
        assertTrue(BusinessProfileCatalog.resolve("tusion class").isTuitionMode)
        assertTrue(BusinessProfileCatalog.resolve("ටියුෂන් පන්ති").isTuitionMode)
        assertTrue(BusinessProfileCatalog.resolve("Gym & Fitness Center").isTuitionMode)
        assertEquals("Members", BusinessProfileCatalog.resolve("Gym & Fitness Center").terminology.navPeople)

        val pharmacy = BusinessProfileCatalog.resolve("Pharmacy / Medical Store")
        assertFalse(pharmacy.isTuitionMode)
        assertEquals("Medicines", pharmacy.terminology.navCatalog)
        assertEquals("Patients", pharmacy.terminology.navPeople)
        assertTrue(pharmacy.terminology.showBatchesExpiry)

        val restaurant = BusinessProfileCatalog.resolve("Restaurant & Hotel (Dining)")
        assertEquals(BusinessWorkspaceMode.FOOD_BEVERAGE, restaurant.mode)
        assertEquals("Orders", restaurant.terminology.navPrimary)
        assertEquals("Menu", restaurant.terminology.navCatalog)

        val salon = BusinessProfileCatalog.resolve("Salon, Barber & Spa")
        assertEquals(BusinessWorkspaceMode.SERVICES, salon.mode)
        assertEquals("Services", salon.terminology.navCatalog)
        assertEquals("Clients", salon.terminology.navPeople)
        assertFalse(salon.terminology.showStockAlerts)

        // Custom unknown business name preserves user's display label safely
        val custom = BusinessProfileCatalog.resolve("Solar Panel Studio")
        assertEquals("Solar Panel Studio", custom.displayName)
        assertFalse(custom.isTuitionMode)
    }

    @Test
    fun tuitionHelpers_calculatesFeesConcessionsAndMonthRolloversAccurately() {
        assertEquals(250000L, TuitionHelpers.calculateNetFeeCents(250000L, 0.0))
        assertEquals(125000L, TuitionHelpers.calculateNetFeeCents(250000L, 50.0))
        assertEquals(0L, TuitionHelpers.calculateNetFeeCents(250000L, 100.0))
        assertEquals(0L, TuitionHelpers.calculateNetFeeCents(0L, 25.0))

        val formatted = TuitionHelpers.formatEnrolledClassIds(listOf("cls_1", "cls_2", "cls_1", " "))
        assertEquals("cls_1,cls_2", formatted)
        assertEquals(setOf("cls_1", "cls_2"), TuitionHelpers.parseEnrolledClassIds(formatted))

        assertEquals("2027-01", TuitionHelpers.shiftMonthKey("2026-12", 1))
        assertEquals("2025-12", TuitionHelpers.shiftMonthKey("2026-01", -1))
        assertEquals("Dec 2026", TuitionHelpers.formatMonthLabel("2026-12"))
        assertEquals("Free Card (100%)", TuitionHelpers.concessionLabel(100.0))
        assertEquals("Half Card (50%)", TuitionHelpers.concessionLabel(50.0))
    }

    @Test
    fun studentSpreadsheetCodec_roundTripsXlsxTemplatesAndParsesCsvConcessions() {
        // 1. PC Excel template (.xlsx) round-trip
        val xlsxBytes = com.lankapos.app.core.SpreadsheetCodec.buildExcelStudentTemplateXlsx(listOf("Grade 11 Maths", "Grade 11 Science"))
        assertTrue(com.lankapos.app.core.SpreadsheetCodec.isZipBytes(xlsxBytes))
        val parsedXlsx = com.lankapos.app.core.SpreadsheetCodec.parseStudentsFromBytes(xlsxBytes, "students.xlsx")
        assertTrue("Unexpected errors: ${parsedXlsx.errors}", parsedXlsx.errors.isEmpty())
        assertEquals(4, parsedXlsx.rows.size)
        assertEquals(0.0, parsedXlsx.rows[0].feeConcessionPercent, 0.01)
        assertEquals(listOf("Grade 11 Maths", "Grade 11 Science"), parsedXlsx.rows[1].classNames)
        assertEquals(50.0, parsedXlsx.rows[1].feeConcessionPercent, 0.01)
        assertEquals("ST2001", parsedXlsx.rows[2].studentCode)
        assertEquals(100.0, parsedXlsx.rows[2].feeConcessionPercent, 0.01)

        // 2. Phone compact sheet (.xlsx) round-trip
        val phoneSheet = com.lankapos.app.core.SpreadsheetCodec.buildPhoneCompactStudentTemplateXlsx(listOf("O/L English"))
        val parsedPhone = com.lankapos.app.core.SpreadsheetCodec.parseStudentsFromBytes(phoneSheet, "phone.xlsx")
        assertEquals(3, parsedPhone.rows.size)
        assertEquals(50.0, parsedPhone.rows[1].feeConcessionPercent, 0.01)
        assertEquals(100.0, parsedPhone.rows[2].feeConcessionPercent, 0.01)

        // 3. Phone Easy-Fill HTML form includes institute name & class list
        val htmlBytes = com.lankapos.app.core.SpreadsheetCodec.buildPhoneEasyFillStudentsHtml("Lanka Academy", listOf("Grade 11 Maths"))
        val html = htmlBytes.toString(Charsets.UTF_8)
        assertTrue(html.contains("Lanka Academy"))
        assertTrue(html.contains("Grade 11 Maths"))
        assertTrue(html.contains("BILLQIVA-Phone-Students-"))
    }

    @Test
    fun companyAttendanceProfile_disablesBarcodeAndPosAndResolvesKeywords() {
        val office = BusinessProfileCatalog.resolve("Company / Office Attendance")
        assertTrue(office.isCompanyAttendanceMode)
        assertFalse(office.isTuitionMode)
        assertEquals(BusinessWorkspaceMode.COMPANY_ATTENDANCE, office.mode)
        assertFalse("Company Attendance must hide barcode system", office.terminology.showBarcodeSystem)
        assertFalse("Company Attendance must hide POS billing", office.terminology.showPosBilling)
        assertFalse("Company Attendance must hide cash drawer", office.terminology.showCashDrawer)
        assertFalse("Company Attendance must hide receipt printer", office.terminology.showReceiptPrinter)
        assertFalse(office.terminology.showSuppliers)
        assertFalse(office.terminology.showBatchesExpiry)
        assertEquals("Departments", office.terminology.navCatalog)
        assertEquals("Employees", office.terminology.navPeople)

        // Common spelling typos & Sinhala keywords resolve into clean Company Attendance mode
        assertTrue(BusinessProfileCatalog.resolve("company attandance").isCompanyAttendanceMode)
        assertTrue(BusinessProfileCatalog.resolve("සේවක පැමිණීම").isCompanyAttendanceMode)
        assertTrue(BusinessProfileCatalog.resolve("Factory / Garment Attendance").isCompanyAttendanceMode)
        assertTrue(BusinessProfileCatalog.resolve("Construction / Site Attendance").isCompanyAttendanceMode)
        assertEquals("Workers", BusinessProfileCatalog.resolve("Construction / Site Attendance").terminology.navPeople)
    }

    @Test
    fun companyAttendanceHelpers_roundTripsMetaAndCalculatesPayableDaysAndOt() {
        val encoded = com.lankapos.app.core.CompanyAttendanceHelpers.encodeMeta(
            com.lankapos.app.core.CompanyAttendanceMeta(
                checkIn = "08:25",
                checkOut = "18:30",
                otHours = 1.5,
                remark = "Client | site"
            )
        )
        val parsed = com.lankapos.app.core.CompanyAttendanceHelpers.parseMeta(encoded)
        assertEquals("08:25", parsed.checkIn)
        assertEquals("18:30", parsed.checkOut)
        assertEquals(1.5, parsed.otHours, 0.01)
        assertEquals("Client   site", parsed.remark)

        val summary = com.lankapos.app.core.CompanyAttendanceHelpers.summarizeRecords(
            listOf(
                "PRESENT" to encoded,
                "LATE" to com.lankapos.app.core.CompanyAttendanceHelpers.encodeMeta(com.lankapos.app.core.CompanyAttendanceMeta(checkIn = "09:10", otHours = 1.0)),
                "HALF_DAY" to "",
                "LEAVE" to "",
                "ABSENT" to ""
            )
        )
        assertEquals(1, summary.presentDays)
        assertEquals(1, summary.lateDays)
        assertEquals(1, summary.halfDays)
        assertEquals(1, summary.leaveDays)
        assertEquals(1, summary.absentDays)
        assertEquals(2.5, summary.payableDays, 0.01)
        assertEquals(2.5, summary.totalOtHours, 0.01)
        assertEquals(50, summary.attendancePercent)
    }

    @Test
    fun employeeSpreadsheetCodec_roundTripsEmployeeTemplate() {
        val bytes = com.lankapos.app.core.SpreadsheetCodec.buildExcelEmployeeTemplateXlsx(listOf("Administration", "Operations"))
        assertTrue(com.lankapos.app.core.SpreadsheetCodec.isZipBytes(bytes))
        val parsed = com.lankapos.app.core.SpreadsheetCodec.parseStudentsFromBytes(bytes, "employees.xlsx")
        assertTrue("Unexpected errors: ${parsed.errors}", parsed.errors.isEmpty())
        assertEquals(4, parsed.rows.size)
        assertEquals("Kasun Perera", parsed.rows[0].name)
        assertEquals("EMP001", parsed.rows[0].studentCode)
        assertEquals("Manager", parsed.rows[0].grade)
        assertEquals(listOf("Administration"), parsed.rows[0].classNames)
        assertEquals("901234567V", parsed.rows[0].schoolName)
    }
}

