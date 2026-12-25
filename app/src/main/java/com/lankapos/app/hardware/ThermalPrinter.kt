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

sealed class PrinterConnState {
    data object Disconnected : PrinterConnState()
    data class Connecting(val label: String) : PrinterConnState()
    data class Connected(val label: String, val type: String, val address: String, val verifiedAt: Long) : PrinterConnState()
    data class Error(val message: String) : PrinterConnState()
}

/**
 * Supermarket-grade ESC/POS thermal printer driver (BT Classic, BLE GATT, Wi-Fi TCP, USB OTG).
 * Respects EVERY Receipt Customizer option: logo size, alignment, tagline, font size,
 * BRN/TIN, cashier, customer, discounts, payment breakdown, Code-128 invoice barcode, footer, branding.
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

    fun disconnect() { _state.value = PrinterConnState.Disconnected }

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

    suspend fun testConnection(context: Context, shop: ShopEntity): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, byteArrayOf(0x1B, 0x40))

    suspend fun printBitmap(context: Context, shop: ShopEntity, bmp: Bitmap): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bitmapToEscPos(bmp))

    suspend fun printReceipt(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> {
        val bytes = buildReceiptRasterBytes(shop, sale, items)
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bytes)
    }

    suspend fun printTestPage(context: Context, shop: ShopEntity): Result<Unit> {
        val testSale = SaleEntity(
            id = "test", shopId = shop.id, invoiceNumber = "${shop.invoicePrefix.ifBlank { "INV" }}-TEST-001",
            customerName = "Test Customer", cashierName = "Admin",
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
        val w = if (shop.paperWidthMm >= 80) 576 else 384
        val pad = 12
        val innerW = w - pad * 2
        val baseSize = when (shop.receiptFontSize) {
            "COMPACT" -> if (w >= 576) 20f else 17f
            "LARGE" -> if (w >= 576) 27f else 23f
            else -> if (w >= 576) 23f else 20f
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
            val h = (size * 1.45f).toInt()
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            c.drawText(left.take(28), pad.toFloat(), size, lp)
            c.drawText(right, (w - pad).toFloat(), size, rp)
            blocks.add(b)
        }
        fun addRule() {
            val b = Bitmap.createBitmap(w, 12, Bitmap.Config.ARGB_8888)
            val c = Canvas(b); c.drawColor(Color.WHITE)
            val p = Paint().apply { color = Color.BLACK; strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f) }
            c.drawLine(pad.toFloat(), 6f, (w - pad).toFloat(), 6f, p)
            blocks.add(b)
        }

        // Logo
        if (shop.showLogo && shop.logoPath.isNotBlank()) {
            MediaStoreHelper.loadBitmapUncached(shop.logoPath)?.let { raw ->
                val maxH = when (shop.logoSize) { "SMALL" -> 64; "LARGE" -> 150; else -> 104 }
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
            BarcodeUtils.generateBarcodeBitmap(sale.invoiceNumber, innerW - 24, 72)?.let { bar ->
                val b = Bitmap.createBitmap(w, 86, Bitmap.Config.ARGB_8888)
                val c = Canvas(b); c.drawColor(Color.WHITE)
                c.drawBitmap(bar, (pad + 12).toFloat(), 8f, null)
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
        val out = bitmapToEscPos(merged)
        merged.recycle()
        return out
    }

    private fun bitmapToEscPos(bmp: Bitmap): ByteArray {
        val w = bmp.width; val h = bmp.height; val rowBytes = (w + 7) / 8
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1B, 0x40))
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
        out.write(byteArrayOf(0x1B, 0x64, 0x04))
        out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00))
        return out.toByteArray()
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
    private fun sendBluetoothClassic(context: Context, mac: String, payload: ByteArray): Result<Unit> = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: error("Bluetooth unavailable")
        val adapter = mgr.adapter ?: error("Bluetooth adapter not found")
        if (!adapter.isEnabled) error("Turn on Bluetooth first.")
        val device = adapter.getRemoteDevice(mac)
        adapter.cancelDiscovery()
        device.createRfcommSocketToServiceRecord(SPP_UUID).use { s ->
            s.connect(); s.outputStream.write(payload); s.outputStream.flush(); Thread.sleep(150L)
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
