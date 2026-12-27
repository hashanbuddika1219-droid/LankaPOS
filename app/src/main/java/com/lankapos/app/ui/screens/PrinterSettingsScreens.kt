package com.lankapos.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lankapos.app.data.local.LankaPosDatabase
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.DiscoveredPrinter
import com.lankapos.app.hardware.PrinterConnState
import com.lankapos.app.hardware.PrinterWorkMode
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.AppLanguage
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Compact 1-Button Receipt (ESC/POS) <-> Label (TSPL) Mode Switcher pill.
 * Used directly inside Receipt Preview and Barcode Print screens so the cashier can flip
 * printer mode with a single tap without leaving the screen.
 */
@Composable
fun PrinterModeQuickToggleBar(
    shop: ShopEntity,
    workMode: PrinterWorkMode,
    onToggleMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveMode = remember(shop.printerName, shop.printerAddress, shop.printerType, workMode) {
        ThermalPrinter.resolveEffectiveWorkMode(shop, workMode)
    }
    val isLabel = effectiveMode == PrinterWorkMode.LABEL_TSPL
    val accent = if (isLabel) AmberWarn else BrandBlue
    val bg = if (isLabel) AmberBg else BrandBlueTint
    val modeTitle = if (isLabel) "Label Mode (TSPL • GAP 0 Bill)" else "Receipt Mode (ESC/POS)"
    val switchLabel = if (isLabel) "Switch → Bill" else "Switch → Label"

    Surface(
        onClick = onToggleMode,
        color = bg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isLabel) Icons.Default.LocalOffer else Icons.Default.ReceiptLong,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = modeTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isLabel) "බිල් එක දිගට යන්නේ නැත • ස්ටිකර් & බිල් OK" else "Standard POS Receipt Roll (58/80mm)",
                        fontSize = 10.5.sp,
                        color = InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Surface(
                color = accent,
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(switchLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun PrinterSetupScreen(
    shop: ShopEntity,
    printerWorkMode: PrinterWorkMode = PrinterWorkMode.AUTO,
    barcodeLabelConfig: com.lankapos.app.core.BarcodeLabelConfig = com.lankapos.app.core.BarcodeLabelConfig(),
    onSetPrinterWorkMode: (PrinterWorkMode) -> Unit = { ThermalPrinter.setWorkMode(it) },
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
    var showXp365Guide by remember { mutableStateOf(false) }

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

    val effectiveMode = remember(name, address, type, printerWorkMode) {
        ThermalPrinter.resolveEffectiveWorkMode(buildShop(), printerWorkMode)
    }
    val isLabelMode = effectiveMode == PrinterWorkMode.LABEL_TSPL

    fun applyOneTapMode(target: PrinterWorkMode) {
        onSetPrinterWorkMode(target)
        val built = buildShop()
        val resolved = ThermalPrinter.resolveEffectiveWorkMode(built, target)
        val labelMsg = if (resolved == PrinterWorkMode.LABEL_TSPL) {
            "Label Mode (TSPL) Active — බිල් GAP 0 නිසා එක දිගට යන්නේ නැත ✓"
        } else {
            "Receipt Mode (ESC/POS) Active — Standard POS Bill Mode ✓"
        }
        if (built.printerType != "NONE" && built.printerAddress.isNotBlank()) {
            scope.launch {
                ThermalPrinter.syncPrinterForMode(context, built, target)
                    .onSuccess { onNotify(labelMsg) }
                    .onFailure { onNotify("$labelMsg (Saved)") }
            }
        } else {
            onNotify(labelMsg)
        }
    }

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

            // 1-BUTTON RECEIPT <-> LABEL MODE SWITCH CARD (Fixes XP-365B endless bill feed!)
            item {
                val accent = if (isLabelMode) AmberWarn else EmeraldPay
                val softBg = if (isLabelMode) AmberBg else EmeraldBg
                PosCard {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("1-Tap Printer Mode (බිල් ↔ ස්ටිකර්)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                Text(
                                    text = if (isLabelMode) "Active: Label Mode (TSPL) — XP-365B" else "Active: Receipt Mode (ESC/POS)",
                                    fontSize = 12.sp,
                                    color = accent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (printerWorkMode != PrinterWorkMode.AUTO) {
                                TextButton(onClick = { applyOneTapMode(PrinterWorkMode.AUTO) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Auto", fontSize = 12.sp)
                                }
                            } else {
                                StatusBadge("AUTO", BrandBlue, BrandBlueTint)
                            }
                        }

                        // BIG 1-BUTTON TOGGLE
                        Button(
                            onClick = {
                                val next = if (isLabelMode) PrinterWorkMode.RECEIPT_ESCPOS else PrinterWorkMode.LABEL_TSPL
                                applyOneTapMode(next)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isLabelMode) BrandBlue else AmberWarn,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) {
                            Icon(Icons.Default.SwapHoriz, null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isLabelMode) "Switch to Receipt Mode (ESC/POS බිල්)" else "Switch to Label Mode (TSPL ස්ටිකර්)",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                        }

                        // Status explanation banner
                        Surface(color = softBg, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                text = if (isLabelMode) {
                                    "✓ XP-365B Label Mode එකේදීම බිල් පේපර් (GAP 0 — එක දිගට යන්නේ නැත) සහ ස්ටිකර් (GAP 2mm) දෙකම හරියටම Print වේ!"
                                } else {
                                    "✓ Standard POS Receipt Printer හෝ Receipt Mode දාපු XP-365B සඳහා වේගවත් ESC/POS බිල් සහ 2-Up බාර්කෝඩ් Print වේ!"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(10.dp)
                            )
                        }

                        // 1-Tap Paper Sensor Repair Buttons (Stop Endless Feed & Calibrate Sticker Gap)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        ThermalPrinter.fixEndlessFeedContinuousPaper(context, buildShop())
                                            .onSuccess { onNotify("GAP 0 Continuous Bill Mode යැව්වා — දැන් බිල් එක දිගට යන්නේ නැත ✓") }
                                            .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.StopCircle, null, modifier = Modifier.size(16.dp), tint = RoseDanger)
                                Spacer(Modifier.width(5.dp))
                                Text("Stop Endless Feed", maxLines = 1, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        ThermalPrinter.calibrateLabelGapSensor(context, buildShop())
                                            .onSuccess { onNotify("Sticker Gap Calibration (GAPDETECT) යැව්වා ✓") }
                                            .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Straighten, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                                Spacer(Modifier.width(5.dp))
                                Text("Calibrate Gap", maxLines = 1, fontSize = 12.sp)
                            }
                        }

                        // Collapsible XP-365B Physical Hardware Mode Switch Guide
                        TextButton(
                            onClick = { showXp365Guide = !showXp365Guide },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Icon(if (showXp365Guide) Icons.Default.ExpandLess else Icons.Default.HelpOutline, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("XP-365B Printer එකේම Mode මාරු කරන විදිහ (PAUSE + FEED)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (showXp365Guide) {
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("XP-365B Hardware Mode Switch (අවශ්‍ය නම් පමණක්):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("1. Printer එක OFF කරන්න.", fontSize = 12.sp)
                                    Text("2. PAUSE බටන් එක ඔබාගෙනම Power ON කරන්න.", fontSize = 12.sp)
                                    Text("3. Beep 2ක් ඇහුනම PAUSE අතහරින්න (දැන් Mode එක print වේ).", fontSize = 12.sp)
                                    Text("4. FEED බටන් එක ඔබලා Receipt ↔ Label මාරු කරලා Printer එක Restart කරන්න.", fontSize = 12.sp)
                                    Text("5. ඉන්පසු ඉහත 1-Tap Switch එකෙන් ඒ Mode එකම තෝරන්න.", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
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
                                ThermalPrinter.printTestBarcodeLabel(context, buildShop(), barcodeLabelConfig)
                                    .onSuccess { dims -> onNotify("Barcode label test sent (${dims.displayLabel})") }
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
    isCheckingUpdates: Boolean,
    lastAutoBackupMs: Long,
    lastAutoBackupSummary: String,
    onLanguage: (AppLanguage) -> Unit,
    onDarkMode: (Boolean) -> Unit,
    onLockEnabled: (Boolean) -> Unit,
    onSetOwnerPin: (String) -> Boolean,
    onSaveShop: (ShopEntity) -> Unit,
    onRestoreJsonBackup: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenReceiptDesigner: () -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shopName by remember(shop.name) { mutableStateOf(shop.name) }
    var businessType by remember(shop.businessType) { mutableStateOf(shop.businessType) }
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

    val selectedBusinessProfile = remember(businessType) { com.lankapos.app.core.BusinessProfileCatalog.resolve(businessType) }
    val businessTypeOptions = remember {
        com.lankapos.app.core.BusinessProfileCatalog.ALL_PROFILES.map { p ->
            com.lankapos.app.ui.components.PosDropdownOption(
                value = p.displayName,
                label = "${p.iconEmoji} ${p.displayName}",
                subtitle = "${p.group} • ${p.subtitle}"
            )
        }
    }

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
                        Text(
                            if (selectedBusinessProfile.isCompanyAttendanceMode) "Company Profile & Registration Details"
                            else "Shop Profile & Sri Lanka Receipt Details",
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = shopName,
                            onValueChange = { shopName = it },
                            label = { Text(if (selectedBusinessProfile.isCompanyAttendanceMode) "Company / Organization Name" else "Business Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        com.lankapos.app.ui.components.PosDropdownField(
                            label = "Business Type (▼ Auto-Customize)",
                            selectedLabel = "${selectedBusinessProfile.iconEmoji} ${selectedBusinessProfile.displayName}",
                            options = businessTypeOptions,
                            allowCustom = true,
                            onSelect = { opt ->
                                val oldProf = com.lankapos.app.core.BusinessProfileCatalog.resolve(businessType)
                                val newProf = com.lankapos.app.core.BusinessProfileCatalog.resolve(opt.value)
                                businessType = newProf.displayName
                                if (prefix == oldProf.defaultInvoicePrefix || prefix == "INV") prefix = newProf.defaultInvoicePrefix
                                if (footer == oldProf.defaultReceiptFooter || footer == "Thank you! Come again.") footer = newProf.defaultReceiptFooter
                            }
                        )
                        val isSpecialSettingMode = selectedBusinessProfile.isTuitionMode || selectedBusinessProfile.isCompanyAttendanceMode
                        Surface(
                            color = if (isSpecialSettingMode) EmeraldBg else BrandBlueSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "${selectedBusinessProfile.iconEmoji} ${selectedBusinessProfile.featureSummary}",
                                fontSize = 11.5.sp,
                                color = if (isSpecialSettingMode) EmeraldPay else BrandBlueDark,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = brn, onValueChange = { brn = it }, label = { Text("BRN") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = tin, onValueChange = { tin = it }, label = { Text("TIN") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        if (!selectedBusinessProfile.isCompanyAttendanceMode) {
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
                        }
                        Button(onClick = {
                            onSaveShop(
                                shop.copy(
                                    name = shopName.trim().ifBlank { shop.name },
                                    businessType = selectedBusinessProfile.displayName,
                                    address = addr.trim(),
                                    phone = phone.trim(),
                                    brn = brn.trim(),
                                    tin = tin.trim(),
                                    invoicePrefix = prefix.trim().ifBlank { selectedBusinessProfile.defaultInvoicePrefix },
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
                PosCard(borderColor = BrandBlue.copy(alpha = 0.35f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("ZELVO App Updates & Data Safety", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                Text(
                                    "Installed: ZELVO v${com.lankapos.app.BuildConfig.VERSION_NAME} (Code ${com.lankapos.app.BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BrandBlue,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            StatusBadge("100% Data Safe", EmeraldPay, EmeraldBg)
                        }
                        Text(
                            "අලුත් Update එකක් ආවම App එක ඇතුළෙන්ම Auto Backup + Cloud Sync වී, පරණ දත්ත කිසිවක් නැති නොවී update වේ.",
                            fontSize = 12.sp,
                            color = InkMuted
                        )
                        if (lastAutoBackupMs > 0L) {
                            Surface(color = EmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "Last Auto Safety Snapshot: ${com.lankapos.app.core.Money.formatDateTime(lastAutoBackupMs)}",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldPay
                                    )
                                    if (lastAutoBackupSummary.isNotBlank()) {
                                        Text(lastAutoBackupSummary, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = onCheckForUpdates,
                            enabled = !isCheckingUpdates,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            if (isCheckingUpdates) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Checking for Updates...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.SystemUpdate, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Check for ZELVO Updates", fontWeight = FontWeight.Bold)
                            }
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
