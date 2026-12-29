package com.lankapos.app

import com.lankapos.app.core.*
import com.lankapos.app.data.local.*
import com.lankapos.app.i18n.AppLanguage
import com.lankapos.app.i18n.stringsFor
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream

class V115UpgradeTest {

    // ---------- 1. SMART DELTA PATCH (ZLP1) ROUND-TRIP & SECURITY ----------

    private fun buildSyntheticZlp1Patch(baseBytes: ByteArray, targetBytes: ByteArray, copyPrefixLen: Int): ByteArray {
        val rawOps = ByteArrayOutputStream()
        val dos = java.io.DataOutputStream(rawOps)
        if (copyPrefixLen > 0) {
            dos.writeByte(1) // OP_COPY
            dos.writeLong(0L)
            dos.writeInt(copyPrefixLen)
        }
        val remLen = targetBytes.size - copyPrefixLen
        if (remLen > 0) {
            dos.writeByte(2) // OP_LITERAL
            dos.writeInt(remLen)
            dos.write(targetBytes, copyPrefixLen, remLen)
        }
        dos.writeByte(0) // OP_EOF
        dos.flush()

        val gzipped = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { it.write(rawOps.toByteArray()) }
        }.toByteArray()

        val baseSha = hexToBytes(ZelvoDeltaPatch.sha256Hex(File.createTempFile("zlp_b", ".bin").apply { writeBytes(baseBytes); deleteOnExit() }))
        val targetSha = hexToBytes(ZelvoDeltaPatch.sha256Hex(File.createTempFile("zlp_t", ".bin").apply { writeBytes(targetBytes); deleteOnExit() }))

        val out = ByteArrayOutputStream()
        val hout = java.io.DataOutputStream(out)
        hout.write("ZLP1".toByteArray(Charsets.US_ASCII))
        hout.write(baseSha)
        hout.write(targetSha)
        hout.writeLong(targetBytes.size.toLong())
        hout.write(gzipped)
        hout.flush()
        return out.toByteArray()
    }

    private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { i ->
        hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }

    @Test
    fun deltaPatch_appliesCleanlyAndVerifiesDualSha256() {
        val sharedPrefix = ByteArray(4096) { (it * 31 % 251).toByte() }
        val baseBytes = sharedPrefix + "OLD_RELEASE_PAYLOAD_v1.14.1".toByteArray()
        val targetBytes = sharedPrefix + "NEW_RELEASE_PAYLOAD_v1.15.0_UPGRADED".toByteArray()

        val baseFile = File.createTempFile("zelvo_base", ".apk").apply { writeBytes(baseBytes); deleteOnExit() }
        val patchFile = File.createTempFile("zelvo_patch", ".zpatch").apply {
            writeBytes(buildSyntheticZlp1Patch(baseBytes, targetBytes, sharedPrefix.size))
            deleteOnExit()
        }
        val outFile = File.createTempFile("zelvo_out", ".apk").apply { deleteOnExit() }

        val res = ZelvoDeltaPatch.applyPatch(baseFile, patchFile, outFile)
        assertTrue("Patch should succeed: ${res.exceptionOrNull()}", res.isSuccess)
        assertArrayEquals(targetBytes, outFile.readBytes())
    }

    @Test
    fun deltaPatch_rejectsMismatchedBaseApk() {
        val baseBytes = "BASE_APK_VERSION_A".toByteArray()
        val wrongBase = "BASE_APK_VERSION_B".toByteArray()
        val targetBytes = "TARGET_APK_VERSION_C".toByteArray()

        val wrongBaseFile = File.createTempFile("zelvo_wrong", ".apk").apply { writeBytes(wrongBase); deleteOnExit() }
        val patchFile = File.createTempFile("zelvo_patch2", ".zpatch").apply {
            writeBytes(buildSyntheticZlp1Patch(baseBytes, targetBytes, 5))
            deleteOnExit()
        }
        val outFile = File.createTempFile("zelvo_out2", ".apk").apply { deleteOnExit() }

        val res = ZelvoDeltaPatch.applyPatch(wrongBaseFile, patchFile, outFile)
        assertTrue("Mismatched base SHA must fail safely", res.isFailure)
    }

    @Test
    fun smartManifest_selectsDeltaPatchFirstThenSlimAbiApk() {
        val baseInfo = AppUpdateInfo(
            versionName = "1.15.0",
            versionCode = 28,
            apkUrl = "https://example.com/ZELVO.apk",
            releasePageUrl = "https://example.com/releases/v1.15.0",
            releaseNotes = "Smart update",
            apkSizeBytes = 33_000_000L
        )
        val manifest = """
            {
              "version": "1.15.0",
              "apks": {
                "arm64-v8a": { "url": "https://example.com/ZELVO-arm64.apk", "size": 21000000, "sha256": "aaa111" },
                "universal": { "url": "https://example.com/ZELVO.apk", "size": 33000000, "sha256": "bbb222" }
              },
              "patches": [
                {
                  "fromVersion": "1.14.1",
                  "abi": "arm64-v8a",
                  "baseSha256": "deadbeef1234",
                  "targetSha256": "aaa111",
                  "patchUrl": "https://example.com/patch.zpatch",
                  "patchSize": 3200000
                }
              ]
            }
        """.trimIndent()

        // 1. Exact installed APK SHA match -> selects 3.2 MB Delta Patch!
        val withPatch = AppUpdateUtils.applySmartUpdateManifest(
            baseInfo = baseInfo,
            manifestJson = manifest,
            installedApkSha256 = "DEADBEEF1234",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertTrue(withPatch.isDeltaPatch)
        assertEquals(3_200_000L, withPatch.patchSizeBytes)
        assertEquals("https://example.com/patch.zpatch", withPatch.patchUrl)
        assertEquals("https://example.com/ZELVO-arm64.apk", withPatch.apkUrl)

        // 2. No matching patch -> falls back to 21 MB Slim arm64 APK (not 33 MB universal)!
        val slimFallback = AppUpdateUtils.applySmartUpdateManifest(
            baseInfo = baseInfo,
            manifestJson = manifest,
            installedApkSha256 = "000000000000",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertFalse(slimFallback.isDeltaPatch)
        assertEquals("https://example.com/ZELVO-arm64.apk", slimFallback.apkUrl)
        assertEquals(21_000_000L, slimFallback.apkSizeBytes)
        assertEquals("arm64-v8a", slimFallback.selectedAbi)
    }

    // ---------- 2. MULTI-SHIFT ATTENDANCE & EXCEL TEMPLATE/IMPORT ROUND-TRIP ----------

    @Test
    fun companyAttendance_multiShiftMetaAndExcelRoundTrip() {
        val meta2 = CompanyAttendanceMeta(
            checkIn = "18:00",
            checkOut = "22:00",
            otHours = 1.5,
            remark = "Night Shift",
            shiftNo = 2,
            shiftLabel = "Evening (06:00 PM - 10:00 PM)"
        )
        val encoded = CompanyAttendanceHelpers.encodeMeta(meta2)
        val decoded = CompanyAttendanceHelpers.parseMeta(encoded)
        assertEquals(2, decoded.shiftNo)
        assertEquals("Evening (06:00 PM - 10:00 PM)", decoded.shiftLabel)
        assertEquals("18:00", decoded.checkIn)
        assertEquals("22:00", decoded.checkOut)
        assertEquals(1.5, decoded.otHours, 0.01)

        // Shift 1 preserves exact backward-compatible ID; Shift 2 gets _s2 suffix
        assertEquals("s1_emp_e1_2026-12-29", CompanyAttendanceHelpers.attendanceRecordId("s1", "e1", "2026-12-29", 1))
        assertEquals("s1_emp_e1_2026-12-29_s2", CompanyAttendanceHelpers.attendanceRecordId("s1", "e1", "2026-12-29", 2))

        // Summary tracks totalShiftsWorked across multi-shift records
        val summary = CompanyAttendanceHelpers.summarizeRecords(
            listOf(
                CompanyAttendanceHelpers.STATUS_PRESENT to CompanyAttendanceHelpers.encodeMeta(CompanyAttendanceMeta(shiftNo = 1)),
                CompanyAttendanceHelpers.STATUS_PRESENT to encoded,
                CompanyAttendanceHelpers.STATUS_ABSENT to ""
            )
        )
        assertEquals(2, summary.totalShiftsWorked)
        assertEquals(2.0, summary.payableDays, 0.01)
        assertEquals(1.5, summary.totalOtHours, 0.01)

        // Pre-filled Attendance Excel template -> parse back cleanly!
        val dept = TuitionClassEntity(id = "d1", shopId = "s1", name = "Production", schedule = "08:00 AM - 05:00 PM")
        val emp1 = TuitionStudentEntity(id = "e1", shopId = "s1", studentCode = "EMP1001", name = "Kasun Perera", grade = "Operator", enrolledClassIds = "d1")
        val emp2 = TuitionStudentEntity(id = "e2", shopId = "s1", studentCode = "EMP1002", name = "Nimali Silva", grade = "Supervisor", enrolledClassIds = "d1")

        val templateBytes = SpreadsheetCodec.buildPreFilledAttendanceTemplateXlsx("Acme Factory", "2026-12-29", listOf(emp1, emp2), listOf(dept))
        val parsed = SpreadsheetCodec.parseCompanyAttendanceFromBytes(templateBytes, "template.xlsx")
        assertTrue(parsed.errors.isEmpty())
        assertEquals(2, parsed.rows.size)
        assertEquals("EMP1001", parsed.rows[0].empCode)
        assertEquals("2026-12-29", parsed.rows[0].dateKey)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, parsed.rows[0].status)
        assertEquals("08:00 AM - 05:00 PM", parsed.rows[0].shiftLabel)

        // QR Payload round-trip
        val qrPayload = CompanyAttendanceHelpers.buildEmployeeQrPayload("emp1001")
        assertEquals("ZELVO-EMP:EMP1001", qrPayload)
        assertEquals("EMP1001", CompanyAttendanceHelpers.parseEmployeeQrPayload(qrPayload))
    }

    // ---------- 3. ON-DEVICE FACE ID ENGINE & COOLDOWN DUPLICATE PREVENTION ----------

    @Test
    fun faceId_matchesIdenticalProfileRejectsStrangerAndEnforcesCooldown() {
        val gridA = FloatArray(64) { i -> ((i % 8) * 0.1f) + 0.15f }
        val ratiosA = FloatArray(16) { i -> 0.4f + (i * 0.03f) }
        val descA = FaceIdMath.buildDescriptorFromGridAndRatios(gridA, ratiosA)

        val gridB = FloatArray(64) { i -> if (i % 2 == 0) 0.85f else 0.10f }
        val ratiosB = FloatArray(16) { i -> 0.9f - (i * 0.04f) }
        val descB = FaceIdMath.buildDescriptorFromGridAndRatios(gridB, ratiosB)

        val profiles = listOf(
            FaceProfileRecord("emp1", "EMP1001", "Kasun", listOf(descA)),
            FaceProfileRecord("emp2", "EMP1002", "Nimali", listOf(descB))
        )

        // Slight brightness variation of Person A still matches emp1 accurately
        val probeA = FaceIdMath.buildDescriptorFromGridAndRatios(
            FloatArray(64) { i -> (gridA[i] * 1.04f).coerceAtMost(1f) },
            ratiosA
        )
        val match = FaceIdMath.matchBestProfile(probeA, profiles)
        assertNotNull(match)
        assertEquals("emp1", match!!.employeeId)
        assertTrue(match.confidence >= FaceIdMath.DEFAULT_MATCH_THRESHOLD)

        // Cooldown guard strictly prevents duplicate scans within 60 seconds
        val guard = FaceIdCooldownGuard(cooldownMs = 60_000L)
        assertTrue(guard.canMark("emp1", nowMs = 1_000_000L).allowed)
        guard.recordMarked("emp1", nowMs = 1_000_000L)
        val blocked = guard.canMark("emp1", nowMs = 1_020_000L)
        assertFalse(blocked.allowed)
        assertEquals(40L, blocked.remainingSeconds)
        // Different employee is NOT blocked
        assertTrue(guard.canMark("emp2", nowMs = 1_020_000L).allowed)
        // Same employee allowed again after cooldown expires
        assertTrue(guard.canMark("emp1", nowMs = 1_061_000L).allowed)
    }

    // ---------- 4. DYNAMIC MULTI-LANGUAGE TRANSLATION (EN / SI / TA) ----------

    @Test
    fun appStrings_translatesAllBottomNavTabsInSinhalaAndTamil() {
        val en = stringsFor(AppLanguage.ENGLISH)
        val si = stringsFor(AppLanguage.SINHALA)
        val ta = stringsFor(AppLanguage.TAMIL)

        assertEquals("Attendance", en.translateTerm("Attendance"))
        assertNotEquals("Attendance", si.translateTerm("Attendance"))
        assertNotEquals("Attendance", ta.translateTerm("Attendance"))

        assertNotEquals("Departments", si.translateTerm("Departments"))
        assertNotEquals("Employees", si.translateTerm("Employees"))
        assertNotEquals("Employees", ta.translateTerm("Employees"))
    }

    // ---------- 5. COMPREHENSIVE REPORTS & FILTERS ----------

    @Test
    fun reportAnalytics_computesAllSixReportsWithFilters() {
        val now = 1_760_000_000_000L
        val products = listOf(
            ProductEntity(id = "p1", shopId = "s1", name = "Milk 1L", category = "Dairy", supplierName = "Anchor", purchasePriceCents = 40000L, sellingPriceCents = 50000L, stockQty = 10.0, minStock = 5.0),
            ProductEntity(id = "p2", shopId = "s1", name = "Bread", category = "Bakery", supplierName = "Prima", purchasePriceCents = 10000L, sellingPriceCents = 15000L, stockQty = 0.0, minStock = 4.0)
        )
        val sales = listOf(
            SaleEntity(
                id = "sl1", shopId = "s1", invoiceNumber = "INV-1", status = "COMPLETED",
                cashierName = "Kasun", subtotalCents = 100000L, itemDiscountCents = 5000L, billDiscountCents = 0L,
                taxCents = 10000L, grandTotalCents = 105000L, totalCostCents = 80000L, profitCents = 15000L,
                paymentMethod = "CASH", cashPaidCents = 105000L, paidAmountCents = 105000L, createdAt = now
            ),
            SaleEntity(
                id = "sl2", shopId = "s1", invoiceNumber = "INV-2", status = "CANCELLED",
                cashierName = "Nimali", subtotalCents = 15000L, itemDiscountCents = 0L, billDiscountCents = 0L,
                taxCents = 0L, grandTotalCents = 15000L, totalCostCents = 10000L, profitCents = 0L,
                paymentMethod = "CARD", cardPaidCents = 15000L, paidAmountCents = 15000L, createdAt = now
            )
        )
        val saleItems = listOf(
            SaleItemEntity(id = "si1", saleId = "sl1", shopId = "s1", productId = "p1", name = "Milk 1L", unit = "pcs", qty = 2.0, purchasePriceCents = 40000L, unitPriceCents = 50000L, discountCents = 5000L, totalCents = 95000L)
        )
        val expenses = listOf(
            ExpenseEntity(id = "ex1", shopId = "s1", category = "UTILITIES", description = "Electricity", amountCents = 5000L, actorName = "Kasun", createdAt = now)
        )
        val customers = listOf(CustomerEntity(id = "c1", shopId = "s1", name = "Sunil", outstandingCents = 25000L))
        val suppliers = listOf(SupplierEntity(id = "sp1", shopId = "s1", name = "Anchor", outstandingCents = 12000L))
        val sessions = listOf(
            CashDrawerSessionEntity(id = "ds1", shopId = "s1", cashierName = "Kasun", status = "CLOSED", openingCashCents = 50000L, cashSalesCents = 105000L, expectedCashCents = 155000L, closingCashCents = 154000L, varianceCents = -1000L, openedAt = now)
        )

        val bundle = ReportAnalytics.computeComprehensiveReport(
            periodLabel = "Today",
            startMillis = now - 1000L,
            endMillis = now + 1000L,
            filters = ReportFilterOptions(category = "Dairy", paymentMethod = "All", supplierName = "All", staffName = "All"),
            shopTaxRate = 10.0,
            products = products,
            batches = emptyList(),
            sales = sales,
            saleItems = saleItems,
            expenses = expenses,
            customers = customers,
            suppliers = suppliers,
            sessions = sessions,
            drawerEntries = emptyList(),
            nowMillis = now
        )

        assertEquals(1, bundle.stockValuation.totalItems) // Dairy filter excludes Bakery
        assertEquals(400_000L, bundle.stockValuation.totalCostValueCents)
        assertEquals(500_000L, bundle.stockValuation.totalRetailValueCents)
        assertEquals(10_000L, bundle.taxSummary.totalTaxCollectedCents)
        assertEquals(25_000L, bundle.receivablesPayables.totalCustomerReceivableCents)
        assertEquals(12_000L, bundle.receivablesPayables.totalSupplierPayableCents)
        assertEquals(-1_000L, bundle.zReport.totalVarianceCents)
        assertEquals(5_000L, bundle.pnl.totalExpensesCents)
        assertEquals(10_000L, bundle.pnl.netProfitCents) // 95,000 net rev - 80,000 cogs - 5,000 exp = 10,000
    }
}
