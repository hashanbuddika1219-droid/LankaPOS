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

enum class PrinterWorkMode(val code: String) {
    /** Auto-selects TSPL for label/dual-mode printers (XP-365B) and ESC/POS for standard POS receipt printers. */
    AUTO("AUTO"),
    /** Forces ESC/POS protocol (for standard POS receipt printers or XP-365B switched to hardware Receipt mode). */
    RECEIPT_ESCPOS("RECEIPT_ESCPOS"),
    /** Forces TSPL protocol (for XP-365B in Label mode — bills use GAP 0 continuous TSPL so zero endless feed; barcodes use GAP 2mm stickers). */
    LABEL_TSPL("LABEL_TSPL");

    companion object {
        fun fromCode(raw: String?): PrinterWorkMode =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class PrinterAutoSpec(
    val paperWidthMm: Int,
    val dotWidthPx: Int,
    val isLabelPrinter: Boolean,
    val suggestedLabelSize: BarcodeLabelSize,
    val summary: String,
    val isDualMode: Boolean = false
)

sealed class PrinterConnState {
    data object Disconnected : PrinterConnState()
    data class Connecting(val label: String) : PrinterConnState()
    data class Connected(val label: String, val type: String, val address: String, val verifiedAt: Long) : PrinterConnState()
    data class Error(val message: String) : PrinterConnState()
}

/**
 * Supermarket-grade ESC/POS & TSPL2 thermal printer driver (BT Classic, BLE GATT, Wi-Fi TCP, USB OTG).
 * Features automatic printer width & dual-mode detection (including Xprinter XP-365B 76mm/80mm),
 * 1-button Receipt (ESC/POS) <-> Label (TSPL) mode switching, TSPL continuous-paper receipt printing
 * (GAP 0 mm, 0 mm) to eliminate endless blank feeding on dual-mode printers, dynamic text-wrapping
 * so Sinhala/Tamil/English names never clip, 80mm 2-up barcode paper saving, and native TSPL2 gap-label printing.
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
    // 3200 dots (400mm / ~35 items) uses only ~230 KB (<6% of 4MB XP-365B RAM) so bills print as ONE unbroken piece!
    private const val MAX_TSPL_CHUNK_DOTS = 3200

    private val _state = MutableStateFlow<PrinterConnState>(PrinterConnState.Disconnected)
    val connectionState: StateFlow<PrinterConnState> = _state.asStateFlow()

    private val _detectedSpec = MutableStateFlow<PrinterAutoSpec?>(null)
    val detectedSpec: StateFlow<PrinterAutoSpec?> = _detectedSpec.asStateFlow()

    private val _workMode = MutableStateFlow(PrinterWorkMode.AUTO)
    val workMode: StateFlow<PrinterWorkMode> = _workMode.asStateFlow()

    private var cachedProbeResponse: String = ""

    fun setWorkMode(mode: PrinterWorkMode) {
        _workMode.value = mode
    }

    fun disconnect() {
        _state.value = PrinterConnState.Disconnected
        cachedProbeResponse = ""
    }

    /**
     * Automatically detects paper width (58mm vs 80mm), dual-mode capability (e.g. XP-365B),
     * and dedicated label printer protocol (TSPL) from Bluetooth/USB/Wi-Fi printer name
     * and optional ESC/POS GS I model inquiry response.
     */
    fun detectPrinterSpec(
        printerName: String,
        printerAddress: String = "",
        printerType: String = "",
        modelProbeResponse: String = cachedProbeResponse
    ): PrinterAutoSpec {
        val combined = "$printerName $modelProbeResponse".uppercase().trim()

        // 1. Dual-mode 3-inch (76mm print width / 80mm roll, 576 dots) Label + Receipt printers
        val dualMode80Tokens = listOf(
            "XP-365", "XP365", "XP-370", "XP370", "XP-350", "XP350", "XP-Q301",
            "GP-3120", "GP3120", "365B", "370B", "350B"
        )
        if (dualMode80Tokens.any { combined.contains(it) }) {
            return PrinterAutoSpec(
                paperWidthMm = 80,
                dotWidthPx = 576,
                isLabelPrinter = true,
                suggestedLabelSize = BarcodeLabelSize.LABEL_40x30,
                summary = "Auto: Dual-Mode 80mm (Label TSPL + Bill)",
                isDualMode = true
            )
        }

        // 2. Dedicated thermal barcode / gap-label printers (TSPL2)
        val labelTokens = listOf(
            "XP-236", "XP236", "XP-420", "XP420", "XP-470", "XP470", "GP-2120", "GP-1324",
            "4BARCODE", "TSC", "TSPL", "NIIMBOT", "B21", "D11", "LABEL", "BARCODE",
            "ZEBRA", "GODEX", "GAINSCHA", "HPRT N41", "LPQ", "TDP-"
        )
        if (labelTokens.any { combined.contains(it) }) {
            val isWideLabel = combined.contains("50") || combined.contains("420") || combined.contains("470") || combined.contains("N41")
            val lbl = if (isWideLabel) BarcodeLabelSize.LABEL_50x30 else BarcodeLabelSize.LABEL_40x30
            val wMm = if (isWideLabel) 80 else 58
            val dots = if (isWideLabel) 576 else 384
            return PrinterAutoSpec(
                paperWidthMm = wMm,
                dotWidthPx = dots,
                isLabelPrinter = true,
                suggestedLabelSize = lbl,
                summary = "Auto: Label Printer (${lbl.label} TSPL)"
            )
        }

        // 3. Wide 80mm (576-dot) POS thermal receipt printers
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

        // 4. Standard 58mm (384-dot) portable / desktop POS thermal printers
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

        // 5. Wi-Fi LAN thermal printers on port 9100 are predominantly 80mm desktop units unless named 58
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
     * Resolves the active printer protocol (RECEIPT_ESCPOS vs LABEL_TSPL).
     * Manual 1-button switch always overrides auto-detection so dual-mode printers like XP-365B
     * work cleanly in either hardware mode without runaway paper feeding.
     */
    fun resolveEffectiveWorkMode(
        shop: ShopEntity,
        preferred: PrinterWorkMode = _workMode.value
    ): PrinterWorkMode {
        if (preferred != PrinterWorkMode.AUTO) return preferred
        val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType)
        _detectedSpec.value = spec
        return if (spec.isLabelPrinter) PrinterWorkMode.LABEL_TSPL else PrinterWorkMode.RECEIPT_ESCPOS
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
     * When requested == AUTO, respects the active 1-button work mode:
     * - LABEL_TSPL: gap sticker label (40x30 or 50x30)
     * - RECEIPT_ESCPOS: continuous receipt roll (80mm 2-up or 58mm)
     */
    fun resolveEffectiveLabelSize(
        shop: ShopEntity,
        requested: BarcodeLabelSize,
        workModeOverride: PrinterWorkMode = _workMode.value
    ): BarcodeLabelSize {
        if (requested != BarcodeLabelSize.AUTO) return requested
        val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType)
        _detectedSpec.value = spec
        val effMode = resolveEffectiveWorkMode(shop, workModeOverride)
        if (effMode == PrinterWorkMode.LABEL_TSPL) {
            return if (spec.isLabelPrinter) spec.suggestedLabelSize else BarcodeLabelSize.LABEL_40x30
        }
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        return if (effMm >= 80) BarcodeLabelSize.ROLL_80_2UP else BarcodeLabelSize.ROLL_58
    }

    /** Builds the TSPL2 continuous-media header (GAP 0 mm, 0 mm disables gap sensor completely!). */
    fun buildTsplContinuousHeader(widthMm: Int, heightMm: Int): String = buildString {
        append("SIZE $widthMm mm, $heightMm mm\r\n")
        append("GAP 0 mm, 0 mm\r\n")
        append("OFFSET 0 mm\r\n")
        append("DIRECTION 1,0\r\n")
        append("REFERENCE 0,0\r\n")
        append("CLS\r\n")
    }

    /** Builds a safe command payload to sync/clear printer state when toggling 1-button mode. */
    fun buildModeSyncPayload(mode: PrinterWorkMode, paperWidthMm: Int): ByteArray =
        if (mode == PrinterWorkMode.LABEL_TSPL) {
            val wMm = if (paperWidthMm >= 80) 76 else 52
            buildTsplContinuousHeader(wMm, 40).toByteArray(Charsets.US_ASCII)
        } else {
            byteArrayOf(0x1B, 0x40) // ESC @ initialize & clear buffer
        }

    /** Stops endless blank paper feed on TSPL printers loaded with continuous receipt paper (sets GAP 0). */
    fun buildStopFeedContinuousPayload(paperWidthMm: Int): ByteArray {
        val wMm = if (paperWidthMm >= 80) 76 else 52
        return buildTsplContinuousHeader(wMm, 40).toByteArray(Charsets.US_ASCII)
    }

    /** Official TSPL2 gap-sensor calibration command for die-cut sticker rolls. */
    fun buildCalibrateGapPayload(): ByteArray = "GAPDETECT\r\n".toByteArray(Charsets.US_ASCII)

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
        val effMode = resolveEffectiveWorkMode(shop)
        // In TSPL Label Mode, send a silent CLS (never ESC/POS probe bytes that can trigger paper feed!)
        if (effMode == PrinterWorkMode.LABEL_TSPL) {
            return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, "CLS\r\n".toByteArray(Charsets.US_ASCII))
                .map {
                    val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType, cachedProbeResponse)
                    _detectedSpec.value = spec
                    spec
                }
        }
        val res = sendBytesWithOptionalProbe(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort)
        return res.map { probe ->
            if (probe.isNotBlank()) cachedProbeResponse = probe
            val spec = detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType, probe.ifBlank { cachedProbeResponse })
            _detectedSpec.value = spec
            spec
        }
    }

    suspend fun syncPrinterForMode(context: Context, shop: ShopEntity, mode: PrinterWorkMode): Result<Unit> {
        val effMode = resolveEffectiveWorkMode(shop, mode)
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        return sendBytes(
            context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort,
            buildModeSyncPayload(effMode, effMm)
        )
    }

    suspend fun fixEndlessFeedContinuousPaper(context: Context, shop: ShopEntity): Result<Unit> {
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        return sendBytes(
            context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort,
            buildStopFeedContinuousPayload(effMm)
        )
    }

    suspend fun calibrateLabelGapSensor(context: Context, shop: ShopEntity): Result<Unit> =
        sendBytes(
            context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort,
            buildCalibrateGapPayload()
        )

    suspend fun printBitmap(context: Context, shop: ShopEntity, bmp: Bitmap): Result<Unit> {
        val effMode = resolveEffectiveWorkMode(shop)
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        val payload = if (effMode == PrinterWorkMode.LABEL_TSPL) {
            bitmapToTsplContinuousReceipt(bmp, effMm)
        } else {
            bitmapToEscPos(bmp, feedLines = 4, cutPaper = true)
        }
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, payload)
    }

    suspend fun printReceipt(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> {
        val bytes = buildReceiptRasterBytes(shop, sale, items)
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bytes)
    }

    /** Resolves exact physical mm & printer dot dimensions for any preset or CUSTOM W×H mm size. */
    fun resolveEffectiveLabelDimensions(
        shop: ShopEntity,
        config: BarcodeLabelConfig,
        workModeOverride: PrinterWorkMode = _workMode.value
    ): com.lankapos.app.core.ResolvedLabelDimensions {
        val sz = resolveEffectiveLabelSize(shop, config.size, workModeOverride)
        if (sz == BarcodeLabelSize.CUSTOM) {
            val wMm = config.safeCustomWidthMm
            val hMm = config.safeCustomHeightMm
            return com.lankapos.app.core.ResolvedLabelDimensions(
                size = sz,
                widthMm = wMm,
                heightMm = hMm,
                dotWidthPx = (wMm * 8).coerceIn(160, 640),
                dotHeightPx = (hMm * 8).coerceIn(96, 480),
                isGapLabel = true,
                isTwoUp = false,
                displayLabel = "${wMm}×${hMm} mm"
            )
        }
        return com.lankapos.app.core.ResolvedLabelDimensions(
            size = sz,
            widthMm = sz.widthMm,
            heightMm = sz.heightMm,
            dotWidthPx = sz.dotWidthPx,
            dotHeightPx = sz.dotHeightPx,
            isGapLabel = sz.isGapLabel,
            isTwoUp = sz.isTwoUp,
            displayLabel = sz.label
        )
    }

    /**
     * Prints 1..N barcode stickers for one or many products, auto-sizing to the connected printer
     * or the shop's saved label preset (including 25×15, 30×15, 30×20, ..., 70×40, and Custom W×H mm).
     */
    suspend fun printBarcodeLabels(
        context: Context,
        shop: ShopEntity,
        jobs: List<BarcodePrintJobItem>,
        config: BarcodeLabelConfig = BarcodeLabelConfig()
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanJobs = jobs.filter { it.copies > 0 }.map { it.copy(copies = it.copies.coerceAtMost(500)) }
        if (cleanJobs.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Select at least 1 label to print."))
        val dims = resolveEffectiveLabelDimensions(shop, config)
        val totalLabels = cleanJobs.sumOf { it.copies }
        val payload = buildBarcodeBatchBytes(shop, cleanJobs, config, dims.size)
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, payload)
            .map { totalLabels }
    }

    suspend fun printTestBarcodeLabel(
        context: Context,
        shop: ShopEntity,
        config: BarcodeLabelConfig = BarcodeLabelConfig()
    ): Result<com.lankapos.app.core.ResolvedLabelDimensions> {
        val dims = resolveEffectiveLabelDimensions(shop, config)
        val dummyProduct = com.lankapos.app.data.local.ProductEntity(
            id = "test_barcode",
            shopId = shop.id,
            name = "BILLQIVA Sample Item",
            barcode = "2001234567893",
            unit = "pcs",
            sellingPriceCents = 45000L
        )
        val job = BarcodePrintJobItem(dummyProduct, dummyProduct.barcode, copies = if (dims.isTwoUp) 2 else 1)
        return printBarcodeLabels(context, shop, listOf(job), config).map { dims }
    }

    /**
     * Prints 1..N standard-sized Employee Attendance QR ID cards on a connected thermal printer.
     */
    suspend fun printEmployeeQrCards(
        context: Context,
        shop: ShopEntity,
        employees: List<com.lankapos.app.data.local.TuitionStudentEntity>,
        departments: List<com.lankapos.app.data.local.TuitionClassEntity>
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (employees.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least 1 employee to print QR codes."))
        }
        val deptMap = departments.associateBy { it.id }
        val effMode = resolveEffectiveWorkMode(shop)
        val widthPx = if (shop.paperWidthMm >= 76) 576 else 384
        val out = ByteArrayOutputStream()
        val useTspl = (effMode == PrinterWorkMode.LABEL_TSPL)
        if (!useTspl) {
            out.write(byteArrayOf(0x1B, 0x40)) // ESC @ init
        }
        employees.forEachIndexed { idx, emp ->
            val deptName = com.lankapos.app.core.TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                .mapNotNull { deptMap[it]?.name }.joinToString(", ")
            val bmp = BarcodeUtils.generateEmployeeQrCardBitmap(
                companyName = shop.name,
                employeeName = emp.name,
                empCode = emp.studentCode,
                department = deptName,
                designation = emp.grade,
                widthPx = widthPx,
                heightPx = if (widthPx >= 500) 560 else 430
            )
            try {
                if (useTspl) {
                    out.write(
                        bitmapToTsplContinuousReceipt(
                            bmp = bmp,
                            paperWidthMm = if (widthPx >= 500) 80 else 58,
                            tailMarginMm = if (idx == employees.lastIndex) 10 else 0
                        )
                    )
                } else {
                    out.write(bitmapToEscPosRasterOnly(bmp))
                    out.write(byteArrayOf(0x1B, 0x64, if (idx == employees.lastIndex) 0x04 else 0x02))
                }
            } finally {
                bmp.recycle()
            }
        }
        if (!useTspl) {
            out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // Partial cut
        }
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, out.toByteArray())
            .map { employees.size }
    }

    /** Builds raw printer bytes (TSPL2 or ESC/POS 58mm/80mm) for a multi-copy barcode batch, respecting active workMode & exact sticker size. */
    fun buildBarcodeBatchBytes(
        shop: ShopEntity,
        jobs: List<BarcodePrintJobItem>,
        config: BarcodeLabelConfig,
        effectiveSize: BarcodeLabelSize,
        workModeOverride: PrinterWorkMode = _workMode.value
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val cur = shop.currency
        val effMode = resolveEffectiveWorkMode(shop, workModeOverride)
        val dims = resolveEffectiveLabelDimensions(shop, config.copy(size = effectiveSize), workModeOverride)

        fun formatLabelPrice(job: BarcodePrintJobItem): String {
            if (!config.showPrice) return ""
            val base = Money.format(job.product.sellingPriceCents, cur)
            return if (config.showUnit && job.product.unit.isNotBlank()) "$base / ${job.product.unit}" else base
        }

        // 1. TSPL Label Mode + Die-Cut Gap Sticker Roll -> native TSPL2 gap-aligned labels at exact W×H mm!
        if (effMode == PrinterWorkMode.LABEL_TSPL && dims.isGapLabel) {
            for (job in jobs) {
                val bmp = BarcodeUtils.generateLabelBitmap(
                    shopName = shop.name,
                    productName = job.product.name,
                    priceText = formatLabelPrice(job),
                    barcodeValue = job.barcodeValue,
                    widthPx = dims.dotWidthPx,
                    heightPx = dims.dotHeightPx,
                    config = config
                )
                out.write(buildTsplLabelBytes(bmp, dims.widthMm, dims.heightMm, job.copies))
                bmp.recycle()
            }
            return out.toByteArray()
        }

        // Helper to emit a roll strip bitmap in either TSPL Continuous (GAP 0) or ESC/POS Raster
        val useTsplContinuous = (effMode == PrinterWorkMode.LABEL_TSPL)
        if (!useTsplContinuous) {
            out.write(byteArrayOf(0x1B, 0x40)) // ESC @ Init printer once
        }

        fun emitStripBitmap(strip: Bitmap, isFinal: Boolean = false) {
            if (useTsplContinuous) {
                val stripWidthMm = if (strip.width >= 576) 80 else 58
                out.write(bitmapToTsplContinuousReceipt(strip, stripWidthMm, tailMarginMm = if (isFinal) 10 else 0))
            } else {
                out.write(bitmapToEscPosRasterOnly(strip))
            }
        }

        if (dims.isTwoUp) {
            val singleW = 280
            val singleH = 216
            val pendingQueue = ArrayDeque<Pair<BarcodePrintJobItem, Int>>()
            jobs.forEach { pendingQueue.addLast(it to it.copies) }

            val cutStrip = makeCutGuideBitmap(576)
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

            val rows = mutableListOf<Bitmap>()
            while (pendingQueue.isNotEmpty()) {
                val leftJob = popNext() ?: break
                val rightJob = popNext()
                rows.add(
                    BarcodeUtils.composeTwoUpRowBitmap(
                        left = getBmp(leftJob),
                        right = rightJob?.let { getBmp(it) },
                        totalWidthPx = 576
                    )
                )
            }
            rows.forEachIndexed { idx, rowBmp ->
                if (idx > 0) emitStripBitmap(cutStrip, isFinal = false)
                emitStripBitmap(rowBmp, isFinal = (idx == rows.lastIndex))
                rowBmp.recycle()
            }
            cutStrip.recycle()
            cachedBitmaps.values.forEach { it.recycle() }
        } else {
            val w = if (dims.isGapLabel) dims.dotWidthPx.coerceIn(160, 576) else 384
            val h = if (dims.isGapLabel) dims.dotHeightPx.coerceIn(96, 480) else 224
            val cutStrip = makeCutGuideBitmap(w)

            val totalCopies = jobs.sumOf { it.copies }
            var printed = 0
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
                repeat(job.copies) {
                    if (printed > 0) emitStripBitmap(cutStrip, isFinal = false)
                    printed++
                    emitStripBitmap(bmp, isFinal = (printed == totalCopies))
                }
                bmp.recycle()
            }
            cutStrip.recycle()
        }

        if (!useTsplContinuous) {
            out.write(byteArrayOf(0x1B, 0x64, 0x03)) // Feed 3 lines cleanly past tear bar
            out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // Partial cut (ignored if printer has no cutter)
        }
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
            append("OFFSET 0 mm\r\n")
            append("DIRECTION 1,0\r\n")
            append("REFERENCE 0,0\r\n")
            append("CLS\r\n")
            append("BITMAP 0,0,$rowBytes,$h,0,")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        writeTsplBitmapRows(out, bmp, startY = 0, height = h)
        out.write("\r\nPRINT ${copies.coerceIn(1, 500)},1\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    /**
     * Auto-balanced layout parameters computed dynamically from paper width, font scale,
     * logo presence/size, shop name length, and header density so every customization
     * produces a visually balanced, symmetric thermal receipt.
     */
    data class ReceiptLayoutSpec(
        val widthPx: Int,
        val sidePadPx: Int,
        val topMarginPx: Int,
        val bottomPadPx: Int,
        val baseFontPx: Float,
        val titleFontPx: Float,
        val headerLineGapPx: Int,
        val sectionGapPx: Int,
        val itemGapPx: Int,
        val ruleHeightPx: Int,
        val logoMaxWidthPx: Int,
        val logoMaxHeightPx: Int,
        val logoBottomGapPx: Int
    ) {
        val innerWidthPx: Int get() = (widthPx - sidePadPx * 2).coerceAtLeast(120)
    }

    /**
     * Pure JVM-testable auto-balance engine for 58mm & 80mm thermal receipts.
     * - Drops header cleanly down (~6–8mm) below the serrated tear-off edge so top & bottom look balanced.
     * - Adapts spacing & logo box automatically when logo, address, phone, BRN/TIN, alignment, or font size changes.
     * - Scales long shop titles gently so they wrap neatly without crowding.
     */
    fun computeBalancedReceiptLayout(
        paperWidthMm: Int,
        fontSizeMode: String,
        hasLogo: Boolean,
        logoSize: String,
        headerDetailCount: Int,
        shopNameLength: Int
    ): ReceiptLayoutSpec {
        val wide = paperWidthMm >= 80
        val w = if (wide) 576 else 384
        val sidePad = if (wide) 18 else 12
        val innerW = w - sidePad * 2

        val baseFont = when (fontSizeMode.uppercase()) {
            "COMPACT" -> if (wide) 20f else 17f
            "LARGE" -> if (wide) 26.5f else 21.5f
            else -> if (wide) 23f else 19.5f
        }

        // Auto-fit long shop names so header stays crisp and balanced
        val titleBonus = when {
            wide && shopNameLength > 28 -> 3.5f
            wide && shopNameLength > 20 -> 5f
            !wide && shopNameLength > 20 -> 3f
            !wide && shopNameLength > 15 -> 4.5f
            else -> 6.5f
        }
        val titleFont = baseFont + titleBonus

        // Top clearance below tear-off teeth (8 dots = 1 mm at 203 DPI):
        // Minimal header gets slightly deeper drop (~8mm) so it looks optically balanced against bottom tear margin;
        // when a logo is present, ~6mm top drop + logo height anchors the top naturally.
        val topMargin = when {
            hasLogo -> if (wide) 48 else 40
            headerDetailCount == 0 -> if (wide) 64 else 52
            else -> if (wide) 56 else 46
        }

        val bottomPad = if (wide) 28 else 22

        val headerLineGap = when {
            fontSizeMode.equals("COMPACT", true) -> 2
            headerDetailCount >= 3 -> 3
            else -> 5
        }
        val sectionGap = when (fontSizeMode.uppercase()) {
            "COMPACT" -> 4
            "LARGE" -> 10
            else -> 7
        }
        val itemGap = when (fontSizeMode.uppercase()) {
            "COMPACT" -> 4
            "LARGE" -> 9
            else -> 6
        }
        val ruleHeight = when (fontSizeMode.uppercase()) {
            "COMPACT" -> 14
            "LARGE" -> 20
            else -> 16
        }

        // Aspect-ratio-safe bounding box for shop logo (never exceeds 68% of printable inner width)
        val maxLogoWCap = (innerW * 0.68f).toInt()
        val (rawLogoW, rawLogoH) = when (logoSize.uppercase()) {
            "SMALL" -> if (wide) 190 to 78 else 140 to 60
            "LARGE" -> if (wide) 356 to 162 else 252 to 120
            else -> if (wide) 276 to 120 else 196 to 92
        }
        val fontFactor = when (fontSizeMode.uppercase()) {
            "COMPACT" -> 0.90f
            "LARGE" -> 1.06f
            else -> 1.0f
        }
        val logoMaxW = (rawLogoW * fontFactor).toInt().coerceIn(80, maxLogoWCap)
        val logoMaxH = (rawLogoH * fontFactor).toInt().coerceIn(52, if (wide) 172 else 128)
        val logoBottomGap = if (wide) 14 else 10

        return ReceiptLayoutSpec(
            widthPx = w,
            sidePadPx = sidePad,
            topMarginPx = topMargin,
            bottomPadPx = bottomPad,
            baseFontPx = baseFont,
            titleFontPx = titleFont,
            headerLineGapPx = headerLineGap,
            sectionGapPx = sectionGap,
            itemGapPx = itemGap,
            ruleHeightPx = ruleHeight,
            logoMaxWidthPx = logoMaxW,
            logoMaxHeightPx = logoMaxH,
            logoBottomGapPx = logoBottomGap
        )
    }

    /**
     * Trims empty transparent/white borders from an uploaded logo, composites cleanly over pure white,
     * and scales strictly preserving aspect ratio inside (maxW x maxH) so logos never stretch or shift off-center.
     */
    private fun prepareBalancedLogoBitmap(raw: Bitmap, maxW: Int, maxH: Int): Bitmap {
        val rw = raw.width
        val rh = raw.height
        if (rw <= 0 || rh <= 0) return raw

        val pixels = IntArray(rw * rh)
        raw.getPixels(pixels, 0, rw, 0, 0, rw, rh)
        var minX = rw
        var minY = rh
        var maxX = -1
        var maxY = -1
        for (py in 0 until rh) {
            val rowOff = py * rw
            for (px in 0 until rw) {
                val c = pixels[rowOff + px]
                val a = Color.alpha(c)
                if (a > 24) {
                    val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                    if (lum < 245) {
                        if (px < minX) minX = px
                        if (px > maxX) maxX = px
                        if (py < minY) minY = py
                        if (py > maxY) maxY = py
                    }
                }
            }
        }
        val cropRect = if (maxX > minX && maxY > minY) {
            Rect(minX, minY, maxX + 1, maxY + 1)
        } else {
            Rect(0, 0, rw, rh)
        }
        val cw = cropRect.width().coerceAtLeast(1)
        val ch = cropRect.height().coerceAtLeast(1)
        val scale = minOf(maxW.toFloat() / cw.toFloat(), maxH.toFloat() / ch.toFloat())
        val targetW = (cw * scale).toInt().coerceIn(24, maxW)
        val targetH = (ch * scale).toInt().coerceIn(24, maxH)

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(raw, cropRect, Rect(0, 0, targetW, targetH), paint)
        return out
    }

    /**
     * Converts a receipt or continuous roll Bitmap into TSPL2 continuous-media commands (GAP 0 mm, 0 mm).
     * This lets Xprinter XP-365B and other TSPL label printers print bills cleanly on continuous receipt
     * paper WITHOUT endless blank paper feeding! Automatically slices tall bills into 130mm frames to stay
     * safely within 4MB printer RAM.
     */
    private fun findSafeBlankSplitY(bmp: Bitmap, startY: Int, maxChunkH: Int): Int {
        val totalH = bmp.height
        val rawEnd = minOf(startY + maxChunkH, totalH)
        if (rawEnd >= totalH) return rawEnd - startY
        val w = bmp.width
        val rowPixels = IntArray(w)
        val searchFloor = maxOf(startY + (maxChunkH / 2), rawEnd - 220)
        for (py in rawEnd downTo searchFloor) {
            if (py >= totalH) continue
            bmp.getPixels(rowPixels, 0, w, 0, py, w, 1)
            var isBlank = true
            for (px in 0 until w) {
                val c = rowPixels[px]
                val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                if (lum < 210) {
                    isBlank = false
                    break
                }
            }
            if (isBlank) return (py - startY).coerceAtLeast(1)
        }
        return rawEnd - startY
    }

    fun bitmapToTsplContinuousReceipt(bmp: Bitmap, paperWidthMm: Int, tailMarginMm: Int = 18): ByteArray {
        val w = bmp.width
        val totalH = bmp.height
        if (w <= 0 || totalH <= 0) return ByteArray(0)
        val rowBytes = (w + 7) / 8
        val widthMm = if (paperWidthMm >= 80 || w >= 576) 76 else 52
        // 576 dots (72mm) fills the full printable width of 76/80mm printheads symmetrically —
        // keep xOffset = 0 so left & right paper margins stay 100% balanced!
        val xOffset = 0

        val out = ByteArrayOutputStream()
        var y = 0
        while (y < totalH) {
            val chunkH = findSafeBlankSplitY(bmp, y, MAX_TSPL_CHUNK_DOTS)
            val isLast = (y + chunkH >= totalH)
            val heightMm = ((chunkH + 7) / 8).coerceAtLeast(4) + (if (isLast) tailMarginMm.coerceAtLeast(0) else 0)
            val header = buildString {
                append(buildTsplContinuousHeader(widthMm, heightMm))
                append("BITMAP $xOffset,0,$rowBytes,$chunkH,0,")
            }
            out.write(header.toByteArray(Charsets.US_ASCII))
            writeTsplBitmapRows(out, bmp, startY = y, height = chunkH)
            out.write("\r\nPRINT 1,1\r\n".toByteArray(Charsets.US_ASCII))
            y += chunkH
        }
        return out.toByteArray()
    }

    private fun writeTsplBitmapRows(out: ByteArrayOutputStream, bmp: Bitmap, startY: Int, height: Int) {
        val w = bmp.width
        val rowBytes = (w + 7) / 8
        val rowPixels = IntArray(w)
        for (dy in 0 until height) {
            bmp.getPixels(rowPixels, 0, w, 0, startY + dy, w, 1)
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
    }

    private fun makeCutGuideBitmap(widthPx: Int): Bitmap {
        val b = Bitmap.createBitmap(widthPx, 20, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val p = Paint().apply {
            color = Color.BLACK
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        c.drawLine(8f, 10f, (widthPx - 8).toFloat(), 10f, p)
        return b
    }

    suspend fun printTestPage(context: Context, shop: ShopEntity): Result<Unit> {
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        val effMode = resolveEffectiveWorkMode(shop)
        val modeTag = if (effMode == PrinterWorkMode.LABEL_TSPL) "TSPL Label (GAP 0)" else "ESC/POS Receipt"
        val testSale = SaleEntity(
            id = "test", shopId = shop.id, invoiceNumber = "${shop.invoicePrefix.ifBlank { "INV" }}-TEST-001",
            customerName = "$modeTag • ${effMm}mm", cashierName = "Admin",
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

    suspend fun kickCashDrawer(context: Context, shop: ShopEntity): Result<Unit> {
        val effMode = resolveEffectiveWorkMode(shop)
        val cmd = if (effMode == PrinterWorkMode.LABEL_TSPL) {
            "CASHDRAWER 0,100,100\r\n".toByteArray(Charsets.US_ASCII)
        } else {
            byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte())
        }
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, cmd)
    }

    fun buildReceiptRasterBytes(
        shop: ShopEntity,
        sale: SaleEntity,
        items: List<SaleItemEntity>,
        workModeOverride: PrinterWorkMode = _workMode.value
    ): ByteArray {
        val effMm = resolveEffectiveReceiptWidthMm(shop)
        val effMode = resolveEffectiveWorkMode(shop, workModeOverride)
        val rawLogo = if (shop.showLogo && shop.logoPath.isNotBlank()) {
            MediaStoreHelper.loadBitmapUncached(shop.logoPath)
        } else null
        val reg = buildList {
            if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
            if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
        }.joinToString("  •  ")
        val headerDetailCount = listOf(
            shop.headerNote.isNotBlank(),
            shop.showAddress && shop.address.isNotBlank(),
            shop.showPhone && shop.phone.isNotBlank(),
            reg.isNotBlank()
        ).count { it }

        val shopTitle = shop.name.ifBlank { "BILLQIVA" }
        val spec = computeBalancedReceiptLayout(
            paperWidthMm = effMm,
            fontSizeMode = shop.receiptFontSize,
            hasLogo = rawLogo != null,
            logoSize = shop.logoSize,
            headerDetailCount = headerDetailCount,
            shopNameLength = shopTitle.length
        )
        val w = spec.widthPx
        val pad = spec.sidePadPx
        val innerW = spec.innerWidthPx
        val baseSize = spec.baseFontPx
        val wide = effMm >= 80
        val align = if (shop.headerAlign == "LEFT") Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER
        val cur = shop.currency

        // Crisp column x-positions for LN | ITEM | QTY | PRICE | AMOUNT table
        val colLnX = pad.toFloat()
        val colItemX = (pad + (innerW * 0.095f)).toFloat()
        val colQtyRightX = (pad + (innerW * 0.55f)).toFloat()
        val colPriceRightX = (pad + (innerW * 0.77f)).toFloat()
        val colAmountRightX = (w - pad).toFloat()

        val blocks = mutableListOf<Bitmap>()
        fun addSpacer(heightPx: Int) {
            if (heightPx <= 0) return
            val b = Bitmap.createBitmap(w, heightPx, Bitmap.Config.ARGB_8888)
            Canvas(b).drawColor(Color.WHITE)
            blocks.add(b)
        }
        fun addTextBlock(
            txt: String,
            size: Float,
            bold: Boolean = false,
            alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
            extraBottomPx: Int = 4
        ) {
            if (txt.isBlank()) return
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val layout = StaticLayout.Builder.obtain(txt, 0, txt.length, tp, innerW).setAlignment(alignment).setLineSpacing(3.0f, 1f).build()
            val b = Bitmap.createBitmap(w, layout.height + 2 + extraBottomPx.coerceAtLeast(0), Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE); c.translate(pad.toFloat(), 2f); layout.draw(c)
            blocks.add(b)
        }
        fun addRow(left: String, right: String, size: Float, bold: Boolean = false, extraBottomPx: Int = 4) {
            val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val rp = TextPaint(lp).apply { textAlign = Paint.Align.RIGHT }
            val rightW = rp.measureText(right).toInt()
            val leftMaxW = (innerW - rightW - 12).coerceAtLeast((innerW * 0.42f).toInt())
            val safeLeft = left.ifBlank { " " }
            val leftLayout = StaticLayout.Builder.obtain(safeLeft, 0, safeLeft.length, lp, leftMaxW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2.5f, 1f)
                .build()
            val rowH = maxOf(leftLayout.height + 2, (size * 1.38f).toInt()) + extraBottomPx.coerceAtLeast(0)
            val b = Bitmap.createBitmap(w, rowH, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            c.save(); c.translate(pad.toFloat(), 2f); leftLayout.draw(c); c.restore()
            c.drawText(right, (w - pad).toFloat(), size + 2f, rp)
            blocks.add(b)
        }
        fun addMetaPair(leftText: String, rightText: String, size: Float, boldRight: Boolean = false) {
            if (leftText.isBlank() && rightText.isBlank()) return
            val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val rp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = size
                typeface = Typeface.create(Typeface.SANS_SERIF, if (boldRight) Typeface.BOLD else Typeface.NORMAL)
            }
            val midX = pad + (innerW * 0.50f)
            val colW = (innerW * 0.48f).toInt().coerceAtLeast(80)
            val lLayout = StaticLayout.Builder.obtain(leftText.ifBlank { " " }, 0, leftText.ifBlank { " " }.length, lp, colW).build()
            val rLayout = StaticLayout.Builder.obtain(rightText.ifBlank { " " }, 0, rightText.ifBlank { " " }.length, rp, colW).build()
            val rowH = maxOf(lLayout.height, rLayout.height) + 4
            val b = Bitmap.createBitmap(w, rowH, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            c.save(); c.translate(pad.toFloat(), 1f); lLayout.draw(c); c.restore()
            if (rightText.isNotBlank()) {
                c.save(); c.translate(midX + 4f, 1f); rLayout.draw(c); c.restore()
            }
            blocks.add(b)
        }
        fun addTableHeader() {
            val hSize = (baseSize - 2f).coerceAtLeast(14f)
            val tpL = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = hSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val tpR = TextPaint(tpL).apply { textAlign = Paint.Align.RIGHT }
            val rowH = (hSize * 1.45f).toInt()
            val b = Bitmap.createBitmap(w, rowH, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            val baseline = hSize + 2f
            c.drawText("LN", colLnX, baseline, tpL)
            c.drawText("ITEM", colItemX, baseline, tpL)
            c.drawText("QTY", colQtyRightX, baseline, tpR)
            c.drawText("PRICE", colPriceRightX, baseline, tpR)
            c.drawText("AMOUNT", colAmountRightX, baseline, tpR)
            blocks.add(b)
        }
        fun addTableItem(index1Based: Int, it: SaleItemEntity, isLast: Boolean) {
            val nameSize = (baseSize - 0.5f).coerceAtLeast(15f)
            val numSize = (baseSize - 1.5f).coerceAtLeast(14f)
            val tpName = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = nameSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val tpNum = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = numSize
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val tpNumR = TextPaint(tpNum).apply { textAlign = Paint.Align.RIGHT }
            val tpAmtR = TextPaint(tpNum).apply {
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }

            // Line 1: "1)  ITEM NAME" (full width under ITEM column so long names wrap cleanly!)
            val itemMaxW = (colAmountRightX - colItemX).toInt().coerceAtLeast(120)
            val safeName = it.name.ifBlank { "Item" }
            val nameLayout = StaticLayout.Builder.obtain(safeName, 0, safeName.length, tpName, itemMaxW)
                .setLineSpacing(2.0f, 1f)
                .build()
            val line1H = nameLayout.height + 2
            val line2H = (numSize * 1.38f).toInt()
            val gapAfter = if (isLast) 4 else (spec.itemGapPx - 1).coerceAtLeast(3)
            val totalRowH = line1H + line2H + gapAfter

            val b = Bitmap.createBitmap(w, totalRowH, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            // Draw line number "1)" at left
            c.drawText("$index1Based)", colLnX, nameSize + 1f, tpName)
            // Draw wrapped item name
            c.save(); c.translate(colItemX, 1f); nameLayout.draw(c); c.restore()

            // Line 2: optional code/unit under ITEM + QTY + PRICE + AMOUNT aligned to table headers
            val base2 = line1H + numSize + 1f
            val subTag = when {
                it.barcode.isNotBlank() && it.barcode.length <= 14 -> it.barcode
                it.unit.isNotBlank() && !it.unit.equals("pcs", ignoreCase = true) -> it.unit
                else -> ""
            }
            if (subTag.isNotBlank()) {
                c.drawText(subTag, colItemX, base2, tpNum)
            }
            val qtyStr = Money.formatQty(it.qty)
            c.drawText(qtyStr, colQtyRightX, base2, tpNumR)
            val hasPrice = it.totalCents > 0L || it.unitPriceCents > 0L
            if (hasPrice) {
                c.drawText(Money.formatPlain(it.unitPriceCents), colPriceRightX, base2, tpNumR)
                c.drawText(Money.formatPlain(it.totalCents), colAmountRightX, base2, tpAmtR)
            } else {
                c.drawText(it.unit.ifBlank { "pcs" }, colAmountRightX, base2, tpNumR)
            }
            blocks.add(b)
            if (shop.showDiscounts && it.discountCents > 0L) {
                addTextBlock("    Disc: -${Money.formatPlain(it.discountCents)}", numSize - 1.5f, extraBottomPx = 2)
            }
        }
        fun addRule(solid: Boolean = false) {
            val rh = (spec.ruleHeightPx - 3).coerceAtLeast(10)
            val b = Bitmap.createBitmap(w, rh, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            val p = Paint().apply {
                color = Color.BLACK
                strokeWidth = if (solid) 2.5f else 1.8f
                if (!solid) pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
            }
            val midY = rh / 2f
            c.drawLine(pad.toFloat(), midY, (w - pad).toFloat(), midY, p)
            blocks.add(b)
        }

        // 1. Clean Top Header: Logo + Shop Name + Tagline + Address + Tel (matching reference invoice!)
        if (rawLogo != null) {
            val fitted = prepareBalancedLogoBitmap(rawLogo, spec.logoMaxWidthPx, spec.logoMaxHeightPx)
            if (fitted !== rawLogo) rawLogo.recycle()
            val b = Bitmap.createBitmap(w, fitted.height + (spec.logoBottomGapPx - 2).coerceAtLeast(6), Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            val left = if (shop.headerAlign == "LEFT") pad else (w - fitted.width) / 2
            c.drawBitmap(fitted, left.toFloat(), 0f, null)
            fitted.recycle()
            blocks.add(b)
        }

        addTextBlock(shopTitle, spec.titleFontPx, bold = true, alignment = align, extraBottomPx = if (headerDetailCount == 0) spec.sectionGapPx else spec.headerLineGapPx)
        if (shop.headerNote.isNotBlank()) addTextBlock(shop.headerNote, baseSize - 2f, alignment = align, extraBottomPx = spec.headerLineGapPx)
        if (shop.showAddress && shop.address.isNotBlank()) addTextBlock(shop.address, baseSize - 2f, alignment = align, extraBottomPx = spec.headerLineGapPx)
        if (shop.showPhone && shop.phone.isNotBlank()) addTextBlock("Tel: ${shop.phone}", baseSize - 2f, alignment = align, extraBottomPx = spec.headerLineGapPx)
        if (reg.isNotBlank()) addTextBlock(reg, baseSize - 3f, alignment = align, extraBottomPx = spec.headerLineGapPx)

        // 2. Clean 2-Column Metadata Grid (DATE/TIME/CUS on left, INV/USER/PAY on right — compact & clear!)
        addSpacer(4)
        addRule(solid = true)
        val metaSize = (baseSize - if (wide) 2.5f else 3.0f).coerceAtLeast(13.5f)
        val dateTimeParts = Money.formatDateTime(sale.createdAt, shop.timeZone).split(" ", limit = 2)
        val dateOnly = dateTimeParts.getOrElse(0) { "" }
        val timeOnly = dateTimeParts.getOrElse(1) { "" }
        addMetaPair(
            leftText = if (shop.showDateTime) "DATE: $dateOnly" else "",
            rightText = "INV : ${sale.invoiceNumber}",
            size = metaSize,
            boldRight = true
        )
        addMetaPair(
            leftText = if (shop.showDateTime && timeOnly.isNotBlank()) "TIME: $timeOnly" else "",
            rightText = if (shop.showCashier && sale.cashierName.isNotBlank()) "USER: ${sale.cashierName}" else "",
            size = metaSize
        )
        val cusStr = if (shop.showCustomer && sale.customerName.isNotBlank()) "CUS : ${sale.customerName}" else ""
        val payStr = "PAY : ${sale.paymentMethod}"
        addMetaPair(leftText = cusStr, rightText = payStr, size = metaSize)
        if (sale.exchangeRefInvoiceNumber.isNotBlank()) {
            addTextBlock("REF : ${sale.exchangeRefInvoiceNumber}", metaSize, extraBottomPx = 2)
        }

        // 3. Solid-Bordered LN | ITEM | QTY | PRICE | AMOUNT Table
        addRule(solid = true)
        addTableHeader()
        addRule(solid = true)

        val effectiveItems = if (items.isNotEmpty()) {
            items
        } else {
            com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
                saleId = sale.id,
                shopId = sale.shopId,
                notes = sale.notes,
                expectedSubtotalCents = sale.subtotalCents
            )
        }
        effectiveItems.forEachIndexed { idx, it ->
            addTableItem(index1Based = idx + 1, it = it, isLast = (idx == effectiveItems.lastIndex))
        }

        // 4. Totals, Payment Breakdown & Footer (clear of tear bar!)
        addRule(solid = true)
        addRow("Subtotal", Money.format(sale.subtotalCents, cur), baseSize, extraBottomPx = 3)
        val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
        if (shop.showDiscounts && totalDisc > 0L) addRow("Discount", "-${Money.format(totalDisc, cur)}", baseSize, extraBottomPx = 3)
        if (sale.taxCents > 0L) addRow("Tax (${shop.taxRate}%)", Money.format(sale.taxCents, cur), baseSize, extraBottomPx = 3)
        addSpacer(3)
        addRow("TOTAL", Money.format(sale.grandTotalCents, cur), baseSize + 3.5f, bold = true, extraBottomPx = 4)

        if (shop.showPaymentBreakdown) {
            addRule(solid = false)
            if (sale.cashPaidCents > 0L) addRow("Cash (${sale.paymentMethod})", Money.format(sale.cashPaidCents, cur), baseSize - 1f, extraBottomPx = 3)
            if (sale.cardPaidCents > 0L) addRow("Card", Money.format(sale.cardPaidCents, cur), baseSize - 1f, extraBottomPx = 3)
            if (sale.bankPaidCents > 0L) addRow("LankaQR / Bank", Money.format(sale.bankPaidCents, cur), baseSize - 1f, extraBottomPx = 3)
            if (sale.changeAmountCents > 0L) addRow("Change", Money.format(sale.changeAmountCents, cur), baseSize + 1f, bold = true, extraBottomPx = 3)
            if (sale.creditAmountCents > 0L) addRow("Balance Due", Money.format(sale.creditAmountCents, cur), baseSize + 1f, bold = true, extraBottomPx = 3)
        }

        addRule(solid = false)
        val totalQty = effectiveItems.sumOf { it.qty }
        if (effectiveItems.isNotEmpty()) {
            addTextBlock("Items: ${effectiveItems.size}  •  Qty: ${Money.formatQty(totalQty)}", baseSize - 2f, alignment = Layout.Alignment.ALIGN_CENTER, extraBottomPx = 4)
        }
        if (shop.showDiscounts && totalDisc > 0L) {
            addTextBlock("*** You Saved ${Money.format(totalDisc, cur)} ***", baseSize - 1f, bold = true, alignment = Layout.Alignment.ALIGN_CENTER, extraBottomPx = 4)
        }
        val footerText = when {
            shop.receiptFooter.isBlank() || shop.receiptFooter.trim() == "Thank you! Come again." ->
                "ස්තූතියි! නැවත එන්න.\nThank you! Come again."
            else -> shop.receiptFooter
        }
        addTextBlock(footerText, baseSize - 1f, alignment = Layout.Alignment.ALIGN_CENTER, extraBottomPx = 4)
        if (shop.showAppBranding) addTextBlock("Powered by BILLQIVA", baseSize - 4f, alignment = Layout.Alignment.ALIGN_CENTER, extraBottomPx = 2)

        // Compact balanced top margin so logo sits neatly right near the top edge (not pushed way down)
        val topPadPx = if (rawLogo != null) (if (wide) 18 else 14) else (if (wide) 24 else 18)
        val contentH = blocks.sumOf { it.height }
        val totalH = topPadPx + contentH + spec.bottomPadPx
        val merged = Bitmap.createBitmap(w, totalH, Bitmap.Config.ARGB_8888)
        val mc = Canvas(merged); mc.drawColor(Color.WHITE)
        var y = topPadPx.toFloat()
        blocks.forEach { blk ->
            mc.drawBitmap(blk, 0f, y, null)
            y += blk.height
            blk.recycle()
        }
        val out = if (effMode == PrinterWorkMode.LABEL_TSPL) {
            bitmapToTsplContinuousReceipt(merged, effMm, tailMarginMm = 18)
        } else {
            bitmapToEscPos(merged, feedLines = 5, cutPaper = true)
        }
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

    private fun bitmapToEscPos(bmp: Bitmap, feedLines: Int = 3, cutPaper: Boolean = true): ByteArray {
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
            // Chunked write for reliable large multi-label and TSPL receipt Bluetooth transfers
            var off = 0
            while (off < payload.size) {
                val len = minOf(2048, payload.size - off)
                s.outputStream.write(payload, off, len)
                off += len
                if (off < payload.size) Thread.sleep(12L)
            }
            s.outputStream.flush()
            Thread.sleep(if (payload.size > 32_768) 280L else 180L)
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
