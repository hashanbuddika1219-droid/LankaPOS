package com.lankapos.app

import com.lankapos.app.core.BarcodeLabelSize
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.hardware.PrinterWorkMode
import com.lankapos.app.hardware.ThermalPrinter
import org.junit.Assert.assertArrayEquals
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
        assertFalse(spec.isDualMode)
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
    fun detectPrinterSpec_recognizesDualModeXp365bAndWideTsplPrinters() {
        val spec = ThermalPrinter.detectPrinterSpec("XP-365B", "28:D4:1E:28:56:A1", "BLUETOOTH")
        assertTrue(spec.isLabelPrinter)
        assertTrue(spec.isDualMode)
        assertEquals(80, spec.paperWidthMm)
        assertEquals(576, spec.dotWidthPx)
        assertEquals(BarcodeLabelSize.LABEL_40x30, spec.suggestedLabelSize)

        val wideLabel = ThermalPrinter.detectPrinterSpec("Xprinter XP-420B", "", "USB")
        assertTrue(wideLabel.isLabelPrinter)
        assertEquals(80, wideLabel.paperWidthMm)
        assertEquals(BarcodeLabelSize.LABEL_50x30, wideLabel.suggestedLabelSize)
    }

    @Test
    fun resolveEffectiveSizes_honorsAutoAndManualOverrides() {
        val auto80Shop = ShopEntity(id = "s1", name = "Test", paperWidthMm = 0, printerType = "BLUETOOTH", printerName = "EPSON TM-T82")
        assertEquals(80, ThermalPrinter.resolveEffectiveReceiptWidthMm(auto80Shop))
        assertEquals(BarcodeLabelSize.ROLL_80_2UP, ThermalPrinter.resolveEffectiveLabelSize(auto80Shop, BarcodeLabelSize.AUTO, PrinterWorkMode.AUTO))
        assertEquals(BarcodeLabelSize.LABEL_40x30, ThermalPrinter.resolveEffectiveLabelSize(auto80Shop, BarcodeLabelSize.LABEL_40x30, PrinterWorkMode.AUTO))

        val manual58Shop = auto80Shop.copy(paperWidthMm = 58)
        assertEquals(58, ThermalPrinter.resolveEffectiveReceiptWidthMm(manual58Shop))
        assertEquals(BarcodeLabelSize.ROLL_58, ThermalPrinter.resolveEffectiveLabelSize(manual58Shop, BarcodeLabelSize.AUTO, PrinterWorkMode.AUTO))
    }

    @Test
    fun oneButtonWorkMode_switchesXp365bBetweenLabelTsplAndReceiptEscPos() {
        val xp365Shop = ShopEntity(id = "s2", name = "Shop", paperWidthMm = 0, printerType = "BLUETOOTH", printerName = "XP-365B")

        // AUTO defaults XP-365B safely to LABEL_TSPL (bills use GAP 0, barcodes use 40x30 stickers)
        assertEquals(PrinterWorkMode.LABEL_TSPL, ThermalPrinter.resolveEffectiveWorkMode(xp365Shop, PrinterWorkMode.AUTO))
        assertEquals(BarcodeLabelSize.LABEL_40x30, ThermalPrinter.resolveEffectiveLabelSize(xp365Shop, BarcodeLabelSize.AUTO, PrinterWorkMode.AUTO))

        // 1-button switch to RECEIPT_ESCPOS flips auto barcodes to 80mm 2-Up ESC/POS roll
        assertEquals(PrinterWorkMode.RECEIPT_ESCPOS, ThermalPrinter.resolveEffectiveWorkMode(xp365Shop, PrinterWorkMode.RECEIPT_ESCPOS))
        assertEquals(BarcodeLabelSize.ROLL_80_2UP, ThermalPrinter.resolveEffectiveLabelSize(xp365Shop, BarcodeLabelSize.AUTO, PrinterWorkMode.RECEIPT_ESCPOS))
    }

    @Test
    fun tsplContinuousAndUtilityPayloads_preventEndlessFeed() {
        val hdr = ThermalPrinter.buildTsplContinuousHeader(76, 92)
        assertTrue(hdr.contains("SIZE 76 mm, 92 mm\r\n"))
        assertTrue(hdr.contains("GAP 0 mm, 0 mm\r\n"))
        assertTrue(hdr.contains("OFFSET 0 mm\r\n"))
        assertFalse(hdr.contains("GAP 2 mm"))

        val stopFeed = String(ThermalPrinter.buildStopFeedContinuousPayload(80), Charsets.US_ASCII)
        assertTrue(stopFeed.contains("SIZE 76 mm, 40 mm\r\n"))
        assertTrue(stopFeed.contains("GAP 0 mm, 0 mm\r\n"))

        val calibrate = String(ThermalPrinter.buildCalibrateGapPayload(), Charsets.US_ASCII)
        assertEquals("GAPDETECT\r\n", calibrate)

        val escReset = ThermalPrinter.buildModeSyncPayload(PrinterWorkMode.RECEIPT_ESCPOS, 80)
        assertArrayEquals(byteArrayOf(0x1B, 0x40), escReset)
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

    @Test
    fun balancedReceiptLayout_clearsTearBarAndAdaptsToLogoAndFont() {
        val minimal80 = ThermalPrinter.computeBalancedReceiptLayout(
            paperWidthMm = 80, fontSizeMode = "NORMAL", hasLogo = false, logoSize = "MEDIUM",
            headerDetailCount = 0, shopNameLength = 14
        )
        val withLogo80 = ThermalPrinter.computeBalancedReceiptLayout(
            paperWidthMm = 80, fontSizeMode = "NORMAL", hasLogo = true, logoSize = "LARGE",
            headerDetailCount = 3, shopNameLength = 34
        )
        val compact58 = ThermalPrinter.computeBalancedReceiptLayout(
            paperWidthMm = 58, fontSizeMode = "COMPACT", hasLogo = true, logoSize = "MEDIUM",
            headerDetailCount = 2, shopNameLength = 12
        )

        // Top margin drops bill cleanly below tear teeth (~8mm without logo, ~6mm with logo)
        assertTrue(minimal80.topMarginPx >= 60)
        assertTrue(withLogo80.topMarginPx in 44..56)
        assertTrue(compact58.topMarginPx in 36..48)

        // Long shop names auto-scale down smoothly
        assertTrue(withLogo80.titleFontPx < minimal80.titleFontPx)

        // Logo bounding box always stays cleanly within 68% of printable inner width
        assertTrue(withLogo80.logoMaxWidthPx <= (withLogo80.innerWidthPx * 0.69f).toInt())
        assertTrue(compact58.logoMaxWidthPx <= (compact58.innerWidthPx * 0.69f).toInt())
        assertTrue(compact58.sectionGapPx < minimal80.sectionGapPx)
    }

    @Test
    fun resolveEffectiveLabelDimensions_supports30x15AndCustomSizes() {
        val xp365Shop = ShopEntity(id = "s3", name = "Shop", paperWidthMm = 0, printerType = "BLUETOOTH", printerName = "XP-365B")

        val dims30x15 = ThermalPrinter.resolveEffectiveLabelDimensions(
            xp365Shop,
            com.lankapos.app.core.BarcodeLabelConfig(size = BarcodeLabelSize.LABEL_30x15),
            PrinterWorkMode.AUTO
        )
        assertEquals(30, dims30x15.widthMm)
        assertEquals(15, dims30x15.heightMm)
        assertEquals(240, dims30x15.dotWidthPx)
        assertEquals(120, dims30x15.dotHeightPx)
        assertTrue(dims30x15.isGapLabel)
        assertFalse(dims30x15.isTwoUp)

        val dimsCustom = ThermalPrinter.resolveEffectiveLabelDimensions(
            xp365Shop,
            com.lankapos.app.core.BarcodeLabelConfig(
                size = BarcodeLabelSize.CUSTOM,
                customWidthMm = 32,
                customHeightMm = 18
            ),
            PrinterWorkMode.AUTO
        )
        assertEquals(32, dimsCustom.widthMm)
        assertEquals(18, dimsCustom.heightMm)
        assertEquals(256, dimsCustom.dotWidthPx)
        assertEquals(144, dimsCustom.dotHeightPx)
        assertTrue(dimsCustom.isGapLabel)
    }

    @Test
    fun autoLabelLayout_fits30x15And25x15WithScannableBarcodeAndZeroOverflow() {
        // 30x15mm = 240x120 dots (with all fields ON)
        val layout30x15 = BarcodeUtils.computeAutoLabelLayout(
            widthPx = 240,
            heightPx = 120,
            showShopName = true,
            showBarcodeText = true,
            showPrice = true
        )
        assertEquals(240, layout30x15.widthPx)
        assertEquals(120, layout30x15.heightPx)
        assertTrue("30x15mm barcode must stay scannable (>= 40px): ${layout30x15.barcodeHeightPx}", layout30x15.barcodeHeightPx >= 40)
        assertEquals(2, layout30x15.barcodeQuietMargin)

        // Turning off Shop Name on 30x15mm automatically grants more vertical room to the barcode
        val layout30x15NoShop = BarcodeUtils.computeAutoLabelLayout(
            widthPx = 240,
            heightPx = 120,
            showShopName = false,
            showBarcodeText = true,
            showPrice = true
        )
        assertTrue(layout30x15NoShop.barcodeHeightPx >= layout30x15.barcodeHeightPx)

        // Tiny 25x15mm (200x120 dots) and wide 70x40mm (560x320 dots) both scale proportionally
        val layout25x15 = BarcodeUtils.computeAutoLabelLayout(200, 120, true, true, true)
        val layout70x40 = BarcodeUtils.computeAutoLabelLayout(560, 320, true, true, true)
        assertEquals(200, layout25x15.widthPx)
        assertTrue(layout25x15.barcodeHeightPx >= 40)
        assertTrue(layout70x40.barcodeHeightPx > layout30x15.barcodeHeightPx * 2)
        assertTrue(layout70x40.priceFontPx > layout30x15.priceFontPx)
    }
}
