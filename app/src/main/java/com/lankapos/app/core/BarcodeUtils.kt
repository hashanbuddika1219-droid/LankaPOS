package com.lankapos.app.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import kotlin.random.Random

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

    fun generateBarcodeBitmap(content: String, widthPx: Int = 360, heightPx: Int = 108): Bitmap? {
        val code = content.trim()
        if (code.isEmpty()) return null
        return try {
            val format = when {
                code.length == 13 && code.all { it.isDigit() } -> BarcodeFormat.EAN_13
                code.length == 8 && code.all { it.isDigit() } -> BarcodeFormat.EAN_8
                code.length == 12 && code.all { it.isDigit() } -> BarcodeFormat.UPC_A
                else -> BarcodeFormat.CODE_128
            }
            val matrix: BitMatrix = try {
                MultiFormatWriter().encode(code, format, widthPx, heightPx)
            } catch (_: Exception) {
                MultiFormatWriter().encode(code, BarcodeFormat.CODE_128, widthPx, heightPx)
            }
            val pixels = IntArray(widthPx * heightPx)
            for (y in 0 until heightPx) {
                val offset = y * widthPx
                for (x in 0 until widthPx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun generateLabelBitmap(
        shopName: String,
        productName: String,
        priceText: String,
        barcodeValue: String,
        widthPx: Int = 384
    ): Bitmap {
        val heightPx = 220
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
        }
        paint.textSize = 18f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText(shopName.take(28), widthPx / 2f, 24f, paint)

        paint.textSize = 20f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        canvas.drawText(productName.take(28), widthPx / 2f, 50f, paint)

        generateBarcodeBitmap(barcodeValue.ifBlank { "000000" }, widthPx - 40, 95)?.let { bar ->
            canvas.drawBitmap(bar, 20f, 62f, null)
            bar.recycle()
        }

        paint.textSize = 17f
        canvas.drawText(barcodeValue, widthPx / 2f, 178f, paint)

        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText(priceText, widthPx / 2f, 208f, paint)
        return bmp
    }
}
