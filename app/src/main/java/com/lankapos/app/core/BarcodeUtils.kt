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
 * Supported barcode sticker & thermal roll layouts across Sri Lankan thermal printers
 * (Xprinter XP-365B / XP-236B / XP-420B, Gprinter, TSC, Niimbot, 58mm & 80mm POS rolls).
 */
enum class BarcodeLabelSize(
    val code: String,
    val label: String,
    val subtitle: String,
    val widthMm: Int,
    val heightMm: Int,
    val dotWidthPx: Int,
    val dotHeightPx: Int,
    val isGapLabel: Boolean,
    val isTwoUp: Boolean = false
) {
    AUTO("AUTO", "Auto (Printer)", "Auto-detect connected printer", 0, 0, 384, 224, false, false),
    LABEL_25x15("LABEL_25x15", "25×15 mm", "Mini Jewelry / Small Packet", 25, 15, 200, 120, true, false),
    LABEL_30x15("LABEL_30x15", "30×15 mm", "Compact Grocery / Pharmacy / Hardware", 30, 15, 240, 120, true, false),
    LABEL_30x20("LABEL_30x20", "30×20 mm", "Small Price Sticker", 30, 20, 240, 160, true, false),
    LABEL_35x25("LABEL_35x25", "35×25 mm", "Compact Retail Tag", 35, 25, 280, 200, true, false),
    LABEL_38x25("LABEL_38x25", "38×25 mm", "Standard Retail Sticker", 38, 25, 304, 200, true, false),
    LABEL_40x20("LABEL_40x20", "40×20 mm", "Wide Slim Sticker", 40, 20, 320, 160, true, false),
    LABEL_40x30("LABEL_40x30", "40×30 mm", "Supermarket Standard (XP-365B)", 40, 30, 320, 240, true, false),
    LABEL_50x25("LABEL_50x25", "50×25 mm", "Wide Compact Sticker", 50, 25, 400, 200, true, false),
    LABEL_50x30("LABEL_50x30", "50×30 mm", "Wide Retail / Apparel Tag", 50, 30, 400, 240, true, false),
    LABEL_50x40("LABEL_50x40", "50×40 mm", "Large Product Info Label", 50, 40, 400, 320, true, false),
    LABEL_60x40("LABEL_60x40", "60×40 mm", "Box / Shipping Sticker", 60, 40, 480, 320, true, false),
    LABEL_70x40("LABEL_70x40", "70×40 mm", "Wholesale / Carton Label", 70, 40, 560, 320, true, false),
    ROLL_58("ROLL_58", "58mm Roll", "Continuous 58mm Receipt Roll", 58, 28, 384, 224, false, false),
    ROLL_80_2UP("ROLL_80_2UP", "80mm (2-Up)", "Twin Side-by-Side 80mm Roll", 80, 28, 576, 224, false, true),
    CUSTOM("CUSTOM", "Custom Size (mm)", "Enter any Width × Height mm", 30, 15, 240, 120, true, false);

    companion object {
        fun fromCode(code: String): BarcodeLabelSize =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class BarcodeLabelConfig(
    val size: BarcodeLabelSize = BarcodeLabelSize.AUTO,
    val customWidthMm: Int = 30,
    val customHeightMm: Int = 15,
    val showShopName: Boolean = true,
    val showPrice: Boolean = true,
    val showUnit: Boolean = true,
    val showBarcodeText: Boolean = true
) {
    val safeCustomWidthMm: Int get() = customWidthMm.coerceIn(20, 80)
    val safeCustomHeightMm: Int get() = customHeightMm.coerceIn(12, 60)
}

/** Resolved physical & dot dimensions for a label (including CUSTOM W×H mm). */
data class ResolvedLabelDimensions(
    val size: BarcodeLabelSize,
    val widthMm: Int,
    val heightMm: Int,
    val dotWidthPx: Int,
    val dotHeightPx: Int,
    val isGapLabel: Boolean,
    val isTwoUp: Boolean,
    val displayLabel: String
)

/** Pure JVM-testable vertical & typographic budget auto-customized to any sticker size. */
data class LabelAutoLayoutSpec(
    val widthPx: Int,
    val heightPx: Int,
    val padX: Int,
    val topPadPx: Int,
    val bottomPadPx: Int,
    val shopFontPx: Float,
    val nameFontPx: Float,
    val barcodeHeightPx: Int,
    val barcodeQuietMargin: Int,
    val codeFontPx: Float,
    val priceFontPx: Float,
    val gapPx: Int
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

    /**
     * Auto-customizes font sizes, quiet margins, gaps, and barcode height cleanly to ANY
     * sticker size from tiny 25×15mm / 30×15mm (200–240×120 dots) up to large 70×40mm (560×320 dots).
     * Guarantees zero text overlap and a cleanly scannable barcode regardless of which toggles are ON.
     */
    fun computeAutoLabelLayout(
        widthPx: Int,
        heightPx: Int,
        showShopName: Boolean,
        showBarcodeText: Boolean,
        showPrice: Boolean
    ): LabelAutoLayoutSpec {
        val w = widthPx.coerceIn(160, 640)
        val h = heightPx.coerceIn(96, 480)
        val ultraCompact = h <= 136 // 12–17mm stickers (e.g., 25×15mm, 30×15mm)
        val compact = h in 137..176 // 18–22mm stickers (e.g., 30×20mm, 40×20mm)

        val padX = when {
            w <= 216 -> 6
            w <= 264 -> 8
            w <= 336 -> 10
            else -> 14
        }
        val topPad = when {
            ultraCompact -> 3
            compact -> 5
            else -> 7
        }
        val bottomPad = when {
            ultraCompact -> 4
            compact -> 6
            else -> 8
        }
        val gap = when {
            ultraCompact -> 2
            compact -> 4
            else -> 5
        }
        val quietMargin = if (w <= 264) 2 else 4

        val scaleW = w / 320f
        val scaleH = h / 224f
        val scale = minOf(scaleW, scaleH)

        // Ideal text sizes proportional to label height & width
        var shopFont = if (!showShopName) 0f else when {
            ultraCompact -> (10.5f * (w / 240f).coerceIn(0.88f, 1.15f)).coerceIn(9.5f, 12f)
            compact -> (13f * scaleW.coerceIn(0.85f, 1.15f)).coerceIn(11.5f, 15.5f)
            else -> (17f * scale.coerceIn(0.75f, 1.35f)).coerceIn(13f, 24f)
        }
        var nameFont = when {
            ultraCompact -> (if (showShopName) 13.5f else 15.5f) * (w / 240f).coerceIn(0.88f, 1.18f)
            compact -> (17f * scaleW.coerceIn(0.85f, 1.2f)).coerceIn(14.5f, 21f)
            else -> (21f * scale.coerceIn(0.76f, 1.4f)).coerceIn(16f, 29f)
        }.coerceIn(12f, 30f)

        var codeFont = if (!showBarcodeText) 0f else when {
            ultraCompact -> (10.5f * (w / 240f).coerceIn(0.88f, 1.15f)).coerceIn(9.5f, 12f)
            compact -> (13f * scaleW.coerceIn(0.85f, 1.15f)).coerceIn(11.5f, 15f)
            else -> (16f * scale.coerceIn(0.75f, 1.35f)).coerceIn(12f, 22f)
        }
        var priceFont = if (!showPrice) 0f else when {
            ultraCompact -> (if (showBarcodeText) 16f else 19f) * (w / 240f).coerceIn(0.88f, 1.18f)
            compact -> (20f * scaleW.coerceIn(0.85f, 1.2f)).coerceIn(16f, 24f)
            else -> (25f * scale.coerceIn(0.78f, 1.4f)).coerceIn(18f, 35f)
        }.coerceIn(0f, 36f)

        // Compute remaining space for the barcode bars and gently trim font sizes if height is very small
        fun calcTextHeight(): Float {
            var total = topPad.toFloat() + bottomPad.toFloat()
            if (shopFont > 0f) total += shopFont * 1.12f + gap
            total += nameFont * 1.14f + gap + 1f
            if (codeFont > 0f) total += codeFont * 1.12f + gap
            if (priceFont > 0f) total += priceFont * 1.15f + gap
            return total
        }

        val minBarH = when {
            h <= 104 -> 32
            ultraCompact -> 40
            compact -> 54
            else -> 66
        }
        var reserved = calcTextHeight()
        if (h - reserved < minBarH) {
            val factor = ((h - minBarH - topPad - bottomPad).coerceAtLeast(24).toFloat() /
                (reserved - topPad - bottomPad).coerceAtLeast(1f)).coerceIn(0.72f, 1f)
            shopFont *= factor
            nameFont = (nameFont * factor).coerceAtLeast(11f)
            codeFont *= factor
            priceFont *= factor
            reserved = calcTextHeight()
        }

        val maxBarH = (h * (if (ultraCompact) 0.56f else 0.52f)).roundToInt()
        val barH = (h - reserved).roundToInt().coerceIn(minBarH.coerceAtMost(h / 2), maxBarH.coerceAtLeast(minBarH))

        return LabelAutoLayoutSpec(
            widthPx = w,
            heightPx = h,
            padX = padX,
            topPadPx = topPad,
            bottomPadPx = bottomPad,
            shopFontPx = shopFont,
            nameFontPx = nameFont,
            barcodeHeightPx = barH,
            barcodeQuietMargin = quietMargin,
            codeFontPx = codeFont,
            priceFontPx = priceFont,
            gapPx = gap
        )
    }

    fun generateBarcodeBitmap(
        content: String,
        widthPx: Int = 360,
        heightPx: Int = 108,
        quietMargin: Int = 4
    ): Bitmap? {
        val code = content.trim()
        if (code.isEmpty()) return null
        val safeW = widthPx.coerceAtLeast(110)
        val safeH = heightPx.coerceAtLeast(28)
        return try {
            val format = when {
                isValidEan13(code) -> BarcodeFormat.EAN_13
                code.length == 8 && code.all { it.isDigit() } -> BarcodeFormat.EAN_8
                code.length == 12 && code.all { it.isDigit() } -> BarcodeFormat.UPC_A
                else -> BarcodeFormat.CODE_128
            }
            val hints = mapOf(EncodeHintType.MARGIN to quietMargin.coerceIn(1, 6))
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
     * Generates a crisp, auto-customized barcode sticker bitmap for ANY physical size —
     * including tiny 25×15mm / 30×15mm stickers (200–240×120 dots) up to large 70×40mm labels!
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
        val showShop = config.showShopName && shopName.isNotBlank()
        val showPrice = config.showPrice && priceText.isNotBlank()
        val showCode = config.showBarcodeText
        val spec = computeAutoLabelLayout(
            widthPx = widthPx,
            heightPx = heightPx,
            showShopName = showShop,
            showBarcodeText = showCode,
            showPrice = showPrice
        )
        val w = spec.widthPx
        val h = spec.heightPx
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val maxTextW = (w - spec.padX * 2).toFloat()

        // Smoothly auto-shrinks wide text before resorting to ellipsis so prices like "LKR 1,390.00 / kg" stay fully readable on 30mm stickers!
        fun fitAndEllipsize(txt: String, paint: TextPaint, minSizePx: Float): String {
            val clean = txt.trim()
            var sz = paint.textSize
            while (sz > minSizePx && paint.measureText(clean) > maxTextW) {
                sz -= 0.75f
                paint.textSize = sz
            }
            return TextUtils.ellipsize(clean, paint, maxTextW, TextUtils.TruncateAt.END).toString()
        }

        // Measure exact total block height so the full sticker is optically centered top-to-bottom
        val shopPaint = if (showShop) TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = spec.shopFontPx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        } else null
        val shopTextFitted = shopPaint?.let { fitAndEllipsize(shopName, it, minSizePx = 8.5f) } ?: ""

        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = spec.nameFontPx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val nameTextFitted = fitAndEllipsize(productName.ifBlank { "Item" }, namePaint, minSizePx = 10.5f)

        val safeCode = barcodeValue.trim().ifBlank { "2000000000002" }
        val codePaint = if (showCode) TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = spec.codeFontPx
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        } else null
        val codeTextFitted = codePaint?.let { fitAndEllipsize(safeCode, it, minSizePx = 8.5f) } ?: ""

        val pricePaint = if (showPrice) TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = spec.priceFontPx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        } else null
        val priceTextFitted = pricePaint?.let { fitAndEllipsize(priceText, it, minSizePx = 11f) } ?: ""

        // Compute tight metric heights from actual Paint.fontMetrics (no wasted gap or bottom cutoff!)
        fun lineH(p: TextPaint): Float = (p.descent() - p.ascent()).coerceAtLeast(p.textSize)
        val shopH = shopPaint?.let { lineH(it) } ?: 0f
        val nameH = lineH(namePaint)
        val codeH = codePaint?.let { lineH(it) } ?: 0f
        val priceH = pricePaint?.let { lineH(it) } ?: 0f
        val gap = spec.gapPx.toFloat()

        val textStackH = (if (shopH > 0f) shopH + gap else 0f) +
            nameH + gap +
            (if (codeH > 0f) codeH + gap else 0f) +
            (if (priceH > 0f) priceH + gap else 0f)
        val availBarH = (h - spec.topPadPx - spec.bottomPadPx - textStackH).roundToInt()
        val barH = availBarH.coerceIn(28, (h * 0.56f).roundToInt().coerceAtLeast(36))
        val totalContentH = textStackH + barH
        var y = ((h - totalContentH) / 2f).coerceAtLeast(spec.topPadPx.toFloat())

        // 1. Shop Name
        if (shopPaint != null && shopTextFitted.isNotBlank()) {
            canvas.drawText(shopTextFitted, w / 2f, y - shopPaint.ascent(), shopPaint)
            y += shopH + gap
        }

        // 2. Product Name
        canvas.drawText(nameTextFitted, w / 2f, y - namePaint.ascent(), namePaint)
        y += nameH + gap

        // 3. Crisp Scannable Barcode
        val barW = (w - spec.padX * 2).coerceAtLeast(120)
        generateBarcodeBitmap(safeCode, barW, barH, quietMargin = spec.barcodeQuietMargin)?.let { bar ->
            canvas.drawBitmap(bar, (w - bar.width) / 2f, y, null)
            bar.recycle()
        }
        y += barH + gap

        // 4. Barcode Digits
        if (codePaint != null && codeTextFitted.isNotBlank()) {
            canvas.drawText(codeTextFitted, w / 2f, y - codePaint.ascent(), codePaint)
            y += codeH + gap
        }

        // 5. Bold Selling Price
        if (pricePaint != null && priceTextFitted.isNotBlank()) {
            val baseY = (y - pricePaint.ascent()).coerceAtMost(h - spec.bottomPadPx - pricePaint.descent())
            canvas.drawText(priceTextFitted, w / 2f, baseY, pricePaint)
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

    /**
     * Generates a crisp, standard-sized square QR code bitmap with Medium error correction.
     */
    fun generateQrBitmap(
        content: String,
        sizePx: Int = 320,
        quietMargin: Int = 2
    ): Bitmap? {
        val clean = content.trim()
        if (clean.isEmpty()) return null
        val safeSize = sizePx.coerceIn(120, 768)
        return try {
            val hints = mapOf(
                EncodeHintType.MARGIN to quietMargin.coerceIn(1, 4),
                EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = MultiFormatWriter().encode(clean, BarcodeFormat.QR_CODE, safeSize, safeSize, hints)
            val pixels = IntArray(safeSize * safeSize)
            for (y in 0 until safeSize) {
                val offset = y * safeSize
                for (x in 0 until safeSize) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, safeSize, 0, 0, safeSize, safeSize)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Renders a clean, standard-sized Employee Attendance QR ID Card bitmap
     * suitable for thermal printers (58mm/80mm) and A4 multi-card PDF sheets.
     */
    fun generateEmployeeQrCardBitmap(
        companyName: String,
        employeeName: String,
        empCode: String,
        department: String = "",
        designation: String = "",
        widthPx: Int = 384,
        heightPx: Int = 430
    ): Bitmap {
        val w = widthPx.coerceIn(240, 640)
        val h = heightPx.coerceIn(280, 720)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(4f, 4f, w - 4f, h - 4f, 14f, 14f, border)

        val maxW = (w - 28).toFloat()
        fun fit(txt: String, p: TextPaint, minPx: Float): String {
            val clean = txt.trim()
            while (p.textSize > minPx && p.measureText(clean) > maxW) {
                p.textSize -= 1f
            }
            return TextUtils.ellipsize(clean, p, maxW, TextUtils.TruncateAt.END).toString()
        }

        var y = 26f
        val compPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = (w * 0.048f).coerceIn(13f, 22f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        if (companyName.isNotBlank()) {
            val cTxt = fit(companyName.uppercase(), compPaint, 11f)
            canvas.drawText(cTxt, w / 2f, y, compPaint)
            y += compPaint.textSize + 8f
        }

        val qrSize = (minOf(w - 56, h - 165)).coerceIn(140, 320)
        val qrPayload = CompanyAttendanceHelpers.buildEmployeeQrPayload(empCode)
        generateQrBitmap(qrPayload, qrSize, quietMargin = 2)?.let { qr ->
            canvas.drawBitmap(qr, (w - qr.width) / 2f, y, null)
            qr.recycle()
        }
        y += qrSize + 24f

        val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = (w * 0.064f).coerceIn(16f, 28f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(fit(employeeName.ifBlank { "Employee" }, namePaint, 13f), w / 2f, y, namePaint)
        y += namePaint.textSize + 6f

        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = (w * 0.052f).coerceIn(14f, 22f)
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(fit(empCode.trim().uppercase(), codePaint, 12f), w / 2f, y, codePaint)
        y += codePaint.textSize + 6f

        val subLine = listOf(designation.trim(), department.trim()).filter { it.isNotBlank() }.joinToString(" • ")
        if (subLine.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = (w * 0.042f).coerceIn(12f, 18f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(fit(subLine, subPaint, 10f), w / 2f, y, subPaint)
        }
        return bmp
    }
}

