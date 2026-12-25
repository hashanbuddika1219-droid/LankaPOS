package com.lankapos.app.hardware

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.lankapos.app.core.BarcodeLabelConfig
import com.lankapos.app.core.BarcodeLabelSize
import com.lankapos.app.core.BarcodePrintJobItem
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import com.lankapos.app.data.local.ShopEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlin.coroutines.resume

data class DiscoveredPrinter(val name: String, val address: String)

data class PrinterAutoSpec(
    val paperWidthMm: Int,
    val dotWidthPx: Int,
    val isLabelPrinter: Boolean,
    val suggestedLabelSize: BarcodeLabelSize,
    val summary: String
)

sealed class PrinterConnState {
    data object Disconnected : PrinterConnState()
    data class Connecting(val label: String) : PrinterConnState()
    data class Connected(val label: String, val type: String, val address: String, val verifiedAt: Long) : PrinterConnState()
    data class Error(val message: String) : PrinterConnState()
}

/**
 * Supermarket-grade ESC/POS & TSPL2 thermal printer driver (BT Classic, BLE GATT, Wi-Fi TCP, USB OTG).
 * Features automatic printer width & label-mode detection for BOTH receipts and barcode stickers,
 * dynamic text-wrapping so Sinhala/Tamil/English names never clip, 80mm 2-up barcode paper saving,
 * and native TSPL2 gap-label printing for dedicated barcode label printers.
 */
object ThermalPrinter {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val BLE_SERVICES = listOf(
        UUID.fromString("000018F0-0000-1000-8000-00805F9B34FB"),
        UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E"),
        UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB"),
        UUID.fromString("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2")
    )
    private const val ACTION_USB_PERM = "com.lankapos.app.USB_PERMISSION"

    private val _state = MutableStateFlow<PrinterConnState>(PrinterConnState.Disconnected)
    val connectionState: StateFlow<PrinterConnState> = _state.asStateFlow()

    private val _detectedSpec = MutableStateFlow<PrinterAutoSpec?>(null)
    val detectedSpec: StateFlow<PrinterAutoSpec?> = _detectedSpec.asStateFlow()

    private var cachedProbeResponse: String = ""

    fun disconnect() {
        _state.value = PrinterConnState.Disconnected
        cachedProbeResponse = ""
    }

    /**
     * Automatically detects paper width (58mm vs 80mm) and dedicated label printer protocol (TSPL)
     * from Bluetooth/USB/Wi-Fi printer name and optional ESC/POS GS I model inquiry response.
     */
    fun detectPrinterSpec(
        printerName: String,
        printerAddress: String = "",
        printerType: String = "",
        modelProbeResponse: String = cachedProbeResponse
    ): PrinterAutoSpec {
        val combined = "$printerName $modelProbeResponse".uppercase().trim()

        // 1. Dedicated thermal barcode / gap-label printers (TSPL2)
        val labelTokens = listOf(
            "XP-365", "XP365", "XP-236", "XP236", "XP-370", "XP370", "XP-350", "XP350",
            "XP-420", "XP420", "XP-470", "XP470", "GP-3120", "GP3120", "GP-2120", "GP-1324",
            "4BARCODE", "TSC", "TSPL", "NIIMBOT", "B21", "D11", "LABEL", "BARCODE",
            "ZEBRA", "GODEX", "GAINSCHA", "HPRT N41", "LPQ", "TDP-"
        )
        if (labelTokens.any { combined.contains(it) }) {
            val isWideLabel = combined.contains("50") || combined.contains("420") || combined.contains("470") || combined.contains("N41")
            val lbl = if (isWideLabel) BarcodeLabelSize.LABEL_50x30 else BarcodeLabelSize.LABEL_40x30
            return PrinterAutoSpec(
                paperWidthMm = 58,
                dotWidthPx = 384,
                isLabelPrinter = true,
                suggestedLabelSize = lbl,
                summary = "Auto: Label Printer (${lbl.label} TSPL)"
            )
        }

        // 2. Wide 80mm (576-dot) POS thermal receipt printers
        val wide80Tokens = listOf(
            "80MM", "XP-80", "XP80", "XP-Q80", "XP-C80", "XP-T80", "XP-N160", "XP-E200",
            "POS-80", "POS80", "RP80", "RP-80", "GP-80", "GP80", "ZJ-80", "ZJ80",
            "TM-T82", "TM-T88", "TM-M30", "TM-T20", "EPSON TM", "SRP-350", "BIXOLON",
            "MTP-3", "MPT-3", "PT-380", "PT380", "ZY80", "TP80", "MUNBYN", "STAR TSP",
            "80 SERIES", "80-II", "80III", "80IV"
        )
        if (wide80Tokens.any { combined.contains(it) }) {
            return PrinterAutoSpec(
                paperWidthMm = 80,
                dotWidthPx = 576,
                isLabelPrinter = false,
                suggestedLabelSize = BarcodeLabelSize.ROLL_80_2UP,
                summary = "Auto: 80mm Wide (576 dots • 2-Up Barcodes)"
            )
        }

        // 3. Standard 58mm (384-dot) portable / desktop POS thermal printers
        val std58Tokens = listOf(
            "58MM", "XP-58", "XP58", "POS-58", "POS58", "MTP-2", "MPT-II", "MPT2",
            "PT-210", "PT210", "RPP02", "RPP-02", "GOOJPRT", "ZJ-58", "ZJ58",
            "INNERPRINTER", "SUNMI", "BT-58", "MP58", "MHT-P58", "58 SERIES"
        )
        if (std58Tokens.any { combined.contains(it) }) {
            return PrinterAutoSpec(
                paperWidthMm = 58,
                dotWidthPx = 384,
                isLabelPrinter = false,
                suggestedLabelSize = BarcodeLabelSize.ROLL_58,
                summary = "Auto: 58mm Standard (384 dots)"
            )
        }

        // 4. Wi-Fi LAN thermal printers on port 9100 are predominantly 80mm desktop units unless named 58
        if (printerType.equals("WIFI", ignoreCase = true) && !combined.contains("58")) {
            return PrinterAutoSpec(
                paperWidthMm = 80,
                dotWidthPx = 576,
                isLabelPrinter = false,
                suggestedLabelSize = BarcodeLabelSize.ROLL_80_2UP,
                summary = "Auto: 80mm Wi-Fi POS (576 dots)"
            )
        }

        val labelSuffix = if (printerName.isNotBlank()) " (${printerName.take(18)})" else ""
        return PrinterAutoSpec(
            paperWidthMm = 58,
            dotWidthPx = 384,
            isLabelPrinter = false,
            suggestedLabelSize = BarcodeLabelSize.ROLL_58,
            summary = "Auto: 58mm Standard$labelSuffix"
        )
    }

    /**
     * Resolves the effective receipt paper width (58mm or 80mm).
     * When shop.paperWidthMm == 0 (Auto), automatically matches the connected printer.
     */
    fun resolveEffectiveReceiptWidthMm(shop: ShopEntity): Int {
        if (shop.paperWidthMm >= 80) return 80
        if (shop.paperWidthMm in 50..79) return 58
        val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType)
        _detectedSpec.value = spec
        return spec.paperWidthMm
    }

    /**
     * Resolves the effective barcode label size.
     * When requested == AUTO, automatically matches the connected printer (TSPL gap label, 80mm 2-up, or 58mm roll).
     */
    fun resolveEffectiveLabelSize(shop: ShopEntity, requested: BarcodeLabelSize): BarcodeLabelSize {
        if (requested != BarcodeLabelSize.AUTO) return requested
        val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType)
        _detectedSpec.value = spec
        if (spec.isLabelPrinter) return spec.suggestedLabelSize
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        return if (effMm >= 80) BarcodeLabelSize.ROLL_80_2UP else BarcodeLabelSize.ROLL_58
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetooth(context: Context): List<DiscoveredPrinter> = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
        mgr.adapter?.bondedDevices?.map { DiscoveredPrinter(it.name ?: "BT Printer", it.address) }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }.getOrDefault(emptyList())

    fun listUsbPrinters(context: Context): List<DiscoveredPrinter> = runCatching {
        val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        mgr.deviceList.values.map { DiscoveredPrinter(it.productName ?: "USB Printer (${it.vendorId}:${it.productId})", it.deviceName) }
    }.getOrDefault(emptyList())

    fun requestUsbPermission(context: Context, deviceName: String) {
        val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val dev = mgr.deviceList[deviceName] ?: return
        if (!mgr.hasPermission(dev)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            mgr.requestPermission(dev, PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERM), flags))
        }
    }

    suspend fun testConnection(context: Context, shop: ShopEntity): Result<PrinterAutoSpec> {
        // ESC @ (init) + GS I 67 (optional model string probe — ignored harmlessly by printers without readback)
        val res = sendBytesWithOptionalProbe(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort)
        return res.map { probe ->
            if (probe.isNotBlank()) cachedProbeResponse = probe
            val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType, probe.ifBlank { cachedProbeResponse })
            _detectedSpec.value = spec
            spec
        }
    }

    suspend fun printBitmap(context: Context, shop: ShopEntity, bmp: Bitmap): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bitmapToEscPos(bmp, feedLines = 4, cutPaper = true))

    suspend fun printReceipt(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> {
        val bytes = buildReceiptRasterBytes(shop, sale, items)
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bytes)
    }

    /**
     * Prints one or many barcode label jobs with exact copy counts, auto-sized to the connected printer:
     * - Dedicated Label Printer (38x25, 40x30, 50x30): native TSPL2 gap-aligned bitmap + hardware PRINT copies
     * - 80mm Thermal Roll: smart 2-up side-by-side labels (50% paper savings) with dashed cut guides
     * - 58mm Thermal Roll: crisp full-width labels with dashed scissor cut guides between copies
     */
    suspend fun printBarcodeLabels(
        context: Context,
        shop: ShopEntity,
        jobs: List<BarcodePrintJobItem>,
        config: BarcodeLabelConfig = BarcodeLabelConfig()
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanJobs = jobs.filter { it.copies > 0 }.map { it.copy(copies = it.copies.coerceAtMost(500)) }
        if (cleanJobs.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Select at least 1 label to print."))

        val effectiveSize = resolveEffectiveLabelSize(shop, config.size)
        val totalLabels = cleanJobs.sumOf { it.copies }
        val payload = buildBarcodeBatchBytes(shop, cleanJobs, config, effectiveSize)
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, payload)
            .map { totalLabels }
    }

    suspend fun printTestBarcodeLabel(
        context: Context,
        shop: ShopEntity,
        config: BarcodeLabelConfig = BarcodeLabelConfig()
    ): Result<BarcodeLabelSize> {
        val effectiveSize = resolveEffectiveLabelSize(shop, config.size)
        val dummyProduct = com.lankapos.app.data.local.ProductEntity(
            id = "test_barcode",
            shopId = shop.id,
            name = "ZELVO Test Item (සාම්පල්)",
            barcode = "2001234567893",
            unit = "pcs",
            sellingPriceCents = 45000L
        )
        val job = BarcodePrintJobItem(dummyProduct, dummyProduct.barcode, copies = if (effectiveSize.isTwoUp) 2 else 1)
        return printBarcodeLabels(context, shop, listOf(job), config).map { effectiveSize }
    }

    /** Builds raw printer bytes (TSPL2 or ESC/POS 58mm/80mm) for a multi-copy barcode batch. */
    fun buildBarcodeBatchBytes(
        shop: ShopEntity,
        jobs: List<BarcodePrintJobItem>,
        config: BarcodeLabelConfig,
        effectiveSize: BarcodeLabelSize
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val cur = shop.currency

        fun formatLabelPrice(job: BarcodePrintJobItem): String {
            if (!config.showPrice) return ""
            val base = Money.format(job.product.sellingPriceCents, cur)
            return if (config.showUnit && job.product.unit.isNotBlank()) "$base / ${job.product.unit}" else base
        }

        if (effectiveSize.isGapLabel) {
            // Native TSPL2 commands — fast, exact copies, automatic gap-sensor feed!
            for (job in jobs) {
                val bmp = BarcodeUtils.generateLabelBitmap(
                    shopName = shop.name,
                    productName = job.product.name,
                    priceText = formatLabelPrice(job),
                    barcodeValue = job.barcodeValue,
                    widthPx = effectiveSize.dotWidthPx,
                    heightPx = effectiveSize.dotHeightPx,
                    config = config
                )
                out.write(buildTsplLabelBytes(bmp, effectiveSize.widthMm, effectiveSize.heightMm, job.copies))
                bmp.recycle()
            }
            return out.toByteArray()
        }

        // ESC/POS Thermal Receipt Roll (58mm single-up OR 80mm 2-up twin labels)
        out.write(byteArrayOf(0x1B, 0x40)) // Init printer once

        if (effectiveSize.isTwoUp) {
            val singleW = 280
            val singleH = 216
            // Expand into individual label bitmaps in pairs to minimize peak RAM
            val pendingQueue = ArrayDeque<Pair<BarcodePrintJobItem, Int>>()
            jobs.forEach { pendingQueue.addLast(it to it.copies) }

            val cutStrip = makeCutGuideBitmap(576)
            val cutBytes = bitmapToEscPosRasterOnly(cutStrip)
            cutStrip.recycle()

            val cachedBitmaps = mutableMapOf<String, Bitmap>()
            fun getBmp(job: BarcodePrintJobItem): Bitmap = cachedBitmaps.getOrPut("${job.product.id}_${job.barcodeValue}") {
                BarcodeUtils.generateLabelBitmap(
                    shopName = shop.name,
                    productName = job.product.name,
                    priceText = formatLabelPrice(job),
                    barcodeValue = job.barcodeValue,
                    widthPx = singleW,
                    heightPx = singleH,
                    config = config
                )
            }

            fun popNext(): BarcodePrintJobItem? {
                if (pendingQueue.isEmpty()) return null
                val (job, rem) = pendingQueue.removeFirst()
                if (rem > 1) pendingQueue.addFirst(job to (rem - 1))
                return job
            }

            var firstRow = true
            while (pendingQueue.isNotEmpty()) {
                val leftJob = popNext() ?: break
                val rightJob = popNext()
                if (!firstRow) out.write(cutBytes)
                firstRow = false
                val rowBmp = BarcodeUtils.composeTwoUpRowBitmap(
                    left = getBmp(leftJob),
                    right = rightJob?.let { getBmp(it) },
                    totalWidthPx = 576
                )
                out.write(bitmapToEscPosRasterOnly(rowBmp))
                rowBmp.recycle()
            }
            cachedBitmaps.values.forEach { it.recycle() }
        } else {
            val w = 384
            val h = 224
            val cutStrip = makeCutGuideBitmap(w)
            val cutBytes = bitmapToEscPosRasterOnly(cutStrip)
            cutStrip.recycle()

            var first = true
            for (job in jobs) {
                val bmp = BarcodeUtils.generateLabelBitmap(
                    shopName = shop.name,
                    productName = job.product.name,
                    priceText = formatLabelPrice(job),
                    barcodeValue = job.barcodeValue,
                    widthPx = w,
                    heightPx = h,
                    config = config
                )
                val raster = bitmapToEscPosRasterOnly(bmp)
                bmp.recycle()
                repeat(job.copies) {
                    if (!first) out.write(cutBytes)
                    first = false
                    out.write(raster)
                }
            }
        }

        out.write(byteArrayOf(0x1B, 0x64, 0x04)) // Feed 4 lines cleanly past tear bar
        out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // Partial cut (ignored if printer has no cutter)
        return out.toByteArray()
    }

    /**
     * Generates a valid TSPL2 gap-label command block (works on Xprinter XP-365B/236B/370B, Gprinter, TSC, 4Barcode).
     * Note: In TSPL2 BITMAP mode 0, bit 0 = BLACK dot and bit 1 = WHITE dot.
     */
    fun buildTsplLabelBytes(bmp: Bitmap, widthMm: Int, heightMm: Int, copies: Int): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val rowBytes = (w + 7) / 8
        val out = ByteArrayOutputStream()
        val header = buildString {
            append("SIZE $widthMm mm, $heightMm mm\r\n")
            append("GAP 2 mm, 0 mm\r\n")
            append("DIRECTION 1,0\r\n")
            append("REFERENCE 0,0\r\n")
            append("CLS\r\n")
            append("BITMAP 0,0,$rowBytes,$h,0,")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))

        val rowPixels = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(rowPixels, 0, w, 0, y, w, 1)
            for (bx in 0 until rowBytes) {
                var byteVal = 0xFF // Start all white (1 = white in TSPL)
                for (bit in 0 until 8) {
                    val x = bx * 8 + bit
                    if (x < w) {
                        val c = rowPixels[x]
                        val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                        if (lum < 150) {
                            byteVal = byteVal and (1 shl (7 - bit)).inv() // 0 = black dot
                        }
                    }
                }
                out.write(byteVal)
            }
        }
        out.write("\r\nPRINT ${copies.coerceIn(1, 500)},1\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun makeCutGuideBitmap(widthPx: Int): Bitmap {
        val b = Bitmap.createBitmap(widthPx, 20, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val p = Paint().apply {
            color = Color.BLACK
            strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        c.drawLine(8f, 10f, (widthPx - 8).toFloat(), 10f, p)
        return b
    }

    suspend fun printTestPage(context: Context, shop: ShopEntity): Result<Unit> {
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        val testSale = SaleEntity(
            id = "test", shopId = shop.id, invoiceNumber = "${shop.invoicePrefix.ifBlank { "INV" }}-TEST-001",
            customerName = "Auto Size: ${effMm}mm", cashierName = "Admin",
            subtotalCents = 150000L, itemDiscountCents = 0L, billDiscountCents = 0L,
            taxCents = 0L, grandTotalCents = 150000L, totalCostCents = 100000L, profitCents = 50000L,
            paymentMethod = "CASH", cashPaidCents = 200000L, paidAmountCents = 150000L, changeAmountCents = 50000L
        )
        val testItems = listOf(
            SaleItemEntity("t1", "test", shop.id, "", "සිංහල පරීක්ෂාව ✓", "", "pcs", 1.0, 0.0, 50000L, 100000L, 0L, 100000L),
            SaleItemEntity("t2", "test", shop.id, "", "தமிழ் சோதனை ✓", "", "pcs", 1.0, 0.0, 50000L, 50000L, 0L, 50000L)
        )
        return printReceipt(context, shop, testSale, testItems)
    }

    suspend fun kickCashDrawer(context: Context, shop: ShopEntity): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte()))

    fun buildReceiptRasterBytes(shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): ByteArray {
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        val w = if (effMm >= 80) 576 else 384
        val pad = if (w >= 576) 14 else 10
        val innerW = w - pad * 2
        val baseSize = when (shop.receiptFontSize) {
            "COMPACT" -> if (w >= 576) 20f else 17f
            "LARGE" -> if (w >= 576) 27f else 22f
            else -> if (w >= 576) 23f else 19.5f
        }
        val align = if (shop.headerAlign == "LEFT") Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
        val cur = shop.currency

        val blocks = mutableListOf<Bitmap>()
        fun addTextBlock(txt: String, size: Float, bold: Boolean = false, alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) {
            if (txt.isBlank()) return
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, innerW).setAlignment(alignment).setLineSpacing(3f, 1f).build()
            val b = Bitmap.createBitmap(w, layout.height + 4, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE); c.translate(pad.toFloat(), 2f); layout.draw(c)
            blocks.add(b)
        }
        fun addRow(left: String, right: String, size: Float, bold: Boolean = false) {
            val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val rp = TextPaint(lp).apply { textAlign = Paint.Align.RIGHT }
            // Dynamically reserve exact width of the right price so long Sinhala/English item names wrap cleanly without ever overlapping!
            val rightW = rp.measureText(right).toInt()
            val leftMaxW = (innerW - rightW - 10).coerceAtLeast((innerW * 0.42f).toInt())
            val safeLeft = left.ifBlank { " " }
            val leftLayout = StaticLayout.Builder.obtain(safeLeft, 0, safeLeft.length, lp, leftMaxW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1f)
                .build()
            val rowH = maxOf(leftLayout.height + 4, (size * 1.42f).toInt())
            val b = Bitmap.createBitmap(w, rowH, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            c.save(); c.translate(pad.toFloat(), 2f); leftLayout.draw(c); c.restore()
            c.drawText(right, (w - pad).toFloat(), size + 2f, rp)
            blocks.add(b)
        }
        fun addRule() {
            val b = Bitmap.createBitmap(w, 12, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            val p = Paint().apply { color = Color.BLACK; strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f) }
            c.drawLine(pad.toFloat(), 6f, (w - pad).toFloat(), 6f, p)
            blocks.add(b)
        }

        // Logo auto-scaled cleanly to paper width
        if (shop.showLogo && shop.logoPath.isNotBlank()) {
            MediaStoreHelper.loadBitmapUncached(shop.logoPath)?.let { raw ->
                val maxH = when (shop.logoSize) {
                    "SMALL" -> if (w >= 576) 76 else 60
                    "LARGE" -> if (w >= 576) 172 else 136
                    else -> if (w >= 576) 124 else 98
                }
                val targetW = ((raw.width.toFloat() / raw.height.coerceAtLeast(1)) * maxH).toInt().coerceIn(48, innerW)
                val b = Bitmap.createBitmap(w, maxH + 10, Bitmap.Config.ARGB_8888)
                val c = Canvas(b); c.drawColor(Color.WHITE)
                val left = if (shop.headerAlign == "LEFT") pad else (w - targetW) / 2
                c.drawBitmap(raw, null, Rect(left, 4, left + targetW, maxH + 4), null)
                raw.recycle()
                blocks.add(b)
            }
        }

        addTextBlock(shop.name.ifBlank { "ZELVO" }, baseSize + 6f, bold = true, alignment = align)
        if (shop.headerNote.isNotBlank()) addTextBlock(shop.headerNote, baseSize - 2f, alignment = align)
        if (shop.showAddress && shop.address.isNotBlank()) addTextBlock(shop.address, baseSize - 2f, alignment = align)
        if (shop.showPhone && shop.phone.isNotBlank()) addTextBlock("Tel: ${shop.phone}", baseSize - 2f, alignment = align)
        val reg = buildList {
            if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
            if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
        }.joinToString("  ")
        if (reg.isNotBlank()) addTextBlock(reg, baseSize - 3f, alignment = align)

        addRule()
        addTextBlock("Invoice: ${sale.invoiceNumber}", baseSize - 1f, bold = true)
        if (shop.showDateTime) addTextBlock("Date: ${Money.formatDateTime(sale.createdAt, shop.timeZone)}", baseSize - 2f)
        if (shop.showCashier && sale.cashierName.isNotBlank()) addTextBlock("Cashier: ${sale.cashierName}", baseSize - 2f)
        if (shop.showCustomer && sale.customerName.isNotBlank()) addTextBlock("Customer: ${sale.customerName}", baseSize - 2f)
        if (sale.exchangeRefInvoiceNumber.isNotBlank()) addTextBlock("Exchange Ref: ${sale.exchangeRefInvoiceNumber}", baseSize - 2f)
        addRule()

        items.forEach { it ->
            addRow(it.name, Money.formatPlain(it.totalCents), baseSize, bold = true)
            val detail = "  ${Money.formatQty(it.qty)} ${it.unit} x ${Money.formatPlain(it.unitPriceCents)}" +
                if (shop.showDiscounts && it.discountCents > 0L) "  (-${Money.formatPlain(it.discountCents)})" else ""
            addTextBlock(detail, baseSize - 2.5f)
        }
        addRule()
        addRow("Subtotal", Money.format(sale.subtotalCents, cur), baseSize)
        val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
        if (shop.showDiscounts && totalDisc > 0L) addRow("Discount", "-${Money.format(totalDisc, cur)}", baseSize)
        if (sale.taxCents > 0L) addRow("Tax (${shop.taxRate}%)", Money.format(sale.taxCents, cur), baseSize)
        addRow("TOTAL", Money.format(sale.grandTotalCents, cur), baseSize + 3f, bold = true)

        if (shop.showPaymentBreakdown) {
            addRule()
            if (sale.cashPaidCents > 0L) addRow("Cash (${sale.paymentMethod})", Money.format(sale.cashPaidCents, cur), baseSize - 1f)
            if (sale.cardPaidCents > 0L) addRow("Card", Money.format(sale.cardPaidCents, cur), baseSize - 1f)
            if (sale.bankPaidCents > 0L) addRow("Bank Transfer", Money.format(sale.bankPaidCents, cur), baseSize - 1f)
            if (sale.changeAmountCents > 0L) addRow("Change", Money.format(sale.changeAmountCents, cur), baseSize + 1f, bold = true)
            if (sale.creditAmountCents > 0L) addRow("Balance Due", Money.format(sale.creditAmountCents, cur), baseSize + 1f, bold = true)
        }

        if (shop.showBarcode) {
            val barW = (innerW - 20).coerceAtLeast(200)
            val barH = if (w >= 576) 84 else 68
            BarcodeUtils.generateBarcodeBitmap(sale.invoiceNumber, barW, barH)?.let { bar ->
                val b = Bitmap.createBitmap(w, barH + 14, Bitmap.Config.ARGB_8888)
                val c = Canvas(b); c.drawColor(Color.WHITE)
                c.drawBitmap(bar, ((w - bar.width) / 2f), 8f, null)
                bar.recycle()
                blocks.add(b)
            }
        }
        if (shop.receiptFooter.isNotBlank()) addTextBlock(shop.receiptFooter, baseSize - 1f, alignment = Layout.Alignment.ALIGN_CENTER)
        if (shop.showAppBranding) addTextBlock("Powered by ZELVO", baseSize - 4f, alignment = Layout.Alignment.ALIGN_CENTER)

        val totalH = blocks.sumOf { it.height } + 24
        val merged = Bitmap.createBitmap(w, totalH, Bitmap.Config.ARGB_8888)
        val mc = Canvas(merged); mc.drawColor(Color.WHITE)
        var y = 6f
        blocks.forEach { blk ->
            mc.drawBitmap(blk, 0f, y, null)
            y += blk.height
            blk.recycle()
        }
        val out = bitmapToEscPos(merged, feedLines = 4, cutPaper = true)
        merged.recycle()
        return out
    }

    private fun bitmapToEscPosRasterOnly(bmp: Bitmap): ByteArray {
        val w = bmp.width; val h = bmp.height; val rowBytes = (w + 7) / 8
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00))
        out.write(byteArrayOf((rowBytes and 0xFF).toByte(), ((rowBytes shr 8) and 0xFF).toByte()))
        out.write(byteArrayOf((h and 0xFF).toByte(), ((h shr 8) and 0xFF).toByte()))
        val rowPixels = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(rowPixels, 0, w, 0, y, w, 1)
            for (bx in 0 until rowBytes) {
                var byteVal = 0
                for (bit in 0 until 8) {
                    val x = bx * 8 + bit
                    if (x < w) {
                        val c = rowPixels[x]
                        val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                        if (lum < 150) byteVal = byteVal or (1 shl (7 - bit))
                    }
                }
                out.write(byteVal)
            }
        }
        return out.toByteArray()
    }

    private fun bitmapToEscPos(bmp: Bitmap, feedLines: Int = 4, cutPaper: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1B, 0x40))
        out.write(bitmapToEscPosRasterOnly(bmp))
        if (feedLines > 0) out.write(byteArrayOf(0x1B, 0x64, feedLines.coerceIn(1, 10).toByte()))
        if (cutPaper) out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00))
        return out.toByteArray()
    }

    private suspend fun sendBytesWithOptionalProbe(
        context: Context,
        type: String,
        label: String,
        address: String,
        port: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanAddr = address.trim()
        val display = label.ifBlank { cleanAddr.ifBlank { type } }
        if (type == "NONE" || cleanAddr.isBlank()) {
            val err = IllegalStateException("Select and save a thermal printer first.")
            _state.value = PrinterConnState.Error(err.message ?: "No printer")
            return@withContext Result.failure(err)
        }
        _state.value = PrinterConnState.Connecting(display)
        val initAndProbe = byteArrayOf(0x1B, 0x40, 0x1D, 0x49, 0x43) // ESC @ + GS I 67 (model name inquiry)
        val res: Result<String> = when (type) {
            "BLUETOOTH" -> sendBluetoothClassicWithProbe(context, cleanAddr, initAndProbe)
            "WIFI" -> sendWifiTcpWithProbe(cleanAddr, port.coerceIn(1, 65535), initAndProbe)
            "BLE" -> sendBle(context, cleanAddr, byteArrayOf(0x1B, 0x40)).map { "" }
            "USB" -> sendUsb(context, cleanAddr, byteArrayOf(0x1B, 0x40)).map { "" }
            else -> Result.failure(IllegalArgumentException("Unsupported printer type: $type"))
        }
        res.onSuccess { _state.value = PrinterConnState.Connected(display, type, cleanAddr, System.currentTimeMillis()) }
            .onFailure { _state.value = PrinterConnState.Error(it.localizedMessage ?: "Printer connection failed") }
        res
    }

    private suspend fun sendBytes(context: Context, type: String, label: String, address: String, port: Int, payload: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            val cleanAddr = address.trim()
            val display = label.ifBlank { cleanAddr.ifBlank { type } }
            if (type == "NONE" || cleanAddr.isBlank()) {
                val err = IllegalStateException("Select and save a thermal printer first.")
                _state.value = PrinterConnState.Error(err.message ?: "No printer")
                return@withContext Result.failure(err)
            }
            _state.value = PrinterConnState.Connecting(display)
            val res = when (type) {
                "BLUETOOTH" -> sendBluetoothClassic(context, cleanAddr, payload)
                "BLE" -> sendBle(context, cleanAddr, payload)
                "WIFI" -> sendWifiTcp(cleanAddr, port.coerceIn(1, 65535), payload)
                "USB" -> sendUsb(context, cleanAddr, payload)
                else -> Result.failure(IllegalArgumentException("Unsupported printer type: $type"))
            }
            res.onSuccess { _state.value = PrinterConnState.Connected(display, type, cleanAddr, System.currentTimeMillis()) }
                .onFailure { _state.value = PrinterConnState.Error(it.localizedMessage ?: "Printer connection failed") }
            res
        }

    @SuppressLint("MissingPermission")
    private fun sendBluetoothClassicWithProbe(context: Context, mac: String, payload: ByteArray): Result<String> = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: error("Bluetooth unavailable")
        val adapter = mgr.adapter ?: error("Bluetooth adapter not found")
        if (!adapter.isEnabled) error("Turn on Bluetooth first.")
        val device = adapter.getRemoteDevice(mac)
        adapter.cancelDiscovery()
        device.createRfcommSocketToServiceRecord(SPP_UUID).use { s ->
            s.connect()
            s.outputStream.write(payload)
            s.outputStream.flush()
            Thread.sleep(220L)
            val avail = runCatching { s.inputStream.available() }.getOrDefault(0)
            if (avail > 0) {
                val buf = ByteArray(avail.coerceAtMost(128))
                val n = s.inputStream.read(buf)
                if (n > 0) String(buf, 0, n, Charsets.US_ASCII).filter { it.code in 32..126 }.trim() else ""
            } else ""
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendBluetoothClassic(context: Context, mac: String, payload: ByteArray): Result<Unit> = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: error("Bluetooth unavailable")
        val adapter = mgr.adapter ?: error("Bluetooth adapter not found")
        if (!adapter.isEnabled) error("Turn on Bluetooth first.")
        val device = adapter.getRemoteDevice(mac)
        adapter.cancelDiscovery()
        device.createRfcommSocketToServiceRecord(SPP_UUID).use { s ->
            s.connect()
            // Chunked write for reliable large multi-label Bluetooth transfers
            var off = 0
            while (off < payload.size) {
                val len = minOf(2048, payload.size - off)
                s.outputStream.write(payload, off, len)
                off += len
                if (off < payload.size) Thread.sleep(12L)
            }
            s.outputStream.flush()
            Thread.sleep(180L)
        }
    }

    private fun sendWifiTcpWithProbe(host: String, port: Int, payload: ByteArray): Result<String> = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 5000)
            s.soTimeout = 280
            s.getOutputStream().apply { write(payload); flush() }
            runCatching {
                val buf = ByteArray(128)
                val n = s.getInputStream().read(buf)
                if (n > 0) String(buf, 0, n, Charsets.US_ASCII).filter { it.code in 32..126 }.trim() else ""
            }.getOrDefault("")
        }
    }

    private fun sendWifiTcp(host: String, port: Int, payload: ByteArray): Result<Unit> = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 5000); s.soTimeout = 5000
            s.getOutputStream().apply { write(payload); flush() }
        }
    }

    private fun sendUsb(context: Context, deviceName: String, payload: ByteArray): Result<Unit> = runCatching {
        val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: error("USB host unavailable")
        val dev = mgr.deviceList[deviceName] ?: error("USB printer disconnected")
        if (!mgr.hasPermission(dev)) { requestUsbPermission(context, deviceName); error("Grant USB permission and try again.") }
        val intf = (0 until dev.interfaceCount).map { dev.getInterface(it) }
            .firstOrNull { i -> (0 until i.endpointCount).any { i.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT && i.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK } }
            ?: error("No writable USB bulk endpoint found.")
        val ep = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
            .first { it.direction == UsbConstants.USB_DIR_OUT && it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val conn = mgr.openDevice(dev) ?: error("Could not open USB printer.")
        try {
            check(conn.claimInterface(intf, true)) { "Could not claim USB interface." }
            var off = 0
            while (off < payload.size) {
                val chunk = minOf(4096, payload.size - off)
                val sent = conn.bulkTransfer(ep, payload.copyOfRange(off, off + chunk), chunk, 4000)
                if (sent < 0) error("USB transfer failed at byte $off.")
                off += sent
            }
        } finally { conn.releaseInterface(intf); conn.close() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendBle(context: Context, mac: String, payload: ByteArray): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                cont.resume(Result.failure(IllegalStateException("Turn on Bluetooth for BLE printer."))); return@suspendCancellableCoroutine
            }
            val device = try { adapter.getRemoteDevice(mac) } catch (e: Exception) {
                cont.resume(Result.failure(e)); return@suspendCancellableCoroutine
            }
            var gattRef: BluetoothGatt? = null
            fun finish(r: Result<Unit>) { runCatching { gattRef?.disconnect(); gattRef?.close() }; if (cont.isActive) cont.resume(r) }
            val cb = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) finish(Result.failure(IllegalStateException("BLE error ($status)")))
                    else if (newState == BluetoothProfile.STATE_CONNECTED) gatt.discoverServices()
                    else if (newState == BluetoothProfile.STATE_DISCONNECTED) finish(Result.failure(IllegalStateException("BLE disconnected")))
                }
                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) { finish(Result.failure(IllegalStateException("BLE discovery failed"))); return }
                    val ch = BLE_SERVICES.firstNotNullOfOrNull { gatt.getService(it) }?.characteristics?.firstOrNull {
                        (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 || (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    } ?: gatt.services.flatMap { it.characteristics }.firstOrNull {
                        (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 || (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    }
                    if (ch == null) { finish(Result.failure(IllegalStateException("No writable BLE characteristic"))); return }
                    var off = 0
                    while (off < payload.size) {
                        val slice = payload.copyOfRange(off, minOf(payload.size, off + 20))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeCharacteristic(ch, slice, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                        } else {
                            writeLegacyBleChunk(gatt, ch, slice)
                        }
                        off += slice.size; Thread.sleep(15L)
                    }
                    finish(Result.success(Unit))
                }
            }
            @Suppress("DEPRECATION")
            gattRef = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE) else device.connectGatt(context, false, cb)
            cont.invokeOnCancellation { runCatching { gattRef?.disconnect(); gattRef?.close() } }
        }

    @Suppress("DEPRECATION")
    private fun writeLegacyBleChunk(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, slice: ByteArray) {
        ch.value = slice
        gatt.writeCharacteristic(ch)
    }
}
