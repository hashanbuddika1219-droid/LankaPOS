package com.lankapos.app.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.lankapos.app.data.local.ProductEntity
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Supported barcode sticker / thermal roll layouts.
 * AUTO automatically matches the connected printer (58mm roll, 80mm 2-up twin roll, or TSPL gap label).
 */
enum class BarcodeLabelSize(
    val code: String,
    val label: String,
    val widthMm: Int,
    val heightMm: Int,
    val dotWidthPx: Int,
    val dotHeightPx: Int,
    val isGapLabel: Boolean,
    val isTwoUp: Boolean = false
) {
    AUTO("AUTO", "Auto (Printer)", 0, 0, 384, 224, false, false),
    ROLL_58("ROLL_58", "58mm Roll", 58, 28, 384, 224, false, false),
    ROLL_80_2UP("ROLL_80_2UP", "80mm (2-Up)", 80, 28, 576, 224, false, true),
    LABEL_38x25("LABEL_38x25", "38×25mm", 38, 25, 304, 200, true, false),
    LABEL_40x30("LABEL_40x30", "40×30mm", 40, 30, 320, 240, true, false),
    LABEL_50x30("LABEL_50x30", "50×30mm", 50, 30, 400, 240, true, false);

    companion object {
        fun fromCode(code: String): BarcodeLabelSize =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: AUTO
    }
}

data class BarcodeLabelConfig(
    val size: BarcodeLabelSize = BarcodeLabelSize.AUTO,
    val showShopName: Boolean = true,
    val showPrice: Boolean = true,
    val showUnit: Boolean = true,
    val showBarcodeText: Boolean = true
)

data class BarcodePrintJobItem(
    val product: ProductEntity,
    val barcodeValue: String,
    val copies: Int
)

object BarcodeUtils {
    fun calculateEan13CheckDigit(first12Digits: String): Int {
        val clean = first12Digits.filter { it.isDigit() }.padEnd(12, '0').take(12)
        var sum = 0
        for (i in 0 until 12) {
            val d = clean[i] - '0'
            sum += if (i % 2 == 0) d else d * 3
        }
        return (10 - (sum % 10)) % 10
    }

    /** Generates a valid internal retail EAN-13 barcode (GS1 in-store prefix 200). */
    fun generateEan13(seedMillis: Long = System.currentTimeMillis()): String {
        val rand = Random.nextInt(100, 999)
        val first12 = ("200" + (seedMillis % 1_000_000L).toString().padStart(6, '0') + rand).take(12)
        return first12 + calculateEan13CheckDigit(first12)
    }

    fun isValidEan13(code: String): Boolean {
        if (code.length != 13 || !code.all { it.isDigit() }) return false
        return calculateEan13CheckDigit(code.take(12)) == (code[12] - '0')
    }

    fun generateBarcodeBitmap(content: String, widthPx: Int = 360, heightPx: Int = 108): Bitmap? {
        val code = content.trim()
        if (code.isEmpty()) return null
        val safeW = widthPx.coerceAtLeast(120)
        val safeH = heightPx.coerceAtLeast(40)
        return try {
            val format = when {
                isValidEan13(code) -> BarcodeFormat.EAN_13
                code.length == 8 && code.all { it.isDigit() } -> BarcodeFormat.EAN_8
                code.length == 12 && code.all { it.isDigit() } -> BarcodeFormat.UPC_A
                else -> BarcodeFormat.CODE_128
            }
            val hints = mapOf(EncodeHintType.MARGIN to 4)
            val matrix: BitMatrix = try {
                MultiFormatWriter().encode(code, format, safeW, safeH, hints)
            } catch (_: Exception) {
                MultiFormatWriter().encode(code, BarcodeFormat.CODE_128, safeW, safeH, hints)
            }
            val pixels = IntArray(safeW * safeH)
            for (y in 0 until safeH) {
                val offset = y * safeW
                for (x in 0 until safeW) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, safeW, 0, 0, safeW, safeH)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates a crisp, proportionally auto-scaled barcode label bitmap for ANY printer dot size
     * (280px 2-up, 304px 38x25mm, 320px 40x30mm, 384px 58mm, 400px 50x30mm, or 576px 80mm).
     */
    fun generateLabelBitmap(
        shopName: String,
        productName: String,
        priceText: String,
        barcodeValue: String,
        widthPx: Int = 384,
        heightPx: Int = 224,
        config: BarcodeLabelConfig = BarcodeLabelConfig()
    ): Bitmap {
        val w = widthPx.coerceIn(220, 640)
        val h = heightPx.coerceIn(160, 360)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val scaleW = w / 384f
        val scaleH = h / 224f
        val scale = minOf(scaleW, scaleH).coerceIn(0.68f, 1.35f)
        val padX = (14f * scaleW).roundToInt().coerceAtLeast(8)
        val maxTextW = (w - padX * 2).toFloat()

        fun ellipsize(txt: String, paint: TextPaint): String =
            TextUtils.ellipsize(txt.trim(), paint, maxTextW, TextUtils.TruncateAt.END).toString()

        var y = 6f * scaleH

        // 1. Shop name (optional)
        if (config.showShopName && shopName.isNotBlank()) {
            val sp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = (18f * scale).coerceIn(13f, 24f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            y += sp.textSize
            canvas.drawText(ellipsize(shopName, sp), w / 2f, y, sp)
            y += 5f * scaleH
        }

        // 2. Product name (auto-sized to fit cleanly)
        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = (21f * scale).coerceIn(15f, 27f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        y += namePaint.textSize
        canvas.drawText(ellipsize(productName.ifBlank { "Item" }, namePaint), w / 2f, y, namePaint)
        y += 8f * scaleH

        // Reserve bottom space for barcode digits and selling price
        val digitsSize = if (config.showBarcodeText) (16f * scale).coerceIn(12f, 21f) else 0f
        val priceSize = if (config.showPrice && priceText.isNotBlank()) (25f * scale).coerceIn(17f, 34f) else 0f
        val bottomReserve = (if (digitsSize > 0f) digitsSize + 6f * scaleH else 0f) +
            (if (priceSize > 0f) priceSize + 10f * scaleH else 0f) + 6f * scaleH

        val barH = (h - y - bottomReserve).roundToInt().coerceIn(48, (h * 0.52f).roundToInt())
        val barW = (w - padX * 2).coerceAtLeast(160)
        val safeCode = barcodeValue.trim().ifBlank { "2000000000002" }

        generateBarcodeBitmap(safeCode, barW, barH)?.let { bar ->
            canvas.drawBitmap(bar, ((w - bar.width) / 2f), y, null)
            bar.recycle()
        }
        y += barH + 4f * scaleH

        // 3. Human-readable barcode digits
        if (config.showBarcodeText) {
            val dp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = digitsSize
                typeface = Typeface.MONOSPACE
                textAlign = Paint.Align.CENTER
            }
            y += dp.textSize
            canvas.drawText(ellipsize(safeCode, dp), w / 2f, y, dp)
            y += 4f * scaleH
        }

        // 4. Bold Price
        if (config.showPrice && priceText.isNotBlank()) {
            val pp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = priceSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val priceY = (h - 8f * scaleH).coerceAtLeast(y + pp.textSize)
            canvas.drawText(ellipsize(priceText, pp), w / 2f, priceY, pp)
        }

        return bmp
    }

    /**
     * Composes 2 labels side-by-side onto a single 80mm (576-dot) thermal printer row,
     * with a crisp vertical dashed cut guide down the center.
     */
    fun composeTwoUpRowBitmap(left: Bitmap, right: Bitmap?, totalWidthPx: Int = 576): Bitmap {
        val h = maxOf(left.height, right?.height ?: left.height)
        val row = Bitmap.createBitmap(totalWidthPx, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(row)
        c.drawColor(Color.WHITE)
        val half = totalWidthPx / 2
        val lx = ((half - left.width) / 2f).coerceAtLeast(0f)
        c.drawBitmap(left, lx, 0f, null)
        if (right != null) {
            val rx = half + ((half - right.width) / 2f).coerceAtLeast(0f)
            c.drawBitmap(right, rx, 0f, null)
            val dash = Paint().apply {
                color = Color.DKGRAY
                strokeWidth = 1.5f
                pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
            }
            c.drawLine(half.toFloat(), 6f, half.toFloat(), (h - 6).toFloat(), dash)
        }
        return row
    }
}
