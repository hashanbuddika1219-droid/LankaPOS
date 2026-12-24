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
 * Production ESC/POS thermal printer driver supporting:
 * - Bluetooth Classic (RFCOMM SPP)
 * - Bluetooth Low Energy (BLE GATT write characteristic discovery + chunking)
 * - Wi-Fi / LAN TCP raw socket (port 9100 default)
 * - USB OTG bulk OUT endpoint
 * - 58mm (384px) & 80mm (576px) raster bitmap rendering for crisp Sinhala/Tamil/English receipts + Logo!
 * NEVER reports Connected unless the actual socket/GATT/USB handshake succeeded.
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

    fun disconnect() {
        _state.value = PrinterConnState.Disconnected
    }

    @SuppressLint("MissingPermission")
    fun listPairedBluetooth(context: Context): List<DiscoveredPrinter> {
        return try {
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return emptyList()
            mgr.adapter?.bondedDevices?.map {
                DiscoveredPrinter(it.name ?: "BT Printer", it.address)
            }?.sortedBy { it.name.lowercase() } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun listUsbPrinters(context: Context): List<DiscoveredPrinter> {
        return try {
            val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
            mgr.deviceList.values.map { dev ->
                DiscoveredPrinter(dev.productName ?: "USB Printer (${dev.vendorId}:${dev.productId})", dev.deviceName)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun requestUsbPermission(context: Context, deviceName: String) {
        val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val dev = mgr.deviceList[deviceName] ?: return
        if (!mgr.hasPermission(dev)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERM), flags)
            mgr.requestPermission(dev, pi)
        }
    }

    suspend fun testConnection(context: Context, shop: ShopEntity): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, byteArrayOf(0x1B, 0x40))

    suspend fun printReceipt(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> {
        val bytes = buildReceiptRasterBytes(shop, sale, items)
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bytes)
    }

    suspend fun printTestPage(context: Context, shop: ShopEntity): Result<Unit> {
        val fakeLines = listOf(
            "================================",
            shop.name.ifBlank { "LankaPOS" },
            listOf(shop.address, shop.phone).filter { it.isNotBlank() }.joinToString(" • "),
            if (shop.brn.isNotBlank()) "BRN: ${shop.brn}" else "",
            "--------------------------------",
            "THERMAL PRINTER TEST (${shop.paperWidthMm}mm)",
            "සිංහල පරීක්ෂාව: සාර්ථකයි ✓",
            "தமிழ் சோதனை: வெற்றி ✓",
            "Date: ${Money.formatDateTime(System.currentTimeMillis(), shop.timeZone)}",
            "--------------------------------",
            "Powered by LankaPOS",
            "================================"
        ).filter { it.isNotEmpty() }
        val bmp = renderTextReceiptBitmap(fakeLines, if (shop.paperWidthMm >= 80) 576 else 384, shop.logoPath)
        val bytes = bitmapToEscPos(bmp)
        bmp.recycle()
        return sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, bytes)
    }

    suspend fun kickCashDrawer(context: Context, shop: ShopEntity): Result<Unit> =
        sendBytes(context, shop.printerType, shop.printerName, shop.printerAddress, shop.printerPort, byteArrayOf(0x1B, 0x70, 0x00, 0x19, 0xFA.toByte()))

    fun buildReceiptRasterBytes(shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): ByteArray {
        val cur = shop.currency
        val lines = mutableListOf<String>()
        lines.add(shop.name.ifBlank { "LankaPOS" })
        if (shop.address.isNotBlank()) lines.add(shop.address)
        if (shop.phone.isNotBlank()) lines.add("Tel: ${shop.phone}")
        if (shop.brn.isNotBlank()) lines.add("BRN: ${shop.brn}")
        if (shop.tin.isNotBlank()) lines.add("TIN: ${shop.tin}")
        lines.add("--------------------------------")
        lines.add("Invoice: ${sale.invoiceNumber}")
        lines.add("Date: ${Money.formatDateTime(sale.createdAt, shop.timeZone)}")
        lines.add("Cashier: ${sale.cashierName}")
        if (sale.customerName.isNotBlank()) lines.add("Customer: ${sale.customerName}")
        if (sale.exchangeRefInvoiceNumber.isNotBlank()) lines.add("Exchange Ref: ${sale.exchangeRefInvoiceNumber}")
        lines.add("--------------------------------")
        items.forEach { it ->
            lines.add(it.name)
            lines.add("  ${Money.formatQty(it.qty)} ${it.unit} x ${Money.formatPlain(it.unitPriceCents)}   ${Money.formatPlain(it.totalCents)}")
            if (it.discountCents > 0L) lines.add("  Discount: -${Money.formatPlain(it.discountCents)}")
        }
        lines.add("--------------------------------")
        lines.add("Subtotal: ${Money.format(sale.subtotalCents, cur)}")
        val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
        if (totalDisc > 0L) lines.add("Discount: -${Money.format(totalDisc, cur)}")
        if (sale.taxCents > 0L) lines.add("Tax (${shop.taxRate}%): ${Money.format(sale.taxCents, cur)}")
        lines.add("TOTAL: ${Money.format(sale.grandTotalCents, cur)}")
        lines.add("--------------------------------")
        lines.add("Payment: ${sale.paymentMethod}")
        if (sale.cashPaidCents > 0L) lines.add("  Cash: ${Money.format(sale.cashPaidCents, cur)}")
        if (sale.cardPaidCents > 0L) lines.add("  Card: ${Money.format(sale.cardPaidCents, cur)}")
        if (sale.bankPaidCents > 0L) lines.add("  Bank: ${Money.format(sale.bankPaidCents, cur)}")
        if (sale.changeAmountCents > 0L) lines.add("Change: ${Money.format(sale.changeAmountCents, cur)}")
        if (sale.creditAmountCents > 0L) lines.add("Balance Due: ${Money.format(sale.creditAmountCents, cur)}")
        lines.add("--------------------------------")
        if (shop.receiptFooter.isNotBlank()) lines.add(shop.receiptFooter)
        lines.add("Powered by LankaPOS")

        val width = if (shop.paperWidthMm >= 80) 576 else 384
        val bmp = renderTextReceiptBitmap(lines, width, shop.logoPath)
        val out = bitmapToEscPos(bmp)
        bmp.recycle()
        return out
    }

    private fun renderTextReceiptBitmap(lines: List<String>, widthPx: Int, logoPath: String): Bitmap {
        val text = lines.joinToString("\n")
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = if (widthPx >= 576) 24f else 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val pad = 12
        val innerW = widthPx - pad * 2
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, innerW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1.0f)
            .build()

        val logo = if (logoPath.isNotBlank()) runCatching { BitmapFactory.decodeFile(logoPath) }.getOrNull() else null
        val logoH = if (logo != null) ((logo.height.toFloat() / logo.width) * (widthPx / 2f)).toInt().coerceAtMost(140) else 0
        val totalH = layout.height + pad * 2 + (if (logoH > 0) logoH + 12 else 0) + 40

        val bmp = Bitmap.createBitmap(widthPx, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        var y = pad.toFloat()
        if (logo != null && logoH > 0) {
            val lw = widthPx / 2
            val dest = Rect((widthPx - lw) / 2, y.toInt(), (widthPx + lw) / 2, (y + logoH).toInt())
            canvas.drawBitmap(logo, null, dest, null)
            logo.recycle()
            y += logoH + 12
        }
        canvas.save()
        canvas.translate(pad.toFloat(), y)
        layout.draw(canvas)
        canvas.restore()
        return bmp
    }

    private fun bitmapToEscPos(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val rowBytes = (w + 7) / 8
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x1B, 0x40)) // Init
        out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00)) // GS v 0 raster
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
        out.write(byteArrayOf(0x1B, 0x64, 0x04)) // Feed 4 lines
        out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // Partial cut if supported
        return out.toByteArray()
    }

    private suspend fun sendBytes(
        context: Context,
        type: String,
        label: String,
        address: String,
        port: Int,
        payload: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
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
        res.onSuccess {
            _state.value = PrinterConnState.Connected(display, type, cleanAddr, System.currentTimeMillis())
        }.onFailure {
            _state.value = PrinterConnState.Error(it.localizedMessage ?: "Printer connection failed")
        }
        res
    }

    @SuppressLint("MissingPermission")
    private fun sendBluetoothClassic(context: Context, mac: String, payload: ByteArray): Result<Unit> = runCatching {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: error("Bluetooth unavailable")
        val adapter = mgr.adapter ?: error("Bluetooth adapter not found")
        if (!adapter.isEnabled) error("Turn on Bluetooth first.")
        val device = adapter.getRemoteDevice(mac)
        adapter.cancelDiscovery()
        val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
        socket.use { s ->
            s.connect()
            s.outputStream.write(payload)
            s.outputStream.flush()
            Thread.sleep(150L)
        }
    }

    private fun sendWifiTcp(host: String, port: Int, payload: ByteArray): Result<Unit> = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 5000)
            s.soTimeout = 5000
            s.getOutputStream().apply {
                write(payload)
                flush()
            }
        }
    }

    private fun sendUsb(context: Context, deviceName: String, payload: ByteArray): Result<Unit> = runCatching {
        val mgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: error("USB host unavailable")
        val dev = mgr.deviceList[deviceName] ?: error("USB printer disconnected")
        if (!mgr.hasPermission(dev)) {
            requestUsbPermission(context, deviceName)
            error("Grant USB permission and try again.")
        }
        val intf = (0 until dev.interfaceCount).map { dev.getInterface(it) }
            .firstOrNull { i -> (0 until i.endpointCount).any { i.getEndpoint(it).direction == UsbConstants.USB_DIR_OUT && i.getEndpoint(it).type == UsbConstants.USB_ENDPOINT_XFER_BULK } }
            ?: error("No writable USB bulk endpoint found.")
        val ep = (0 until intf.endpointCount).map { intf.getEndpoint(it) }
            .first { it.direction == UsbConstants.USB_DIR_OUT && it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
        val conn = mgr.openDevice(dev) ?: error("Could not open USB printer.")
        try {
            check(conn.claimInterface(intf, true)) { "Could not claim USB interface." }
            var offset = 0
            while (offset < payload.size) {
                val chunk = minOf(4096, payload.size - offset)
                val sent = conn.bulkTransfer(ep, payload.copyOfRange(offset, offset + chunk), chunk, 4000)
                if (sent < 0) error("USB transfer failed at byte $offset.")
                offset += sent
            }
        } finally {
            conn.releaseInterface(intf)
            conn.close()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendBle(context: Context, mac: String, payload: ByteArray): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = mgr?.adapter
            if (adapter == null || !adapter.isEnabled) {
                cont.resume(Result.failure(IllegalStateException("Turn on Bluetooth for BLE printer.")))
                return@suspendCancellableCoroutine
            }
            val device = try { adapter.getRemoteDevice(mac) } catch (e: Exception) {
                cont.resume(Result.failure(e))
                return@suspendCancellableCoroutine
            }
            var gattRef: BluetoothGatt? = null
            fun finish(r: Result<Unit>) {
                runCatching { gattRef?.disconnect(); gattRef?.close() }
                if (cont.isActive) cont.resume(r)
            }
            val cb = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("BLE connect error ($status)")))
                    } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish(Result.failure(IllegalStateException("BLE printer disconnected")))
                    }
                }
                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(Result.failure(IllegalStateException("BLE service discovery failed")))
                        return
                    }
                    val targetChar = BLE_SERVICES.firstNotNullOfOrNull { gatt.getService(it) }
                        ?.characteristics?.firstOrNull {
                            (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                                (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                        }
                        ?: gatt.services.flatMap { it.characteristics }.firstOrNull {
                            (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                                (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                        }
                    if (targetChar == null) {
                        finish(Result.failure(IllegalStateException("No writable BLE print characteristic found")))
                        return
                    }
                    var off = 0
                    val chunkSize = 20
                    while (off < payload.size) {
                        val slice = payload.copyOfRange(off, minOf(payload.size, off + chunkSize))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeCharacteristic(targetChar, slice, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                        } else {
                            @Suppress("DEPRECATION")
                            targetChar.value = slice
                            @Suppress("DEPRECATION")
                            gatt.writeCharacteristic(targetChar)
                        }
                        off += slice.size
                        Thread.sleep(15L)
                    }
                    finish(Result.success(Unit))
                }
            }
            gattRef = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
            } else {
                @Suppress("DEPRECATION")
                device.connectGatt(context, false, cb)
            }
            cont.invokeOnCancellation { runCatching { gattRef?.disconnect(); gattRef?.close() } }
        }
}
