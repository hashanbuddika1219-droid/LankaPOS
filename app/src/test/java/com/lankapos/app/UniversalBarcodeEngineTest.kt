package com.lankapos.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.lankapos.app.hardware.UniversalBarcodeEngine
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class UniversalBarcodeEngineTest {

    private fun renderBarcodeYPlane(
        text: String,
        format: BarcodeFormat,
        canvasW: Int = 420,
        canvasH: Int = 240,
        vertical: Boolean = false,
        inverted: Boolean = false
    ): ByteArray {
        val bg: Byte = if (inverted) 15.toByte() else 245.toByte()
        val fg: Byte = if (inverted) 245.toByte() else 15.toByte()
        val y = ByteArray(canvasW * canvasH) { bg }
        val bcW = if (vertical) 180 else 280
        val bcH = if (vertical) 80 else 90
        val matrix = MultiFormatWriter().encode(text, format, bcW, bcH)

        if (!vertical) {
            val ox = (canvasW - matrix.width) / 2
            val oy = (canvasH - matrix.height) / 2
            for (my in 0 until matrix.height) {
                for (mx in 0 until matrix.width) {
                    if (matrix[mx, my]) {
                        y[(oy + my) * canvasW + (ox + mx)] = fg
                    }
                }
            }
        } else {
            // Place rotated 90 degrees (vertical bars stacked top-to-bottom)
            val ox = (canvasW - matrix.height) / 2
            val oy = (canvasH - matrix.width) / 2
            for (my in 0 until matrix.height) {
                for (mx in 0 until matrix.width) {
                    if (matrix[mx, my]) {
                        val px = ox + my
                        val py = oy + mx
                        if (px in 0 until canvasW && py in 0 until canvasH) {
                            y[py * canvasW + px] = fg
                        }
                    }
                }
            }
        }
        return y
    }

    @Test
    fun zxingYPlane_decodesHorizontalPanadolCode128() {
        val y = renderBarcodeYPlane("62000000041697", BarcodeFormat.CODE_128)
        assertEquals("62000000041697", UniversalBarcodeEngine.decodeYPlaneWithZxing(y, 420, 240))
    }

    @Test
    fun zxingYPlane_decodesVerticalRotatedEan13() {
        val y = renderBarcodeYPlane("4791005001234", BarcodeFormat.EAN_13, canvasW = 320, canvasH = 360, vertical = true)
        assertEquals("4791005001234", UniversalBarcodeEngine.decodeYPlaneWithZxing(y, 320, 360))
    }

    @Test
    fun zxingYPlane_decodesInvertedWhiteOnBlackCode128() {
        val y = renderBarcodeYPlane("ZELVO99881", BarcodeFormat.CODE_128, inverted = true)
        assertEquals("ZELVO99881", UniversalBarcodeEngine.decodeYPlaneWithZxing(y, 420, 240))
    }

    @Test
    fun copyYPlaneTightly_stripsRowStridePadding() {
        // 4x2 image with rowStride=6 (2 padding bytes per row)
        val raw = byteArrayOf(1, 2, 3, 4, 99, 99, 5, 6, 7, 8, 99, 99)
        val tight = UniversalBarcodeEngine.copyYPlaneTightly(ByteBuffer.wrap(raw), 4, 2, rowStride = 6, pixelStride = 1)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), tight)
    }

    @Test
    fun ocrExtractor_readsChinaFakeBarcodeAndIgnoresPackagingProse() {
        val lines = listOf(
            "STANDARD TRANSMISSION LINE",
            "Alloy Housing, can Maintain Accurate",
            "300mdps Net Work Transmission, the",
            "2160P*3840P X5801",
            "Made in China",
            "6 ZC8633 638ZC"
        )
        assertEquals("6ZC8633638ZC", UniversalBarcodeEngine.extractPrintedBarcodeCode(lines))
    }

    @Test
    fun ocrExtractor_readsPanadolNumericCodeAndIgnoresPriceAndExpiry() {
        val lines = listOf(
            "Panadol",
            "Brand of paracetamol",
            "Rs 400.00",
            "EXP 08 2027",
            "62000000041697"
        )
        assertEquals("62000000041697", UniversalBarcodeEngine.extractPrintedBarcodeCode(lines))
    }

    @Test
    fun ocrExtractor_joinsSpacedEan13AndRejectsNonCodeNoise() {
        assertEquals(
            "4791005001234",
            UniversalBarcodeEngine.extractPrintedBarcodeCode(listOf("4 791005 001234"))
        )
        assertNull(
            UniversalBarcodeEngine.extractPrintedBarcodeCode(
                listOf("Made in China", "Rs. 450.00", "500ml", "08 2027", "Alloy Housing")
            )
        )
    }
}
