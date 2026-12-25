package com.lankapos.app

import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.ReportAnalytics
import com.lankapos.app.core.SpreadsheetCodec
import com.lankapos.app.data.local.ExpenseEntity
import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadsheetAndReportTest {

    @Test
    fun excelFullSampleRoundTripPreservesSinhalaAndNumbers() {
        val xlsxBytes = SpreadsheetCodec.buildExcelProductTemplateXlsx()
        assertTrue("Expected ZIP/XLSX header", SpreadsheetCodec.isZipBytes(xlsxBytes))

        val parsed = SpreadsheetCodec.parseProductsFromBytes(xlsxBytes, "ZELVO-Excel-Product-Template.xlsx")
        assertEquals(5, parsed.rows.size)
        assertEquals(0, parsed.skipped)

        val rice = parsed.rows[0]
        assertTrue(rice.name.contains("කීරි සම්බා"))
        assertEquals("4791000000019", rice.barcode)
        assertEquals("Groceries", rice.category)
        assertEquals("kg", rice.unit)
        assertEquals(26000L, rice.sellingPriceCents)
        assertEquals(23000L, rice.purchasePriceCents)
        assertEquals(24500L, rice.wholesalePriceCents)
        assertEquals(50.0, rice.stockQty, 0.001)
    }

    @Test
    fun phoneCompactSheetRoundTripWorks() {
        val bytes = SpreadsheetCodec.buildPhoneCompactTemplateXlsx()
        val parsed = SpreadsheetCodec.parseProductsFromBytes(bytes, "ZELVO-Phone-Sheet-Template.xlsx")
        assertEquals(3, parsed.rows.size)
        assertEquals("Anchor Milk 400g", parsed.rows[1].name)
        assertEquals(105000L, parsed.rows[1].sellingPriceCents)
        assertEquals("Dairy", parsed.rows[1].category)
    }

    @Test
    fun csvCleansExcelNumericBarcodes() {
        val csv = """
            Product Name,Barcode,Selling Price,Purchase Cost,Unit,Stock Qty,Category
            Sugar 1kg,4791000000099.0,220,190,kg,40,Groceries
            Tea 100g,4.791E+12,350,300,pkt,20,Beverages
        """.trimIndent()
        val parsed = CsvCodec.parseProducts(csv)
        assertEquals(2, parsed.rows.size)
        assertEquals("4791000000099", parsed.rows[0].barcode)
        assertEquals("4791000000000", parsed.rows[1].barcode)
    }

    @Test
    fun categoryReportAggregatesByDateRangeAndExcludesCancelled() {
        val pRice = ProductEntity(id = "p1", shopId = "s1", name = "Rice", category = "Groceries", purchasePriceCents = 20000, sellingPriceCents = 25000)
        val pMilk = ProductEntity(id = "p2", shopId = "s1", name = "Milk", category = "Dairy", purchasePriceCents = 90000, sellingPriceCents = 100000)

        val saleInRange = SaleEntity(
            id = "sal1", shopId = "s1", invoiceNumber = "INV-1", status = "COMPLETED",
            subtotalCents = 150000, itemDiscountCents = 0, billDiscountCents = 0, taxCents = 0,
            grandTotalCents = 150000, totalCostCents = 130000, profitCents = 20000,
            cashPaidCents = 150000, paidAmountCents = 150000, createdAt = 2000L
        )
        val saleCancelled = saleInRange.copy(id = "sal2", invoiceNumber = "INV-2", status = "CANCELLED")
        val saleOutOfRange = saleInRange.copy(id = "sal3", invoiceNumber = "INV-3", createdAt = 9000L)

        val items = listOf(
            SaleItemEntity(id = "i1", saleId = "sal1", shopId = "s1", productId = "p1", name = "Rice", unit = "kg", qty = 2.0, purchasePriceCents = 20000, unitPriceCents = 25000, totalCents = 50000),
            SaleItemEntity(id = "i2", saleId = "sal1", shopId = "s1", productId = "p2", name = "Milk", unit = "pkt", qty = 1.0, purchasePriceCents = 90000, unitPriceCents = 100000, totalCents = 100000),
            SaleItemEntity(id = "i3", saleId = "sal2", shopId = "s1", productId = "p2", name = "Milk", unit = "pkt", qty = 1.0, purchasePriceCents = 90000, unitPriceCents = 100000, totalCents = 100000)
        )
        val expenses = listOf(
            ExpenseEntity(id = "e1", shopId = "s1", category = "UTILITIES", description = "Power", amountCents = 5000, createdAt = 2500L)
        )

        val report = ReportAnalytics.computeCategoryReport(
            periodLabel = "Test Day",
            startMillis = 1000L,
            endMillis = 5000L,
            sales = listOf(saleInRange, saleCancelled, saleOutOfRange),
            saleItems = items,
            products = listOf(pRice, pMilk),
            expenses = expenses
        )

        assertEquals(1, report.billsCount)
        assertEquals(150000L, report.netRevenueCents)
        assertEquals(20000L, report.grossProfitCents)
        assertEquals(15000L, report.netProfitCents)
        assertEquals(2, report.categories.size)
        // Sorted by revenue descending: Dairy (100000) then Groceries (50000)
        assertEquals("Dairy", report.categories[0].category)
        assertEquals(100000L, report.categories[0].revenueCents)
        assertEquals(10000L, report.categories[0].profitCents)
        assertEquals(66.67, report.categories[0].sharePercent, 0.1)

        assertEquals("Groceries", report.categories[1].category)
        assertEquals(50000L, report.categories[1].revenueCents)
        assertEquals(10000L, report.categories[1].profitCents)
    }
}
