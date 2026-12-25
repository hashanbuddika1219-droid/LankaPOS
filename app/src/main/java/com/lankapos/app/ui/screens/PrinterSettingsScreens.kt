package com.lankapos.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lankapos.app.data.local.LankaPosDatabase
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.DiscoveredPrinter
import com.lankapos.app.hardware.PrinterConnState
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.AppLanguage
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun PrinterSetupScreen(
    shop: ShopEntity,
    onBack: () -> Unit,
    onOpenReceiptDesigner: () -> Unit,
    onOpenBarcodeStudio: () -> Unit,
    onSaveShop: (ShopEntity) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connState by ThermalPrinter.connectionState.collectAsState()

    var type by remember(shop.printerType) { mutableStateOf(shop.printerType) }
    var name by remember(shop.printerName) { mutableStateOf(shop.printerName) }
    var address by remember(shop.printerAddress) { mutableStateOf(shop.printerAddress) }
    var portStr by remember(shop.printerPort) { mutableStateOf(shop.printerPort.toString()) }
    var paperMm by remember(shop.paperWidthMm) { mutableIntStateOf(shop.paperWidthMm) }
    var autoPrint by remember(shop.autoPrint) { mutableStateOf(shop.autoPrint) }
    var btDevices by remember { mutableStateOf<List<DiscoveredPrinter>>(emptyList()) }
    var usbDevices by remember { mutableStateOf<List<DiscoveredPrinter>>(emptyList()) }

    val autoSpec = remember(name, address, type) {
        ThermalPrinter.detectPrinterSpec(name, address, type)
    }

    val btPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        btDevices = ThermalPrinter.listPairedBluetooth(context)
    }

    fun refreshBt() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            btPermLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
        } else {
            btDevices = ThermalPrinter.listPairedBluetooth(context)
        }
    }

    fun buildShop() = shop.copy(
        printerType = type, printerName = name.trim(), printerAddress = address.trim(),
        printerPort = (portStr.toIntOrNull() ?: 9100).coerceIn(1, 65535),
        paperWidthMm = paperMm, autoPrint = autoPrint
    )

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Thermal Printer Setup", onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val (label, fg, bg) = when (val st = connState) {
                    is PrinterConnState.Connected -> Triple("Connected & Verified: ${st.label} (${st.type})", EmeraldPay, EmeraldBg)
                    is PrinterConnState.Connecting -> Triple("Connecting to ${st.label}...", AmberWarn, AmberBg)
                    is PrinterConnState.Error -> Triple("Not connected: ${st.message}", RoseDanger, RoseBg)
                    PrinterConnState.Disconnected -> Triple("Not connected — tap Test Connect to verify", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                }
                PosCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            StatusBadge(label, fg, bg, modifier = Modifier.weight(1f))
                            if (connState is PrinterConnState.Connected) {
                                TextButton(onClick = { ThermalPrinter.disconnect() }) { Text("Disconnect") }
                            }
                        }
                        StatusBadge(autoSpec.summary, BrandBlue, BrandBlueSoft)
                    }
                }
            }

            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Connection Type", fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("BLUETOOTH", "BLE", "WIFI", "USB", "NONE").forEach { t ->
                                item { PosChip(t, type == t, { type = t }) }
                            }
                        }
                        Text("Paper Size (Bills & Barcodes)", fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { PosChip("Auto (${autoSpec.paperWidthMm}mm)", paperMm == 0, { paperMm = 0 }) }
                            item { PosChip("58mm (Standard)", paperMm == 58, { paperMm = 58 }) }
                            item { PosChip("80mm (Wide)", paperMm == 80, { paperMm = 80 }) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-print receipt after checkout")
                            Switch(checked = autoPrint, onCheckedChange = { autoPrint = it })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = onOpenReceiptDesigner, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Palette, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Receipt Design", maxLines = 1)
                            }
                            OutlinedButton(onClick = onOpenBarcodeStudio, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.QrCode2, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Barcode Print", maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (type == "BLUETOOTH" || type == "BLE") {
                item {
                    PosCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { refreshBt() }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Bluetooth, null); Spacer(Modifier.width(6.dp)); Text("Load Paired Bluetooth Printers")
                            }
                            btDevices.forEach { d ->
                                val dSpec = ThermalPrinter.detectPrinterSpec(d.name, d.address, type)
                                PosCard(onClick = {
                                    name = d.name
                                    address = d.address
                                    paperMm = 0 // Auto-fit to newly selected printer!
                                }) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(d.name, fontWeight = FontWeight.SemiBold)
                                            Text("${d.address} • ${dSpec.summary}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                        }
                                        if (address == d.address) StatusBadge("Selected", BrandBlue, BrandBlueTint)
                                    }
                                }
                            }
                            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Printer MAC Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (type == "WIFI") {
                item {
                    PosCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Printer Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("IP Address (e.g. 192.168.1.100)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = portStr, onValueChange = { portStr = it }, label = { Text("Port (default 9100)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (type == "USB") {
                item {
                    PosCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { usbDevices = ThermalPrinter.listUsbPrinters(context) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Usb, null); Spacer(Modifier.width(6.dp)); Text("Detect USB OTG Printers")
                            }
                            usbDevices.forEach { d ->
                                val dSpec = ThermalPrinter.detectPrinterSpec(d.name, d.address, "USB")
                                PosCard(onClick = {
                                    name = d.name
                                    address = d.address
                                    paperMm = 0
                                    ThermalPrinter.requestUsbPermission(context, d.address)
                                }) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(d.name, fontWeight = FontWeight.SemiBold)
                                            Text("${d.address} • ${dSpec.summary}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                        }
                                        if (address == d.address) StatusBadge("Selected", BrandBlue, BrandBlueTint)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { onSaveShop(buildShop()) }, modifier = Modifier.weight(1f)) { Text("Save Settings") }
                        OutlinedButton(onClick = {
                            val st = buildShop(); onSaveShop(st)
                            scope.launch {
                                ThermalPrinter.testConnection(context, st)
                                    .onSuccess { spec -> onNotify("Connected! ${spec.summary}") }
                                    .onFailure { onNotify(it.localizedMessage ?: "Connection failed") }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Test Connect") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                ThermalPrinter.printTestPage(context, buildShop())
                                    .onSuccess { onNotify("Bill test receipt sent (${ThermalPrinter.resolveEffectiveReceiptWidthMm(buildShop())}mm)") }
                                    .onFailure { onNotify(it.localizedMessage ?: "Test print failed") }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Test Bill") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                ThermalPrinter.printTestBarcodeLabel(context, buildShop())
                                    .onSuccess { sz -> onNotify("Barcode label test sent (${sz.label})") }
                                    .onFailure { onNotify(it.localizedMessage ?: "Barcode test failed") }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Test Barcode") }
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            ThermalPrinter.kickCashDrawer(context, buildShop())
                                .onSuccess { onNotify("Drawer signal sent") }
                                .onFailure { onNotify(it.localizedMessage ?: "Drawer kick failed") }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Kick Cash Drawer") }
                }
            }
        }
    }
}

@Composable
fun AppSettingsScreen(
    shop: ShopEntity,
    db: LankaPosDatabase,
    language: AppLanguage,
    darkMode: Boolean,
    lockEnabled: Boolean,
    hasOwnerPin: Boolean,
    onLanguage: (AppLanguage) -> Unit,
    onDarkMode: (Boolean) -> Unit,
    onLockEnabled: (Boolean) -> Unit,
    onSetOwnerPin: (String) -> Boolean,
    onSaveShop: (ShopEntity) -> Unit,
    onRestoreJsonBackup: (String) -> Unit,
    onOpenReceiptDesigner: () -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shopName by remember(shop.name) { mutableStateOf(shop.name) }
    var addr by remember(shop.address) { mutableStateOf(shop.address) }
    var phone by remember(shop.phone) { mutableStateOf(shop.phone) }
    var brn by remember(shop.brn) { mutableStateOf(shop.brn) }
    var tin by remember(shop.tin) { mutableStateOf(shop.tin) }
    var prefix by remember(shop.invoicePrefix) { mutableStateOf(shop.invoicePrefix) }
    var taxEnabled by remember(shop.taxEnabled) { mutableStateOf(shop.taxEnabled) }
    var taxRate by remember(shop.taxRate) { mutableStateOf(shop.taxRate.toString()) }
    var autoSync by remember(shop.autoSyncEnabled) { mutableStateOf(shop.autoSyncEnabled) }
    var footer by remember(shop.receiptFooter) { mutableStateOf(shop.receiptFooter) }
    var pinInput by remember { mutableStateOf("") }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }.onSuccess { raw ->
                if (raw.isNotBlank()) onRestoreJsonBackup(raw)
                else onNotify("Backup file is empty")
            }.onFailure { onNotify("Could not read backup JSON file") }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Business & App Settings", onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Language (English / සිංහල / தமிழ்)", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppLanguage.entries.forEach { l ->
                                PosChip(l.label, language == l, { onLanguage(l) })
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Dark Mode (Optional)")
                            Switch(checked = darkMode, onCheckedChange = onDarkMode)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto Cloud Sync (when online)")
                            Switch(checked = autoSync, onCheckedChange = {
                                autoSync = it
                                onSaveShop(shop.copy(autoSyncEnabled = it))
                            })
                        }
                    }
                }
            }
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Shop Profile & Sri Lanka Receipt Details", fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = shopName, onValueChange = { shopName = it }, label = { Text("Business Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = brn, onValueChange = { brn = it }, label = { Text("BRN") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = tin, onValueChange = { tin = it }, label = { Text("TIN") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Invoice Prefix (e.g. INV)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Enable Tax (Disabled by default)")
                            Switch(checked = taxEnabled, onCheckedChange = { taxEnabled = it })
                        }
                        if (taxEnabled) {
                            OutlinedTextField(value = taxRate, onValueChange = { taxRate = it }, label = { Text("Tax Rate (%)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedTextField(value = footer, onValueChange = { footer = it }, label = { Text("Receipt Footer") }, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = onOpenReceiptDesigner, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Palette, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Customize Receipt & Shop Logo")
                        }
                        Button(onClick = {
                            onSaveShop(
                                shop.copy(
                                    name = shopName.trim().ifBlank { shop.name },
                                    address = addr.trim(),
                                    phone = phone.trim(),
                                    brn = brn.trim(),
                                    tin = tin.trim(),
                                    invoicePrefix = prefix.trim().ifBlank { "INV" },
                                    taxEnabled = taxEnabled,
                                    taxRate = (taxRate.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0),
                                    receiptFooter = footer.trim(),
                                    autoSyncEnabled = autoSync
                                )
                            )
                        }, modifier = Modifier.fillMaxWidth()) { Text("Save Business Settings") }
                    }
                }
            }
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Lock Screen PIN (Salted SHA-256)", fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (hasOwnerPin) "PIN configured ✓" else "No PIN set yet")
                            Switch(checked = lockEnabled, onCheckedChange = onLockEnabled)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = pinInput, onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(8) }, label = { Text("4–8 Digit Owner PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true, modifier = Modifier.weight(1f))
                            Button(onClick = { if (onSetOwnerPin(pinInput)) pinInput = "" }) { Text("Set PIN") }
                        }
                    }
                }
            }
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Offline Backup & Restore (JSON)", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    ReceiptAndReportExporter.exportJsonBackup(context, db, shop.id)
                                        .onFailure { onNotify("Backup failed") }
                                }
                            }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Backup, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("Export JSON")
                            }
                            OutlinedButton(onClick = {
                                restoreLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                            }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Restore, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("Restore JSON")
                            }
                        }
                    }
                }
            }
        }
    }
}
