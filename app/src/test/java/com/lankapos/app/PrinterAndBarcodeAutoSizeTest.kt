package com.lankapos.app

import com.lankapos.app.core.BarcodeLabelSize
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.hardware.ThermalPrinter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterAndBarcodeAutoSizeTest {
    @Test
    fun detectPrinterSpec_recognizes80mmWidePrinters() {
        val spec = ThermalPrinter.detectPrinterSpec("XP-80C Bluetooth", "00:11:22:33:44:55", "BLUETOOTH")
        assertEquals(80, spec.paperWidthMm)
        assertEquals(576, spec.dotWidthPx)
        assertFalse(spec.isLabelPrinter)
        assertEquals(BarcodeLabelSize.ROLL_80_2UP, spec.suggestedLabelSize)
    }

    @Test
    fun detectPrinterSpec_recognizes58mmPortablePrinters() {
        val spec = ThermalPrinter.detectPrinterSpec("MTP-2", "00:11:22:33:44:66", "BLUETOOTH")
        assertEquals(58, spec.paperWidthMm)
        assertEquals(384, spec.dotWidthPx)
        assertFalse(spec.isLabelPrinter)
        assertEquals(BarcodeLabelSize.ROLL_58, spec.suggestedLabelSize)
    }

    @Test
    fun detectPrinterSpec_recognizesTsplBarcodeLabelPrinters() {
        val spec = ThermalPrinter.detectPrinterSpec("XP-365B", "00:11:22:33:44:77", "BLUETOOTH")
        assertTrue(spec.isLabelPrinter)
        assertEquals(BarcodeLabelSize.LABEL_40x30, spec.suggestedLabelSize)

        val wideLabel = ThermalPrinter.detectPrinterSpec("Xprinter XP-420B", "", "USB")
        assertTrue(wideLabel.isLabelPrinter)
        assertEquals(BarcodeLabelSize.LABEL_50x30, wideLabel.suggestedLabelSize)
    }

    @Test
    fun resolveEffectiveSizes_honorsAutoAndManualOverrides() {
        val auto80Shop = ShopEntity(id = "s1", name = "Test", paperWidthMm = 0, printerType = "BLUETOOTH", printerName = "EPSON TM-T82")
        assertEquals(80, ThermalPrinter.resolveEffectiveReceiptWidthMm(auto80Shop))
        assertEquals(BarcodeLabelSize.ROLL_80_2UP, ThermalPrinter.resolveEffectiveLabelSize(auto80Shop, BarcodeLabelSize.AUTO))
        assertEquals(BarcodeLabelSize.LABEL_40x30, ThermalPrinter.resolveEffectiveLabelSize(auto80Shop, BarcodeLabelSize.LABEL_40x30))

        val manual58Shop = auto80Shop.copy(paperWidthMm = 58)
        assertEquals(58, ThermalPrinter.resolveEffectiveReceiptWidthMm(manual58Shop))
        assertEquals(BarcodeLabelSize.ROLL_58, ThermalPrinter.resolveEffectiveLabelSize(manual58Shop, BarcodeLabelSize.AUTO))
    }

    @Test
    fun generateEan13_alwaysProducesValidCheckDigit() {
        repeat(25) { idx ->
            val code = BarcodeUtils.generateEan13(1700000000000L + idx * 31L)
            assertEquals(13, code.length)
            assertTrue("Generated EAN-13 should start with in-store prefix 200", code.startsWith("200"))
            assertTrue("Generated EAN-13 check digit must be valid: $code", BarcodeUtils.isValidEan13(code))
        }
    }
}
