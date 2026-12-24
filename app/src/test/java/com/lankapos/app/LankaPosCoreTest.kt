package com.lankapos.app

import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.Money
import com.lankapos.app.core.PinCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LankaPosCoreTest {

    @Test
    fun money_exactIntegerCentsNoDrift() {
        val c1 = Money.toCents(0.1)
        val c2 = Money.toCents(0.2)
        assertEquals(30L, c1 + c2)
        assertEquals(0.3, Money.fromCents(c1 + c2), 0.0)
        assertEquals(10000L, List(1000) { Money.toCents(0.1) }.sum())
        assertEquals("LKR 1,250.50", Money.format(125050L, "LKR"))
    }

    @Test
    fun money_discountsTaxChangeCreditAndProfit() {
        assertEquals(45000L, Money.lineTotalCents(3.0, 15050L, 150L))
        assertEquals(12500L, Money.discountCents(100000L, 12.5, isPercent = true))
        assertEquals(10000L, Money.discountCents(10000L, 250.0, isPercent = false))

        // Tax disabled by default
        assertEquals(0L, Money.taxCents(100000L, 18.0, taxEnabled = false))
        assertEquals(18000L, Money.taxCents(100000L, 18.0, taxEnabled = true))

        assertEquals(20000L, Money.changeCents(120000L, 100000L))
        assertEquals(0L, Money.creditDueCents(120000L, 100000L))
        assertEquals(100000L, Money.paidTowardCents(120000L, 100000L))

        assertEquals(0L, Money.changeCents(60000L, 100000L))
        assertEquals(40000L, Money.creditDueCents(60000L, 100000L))
        assertEquals(60000L, Money.paidTowardCents(60000L, 100000L))

        // Real COGS-based profit
        assertEquals(25000L, Money.profitCents(100000L, 75000L))
        assertEquals(-5000L, Money.profitCents(70000L, 75000L))
    }

    @Test
    fun money_invoiceNumberFormat() {
        val inv1 = Money.generateInvoiceNumber("INV", 7L, 1_766_580_000_000L, "Asia/Colombo", "AA1")
        val inv2 = Money.generateInvoiceNumber("INV", 8L, 1_766_580_000_000L, "Asia/Colombo", "BB2")
        assertTrue(inv1.startsWith("INV-"))
        assertTrue(inv1.endsWith("-0007-AA1"))
        assertNotEquals(inv1, inv2)
    }

    @Test
    fun pinCrypto_hashesAndVerifiesSafely() {
        assertTrue(PinCrypto.isValidPinFormat("1234"))
        assertFalse(PinCrypto.isValidPinFormat("12"))
        assertFalse(PinCrypto.isValidPinFormat("abcd"))
        val hashed = PinCrypto.hashPin("5678")
        assertFalse(hashed.hash.contains("5678"))
        assertTrue(PinCrypto.verifyPin("5678", hashed.hash, hashed.salt))
        assertFalse(PinCrypto.verifyPin("5679", hashed.hash, hashed.salt))
    }

    @Test
    fun csvCodec_priorityAliasesAndSinhalaTamilUtf8() {
        val csv = "\uFEFFName,Barcode,SKU,Category,Purchase Price,Selling Price,Wholesale Price,Stock,Unit\n" +
            "\"Rice, Samba 5kg\",4791234567890,RICE5,Groceries,1100.00,1350.00,1280.00,25,bag\n" +
            "\"කිරි පිටි\",4799876543210,MILK,Dairy,850,990,940,12,pcs\n" +
            "\"தேநீர்\",4790001112223,TEA,Beverages,400,520,480,40,pkt\n"
        val res = CsvCodec.parseProducts(csv)
        assertEquals(3, res.rows.size)
        assertEquals(110000L, res.rows[0].purchasePriceCents)
        assertEquals(135000L, res.rows[0].sellingPriceCents) // NOT shadowed by Purchase Price!
        assertEquals("කිරි පිටි", res.rows[1].name)
        assertEquals("தேநீர்", res.rows[2].name)

        val out = CsvCodec.exportExcelCsv(listOf("Name"), listOf(listOf("A, \"B\""))).toString(Charsets.UTF_8)
        assertTrue(out.startsWith("\uFEFF"))
        assertTrue(out.contains("\"A, \"\"B\"\"\""))
    }

    @Test
    fun barcodeUtils_ean13CheckDigit() {
        assertEquals(1, BarcodeUtils.calculateEan13CheckDigit("400638133393")) // 4006381333931
        assertEquals(7, BarcodeUtils.calculateEan13CheckDigit("590123412345")) // 5901234123457
        val gen = BarcodeUtils.generateEan13(123456789L)
        assertEquals(13, gen.length)
        assertTrue(gen.startsWith("200"))
        assertEquals(BarcodeUtils.calculateEan13CheckDigit(gen.take(12)), gen.last().digitToInt())
    }
}
