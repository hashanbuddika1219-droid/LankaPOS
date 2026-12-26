package com.lankapos.app.hardware

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer
import java.util.EnumMap

/**
 * Dual-engine barcode & printed-code decoder for ZELVO POS:
 * 1) High-recall ZXing 3.5.3 fallback operating directly on raw CameraX Y-plane bytes:
 *    - Covers ALL 1D/2D formats including GS1 DataBar (RSS_14 / RSS_EXPANDED) & UPC/EAN extensions
 *    - Handles glossy/uneven lighting (HybridBinarizer + GlobalHistogramBinarizer)
 *    - Handles vertical/90-degree barcodes without rotating the phone
 *    - Handles inverted barcodes (white bars on dark/black packaging)
 * 2) Offline Printed-Code Extractor for ML Kit OCR fallback:
 *    - Reads fake/decorative Chinese packaging codes (e.g. "6 ZC8633 638ZC" -> "6ZC8633638ZC")
 *      and damaged/torn retail barcode numbers while rejecting prose, prices, dates, and specs.
 */
object UniversalBarcodeEngine {

    private val ALL_ZXING_FORMATS = listOf(
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.UPC_EAN_EXTENSION,
        BarcodeFormat.CODE_128,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.ITF,
        BarcodeFormat.CODABAR,
        BarcodeFormat.RSS_14,
        BarcodeFormat.RSS_EXPANDED,
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.PDF_417,
        BarcodeFormat.AZTEC,
        BarcodeFormat.MAXICODE
    )

    private val zxingHints: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.TRY_HARDER, true)
        put(DecodeHintType.POSSIBLE_FORMATS, ALL_ZXING_FORMATS)
        put(DecodeHintType.ALSO_INVERTED, true)
    }

    private val threadLocalReader = ThreadLocal.withInitial {
        MultiFormatReader().apply { setHints(zxingHints) }
    }

    /**
     * Copies tightly-packed grayscale luminance bytes from a CameraX Y-plane ByteBuffer
     * safely handling arbitrary `rowStride` and `pixelStride` values.
     */
    fun copyYPlaneTightly(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): ByteArray {
        val out = ByteArray(width * height)
        val dup = buffer.duplicate()
        dup.rewind()
        if (pixelStride == 1 && rowStride == width) {
            dup.get(out, 0, minOf(out.size, dup.remaining()))
            return out
        }
        val rowBuf = ByteArray(rowStride)
        var dstOffset = 0
        for (y in 0 until height) {
            val remaining = dup.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            dup.get(rowBuf, 0, toRead)
            if (pixelStride == 1) {
                val copyLen = minOf(width, toRead)
                System.arraycopy(rowBuf, 0, out, dstOffset, copyLen)
            } else {
                var srcX = 0
                for (x in 0 until width) {
                    if (srcX >= toRead) break
                    out[dstOffset + x] = rowBuf[srcX]
                    srcX += pixelStride
                }
            }
            dstOffset += width
        }
        return out
    }

    /**
     * Decodes a barcode from tightly-packed Y-plane luminance bytes using multi-pass ZXing:
     * 1) Center crop (Hybrid + GlobalHistogram) — strips noisy background borders
     * 2) 90-degree rotated center crop — reads vertical barcodes instantaneously
     * 3) Inverted luminance — reads white-on-black/dark-background barcodes
     * 4) Full frame GlobalHistogram fallback
     */
    fun decodeYPlaneWithZxing(yData: ByteArray, width: Int, height: Int): String? {
        if (width < 32 || height < 32 || yData.size < width * height) return null
        val reader = threadLocalReader.get() ?: return null

        // Pass 1: Center 80% crop (horizontal orientation)
        val cropW = (width * 0.84f).toInt().coerceIn(32, width)
        val cropH = (height * 0.80f).toInt().coerceIn(32, height)
        val left = (width - cropW) / 2
        val top = (height - cropH) / 2

        val centerSource = PlanarYUVLuminanceSource(
            yData, width, height, left, top, cropW, cropH, false
        )
        tryDecodeSource(reader, centerSource)?.let { return it }

        // Pass 2: 90-degree rotated center crop (reads vertical barcodes on bottles/cables/boxes!)
        val rotatedBytes = rotateCenterCrop90Cw(yData, width, height, left, top, cropW, cropH)
        val rotatedSource = PlanarYUVLuminanceSource(
            rotatedBytes, cropH, cropW, 0, 0, cropH, cropW, false
        )
        tryDecodeSource(reader, rotatedSource)?.let { return it }

        // Pass 3: Inverted luminance (white bars on black/dark packaging)
        tryDecodeSingleBinarizer(reader, centerSource.invert(), useHybrid = false)?.let { return it }
        tryDecodeSingleBinarizer(reader, rotatedSource.invert(), useHybrid = false)?.let { return it }

        // Pass 4: Full frame fallback for wide edge-to-edge barcodes
        val fullSource = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
        tryDecodeSingleBinarizer(reader, fullSource, useHybrid = false)?.let { return it }

        return null
    }

    private fun tryDecodeSource(reader: MultiFormatReader, source: LuminanceSource): String? {
        tryDecodeSingleBinarizer(reader, source, useHybrid = true)?.let { return it }
        tryDecodeSingleBinarizer(reader, source, useHybrid = false)?.let { return it }
        return null
    }

    private fun tryDecodeSingleBinarizer(
        reader: MultiFormatReader,
        source: LuminanceSource,
        useHybrid: Boolean
    ): String? {
        return try {
            val bitmap = BinaryBitmap(
                if (useHybrid) HybridBinarizer(source) else GlobalHistogramBinarizer(source)
            )
            reader.decodeWithState(bitmap)?.text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }

    private fun rotateCenterCrop90Cw(
        src: ByteArray,
        srcW: Int,
        @Suppress("UNUSED_PARAMETER") srcH: Int,
        left: Int,
        top: Int,
        cropW: Int,
        cropH: Int
    ): ByteArray {
        val dst = ByteArray(cropW * cropH)
        // New dimensions: newW = cropH, newH = cropW
        for (y in 0 until cropH) {
            val srcRowOffset = (top + y) * srcW + left
            val dstCol = cropH - 1 - y
            for (x in 0 until cropW) {
                dst[x * cropH + dstCol] = src[srcRowOffset + x]
            }
        }
        return dst
    }

    // ==================== PRINTED-CODE OCR EXTRACTOR (FAKE / DAMAGED BARCODES) ====================

    private val LABEL_PREFIX_REGEX = Regex("^(?:BARCODE|CODE|SKU|ITEM|NO|ID|MODEL|SN|S/N|PART)\\s*[:#\\-.]?\\s*", RegexOption.IGNORE_CASE)
    private val REJECT_LINE_PREFIX_REGEX = Regex("^(?:RS\\.?|LKR|MRP|MAX\\.?R\\.?P|PRICE|MFG|MFD|EXP|B\\.?B|BEST\\s+BEFORE|DATE|TEL|PHONE|HOTLINE|WWW\\.|HTTP)", RegexOption.IGNORE_CASE)
    private val MEASUREMENT_SUFFIX_REGEX = Regex("^\\d+(?:\\.\\d+)?(?:ML|MG|KG|GM|G|MM|CM|M|KM|GB|MB|KB|TB|MHZ|GHZ|HZ|MBPS|MDPS|KBPS|W|V|A|MA|MAH|OZ|LB|PCS|PC|P|K|FPS)$", RegexOption.IGNORE_CASE)
    private val BARCODE_GROUP_RHYTHM_REGEX = Regex("^[0-9A-Z]\\s+[A-Z0-9]{4,7}(?:\\s+[A-Z0-9]{4,7}){1,2}$")
    private val NOISE_WORDS = setOf(
        "MADE", "CHINA", "LANKA", "INDIA", "JAPAN", "KOREA", "VIETNAM", "THAILAND",
        "HDMI", "CABLE", "WIRE", "CORE", "LINE", "ALLOY", "HOUSING", "SUPPORT",
        "VOICE", "SIGNAL", "DISPLAY", "AUDIO", "VIDEO", "NETWORK", "WORK",
        "NET", "WEIGHT", "QTY", "PACK", "BOX", "ITEM", "PRICE", "BATCH", "LOT",
        "PANADOL", "BRAND", "SUGAR", "FREE", "LIQUID", "FOR", "AND", "THE", "WITH"
    )

    /**
     * Extracts the best barcode-like printed product code from ML Kit OCR lines.
     * Examples:
     * - ["Made in China", "6 ZC8633 638ZC"] -> "6ZC8633638ZC"
     * - ["62000000041697", "Rs 400.00"] -> "62000000041697"
     * - ["4 791005 001234"] -> "4791005001234"
     * - ["Made in China", "Alloy Housing"] -> null
     */
    fun extractPrintedBarcodeCode(ocrLines: List<String>): String? {
        var bestCode: String? = null
        var bestScore = 0

        for (rawLine in ocrLines) {
            val trimmed = rawLine.trim().replace(Regex("\\s+"), " ")
            if (trimmed.length < 5) continue
            if (REJECT_LINE_PREFIX_REGEX.containsMatchIn(trimmed)) continue

            val stripped = LABEL_PREFIX_REGEX.replaceFirst(trimmed, "").trim()
            if (stripped.length < 5) continue

            // Candidate A: Whole line treated as a grouped barcode text (e.g. "6 ZC8633 638ZC" or "4 791005 001234")
            evaluateGroupedLine(stripped)?.let { (code, score) ->
                if (score > bestScore) {
                    bestScore = score
                    bestCode = code
                }
            }

            // Candidate B: Individual compact code tokens on the line (e.g. "Model: ZC8633638ZC")
            val tokens = stripped.split(Regex("[\\s,;:|/()]+"))
            for (tok in tokens) {
                evaluateSingleToken(tok)?.let { (code, score) ->
                    if (score > bestScore) {
                        bestScore = score
                        bestCode = code
                    }
                }
            }
        }

        return if (bestScore >= 60) bestCode else null
    }

    private fun evaluateGroupedLine(line: String): Pair<String, Int>? {
        // Reject lines containing punctuation typical of specs/prices/prose
        if (line.any { it in setOf('*', '.', ',', '/', '(', ')', '$', '%', '?', '!', '"', '\'') }) return null
        val tokens = line.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty() || tokens.size > 4) return null

        // Every token must look strictly like a code segment (ASCII letters/digits/hyphen) and not an English prose word
        for (tok in tokens) {
            if (!tok.all { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '-' }) return null
            if (tok.uppercase() in NOISE_WORDS) return null
            if (MEASUREMENT_SUFFIX_REGEX.matches(tok)) return null
            // Reject lowercase prose words (e.g. "Made", "in", "China", "can")
            if (tok.any { it in 'a'..'z' } && tok.none { it in '0'..'9' }) return null
        }

        val joined = tokens.joinToString("").uppercase()
        if (joined.length !in 6..24) return null
        val digits = joined.count { it in '0'..'9' }
        val letters = joined.count { it in 'A'..'Z' }
        if (digits < 4) return null

        // Reject pure date-like pairs e.g. "08 2027" (6 digits with leading month + 20xx year)
        if (tokens.size == 2 && tokens[0].length == 2 && tokens[1].length == 4 &&
            tokens[0].all { it.isDigit() } && tokens[1].startsWith("20") && tokens[1].all { it.isDigit() }
        ) {
            return null
        }

        val digitRatio = digits.toDouble() / joined.length.toDouble()
        if (digitRatio < 0.45) return null

        var score = when {
            letters == 0 && joined.length in setOf(8, 12, 13, 14) -> 125
            letters == 0 && joined.length in 6..20 -> 95
            BARCODE_GROUP_RHYTHM_REGEX.matches(line.uppercase()) -> 110
            tokens.size >= 2 && joined.length in 8..16 -> 90
            else -> 70
        }
        // Penalize lines that contained lowercase chars (real barcode human-readable text is uppercase/digits)
        if (line.any { it in 'a'..'z' }) score -= 25
        return joined to score
    }

    private fun evaluateSingleToken(rawToken: String): Pair<String, Int>? {
        val tok = rawToken.trim().trim('-', '#')
        if (tok.length !in 6..24) return null
        if (!tok.all { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '-' }) return null
        if (tok.uppercase() in NOISE_WORDS) return null
        if (MEASUREMENT_SUFFIX_REGEX.matches(tok)) return null

        val upper = tok.uppercase()
        val digits = upper.count { it in '0'..'9' }
        val letters = upper.count { it in 'A'..'Z' }
        if (digits < 4) return null
        val digitRatio = digits.toDouble() / upper.length.toDouble()
        if (digitRatio < 0.45) return null

        var score = when {
            letters == 0 && upper.length in setOf(8, 12, 13, 14) -> 120
            letters == 0 && upper.length in 6..20 -> 90
            else -> 68
        }
        if (tok.any { it in 'a'..'z' }) score -= 25
        return upper to score
    }
}
