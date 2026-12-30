package com.lankapos.app.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lankapos.app.BuildConfig
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.hardware.PrinterConnState
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun StaffAndRolesScreen(
    shop: ShopEntity,
    staff: List<StaffEntity>,
    auditLogs: List<AuditLogEntity>,
    onBack: () -> Unit,
    onSaveStaff: (StaffEntity, String) -> Unit,
    onDeleteStaff: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var editingStaff by remember { mutableStateOf<StaffEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteStaffTarget by remember { mutableStateOf<StaffEntity?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Staff, PIN Roles & Audit", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosChip("Staff (${staff.size})", tab == 0, { tab = 0 })
                PosChip("Audit Log (${auditLogs.size})", tab == 1, { tab = 1 })
            }
            if (tab == 0) {
                if (staff.isEmpty()) EmptyBox(Icons.Default.Group, "Owner only mode", "Add Manager, Cashier, Inventory or Custom roles with PIN login.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(staff, key = { it.id }) { m ->
                        PosCard(onClick = { editingStaff = m; showEditor = true }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.name, fontWeight = FontWeight.Bold)
                                    Text("${m.role} • Disc ≤${m.maxDiscountPercent.toInt()}% • ${if (m.pinHash.isNotBlank()) "PIN ✓" else "No PIN"}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusBadge(if (m.active) "Active" else "Off", if (m.active) EmeraldPay else RoseDanger, if (m.active) EmeraldBg else RoseBg)
                                    IconButton(onClick = { editingStaff = m; showEditor = true }) { Icon(Icons.Default.Edit, "Edit") }
                                    IconButton(onClick = { deleteStaffTarget = m }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                                }
                            }
                        }
                    }
                }
            } else {
                if (auditLogs.isEmpty()) EmptyBox(Icons.Default.History, "No audit entries yet", "Sales, returns, stock adjustments, and purchases appear here.")
                else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(auditLogs.take(80), key = { it.id }) { a ->
                        PosCard {
                            Column(Modifier.padding(12.dp)) {
                                Text(a.action, fontWeight = FontWeight.Bold, color = BrandBlue, style = MaterialTheme.typography.labelLarge)
                                Text(a.details, style = MaterialTheme.typography.bodySmall)
                                Text("${a.actorName} • ${Money.formatDateTime(a.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            }
                        }
                    }
                }
            }
        }
        if (tab == 0) {
            FloatingActionButton(onClick = { editingStaff = null; showEditor = true }, containerColor = BrandBlue, contentColor = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                Icon(Icons.Default.PersonAdd, "Add Staff")
            }
        }
    }

    if (showEditor) {
        val ex = editingStaff
        var name by remember(ex?.id) { mutableStateOf(ex?.name.orEmpty()) }
        var role by remember(ex?.id) { mutableStateOf(ex?.role ?: "CASHIER") }
        var pin by remember(ex?.id) { mutableStateOf("") }
        var maxDisc by remember(ex?.id) { mutableStateOf((ex?.maxDiscountPercent ?: 10.0).toInt().toString()) }
        var canRefund by remember(ex?.id) { mutableStateOf(ex?.canRefundCancel ?: false) }
        var canReports by remember(ex?.id) { mutableStateOf(ex?.canViewReports ?: false) }
        var canSettings by remember(ex?.id) { mutableStateOf(ex?.canManageSettings ?: false) }
        var active by remember(ex?.id) { mutableStateOf(ex?.active ?: true) }
        val roleOpts = remember { listOf("MANAGER", "CASHIER", "INVENTORY", "CUSTOM").map { PosDropdownOption(it, it) } }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (ex == null) "Add Staff Member" else "Edit Staff Member") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PosDropdownField("Role", role, roleOpts, { role = it.value }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) },
                    label = { Text(if (ex != null && ex.pinHash.isNotBlank()) "New PIN (leave blank to keep)" else "4–8 Digit PIN (hashed)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
                OutlinedTextField(value = maxDisc, onValueChange = { maxDisc = it }, label = { Text("Max Discount (%)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = canRefund, onCheckedChange = { canRefund = it }); Text("Allow refunds & cancels") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = canReports, onCheckedChange = { canReports = it }); Text("Allow financial reports") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = canSettings, onCheckedChange = { canSettings = it }); Text("Allow app & business settings") }
                if (ex != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Active")
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                }
            } },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val base = ex ?: StaffEntity("", shop.id, name.trim(), "", role)
                    onSaveStaff(
                        base.copy(
                            name = name.trim(),
                            role = role,
                            maxDiscountPercent = (maxDisc.toDoubleOrNull() ?: 10.0).coerceIn(0.0, 100.0),
                            canRefundCancel = canRefund,
                            canViewReports = canReports,
                            canManageSettings = canSettings,
                            active = active
                        ),
                        pin
                    )
                    showEditor = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }

    deleteStaffTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteStaffTarget = null },
            title = { Text("Delete ${m.name}?") },
            text = { Text("Remove this staff member and revoke their PIN login?") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White), onClick = { onDeleteStaff(m.id); deleteStaffTarget = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteStaffTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun LockScreenOverlay(
    shopName: String,
    activeCashier: String,
    hasAnyPin: Boolean,
    pinFailCount: Int = 0,
    pinLockoutUntilMs: Long = 0L,
    onUnlockPin: (String) -> Boolean,
    onContinueUnconfigured: () -> Unit
) {
    var entered by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val cooldown = com.lankapos.app.core.PinLockoutPolicy.remainingSeconds(pinLockoutUntilMs, nowMs)

    LaunchedEffect(pinLockoutUntilMs) {
        nowMs = System.currentTimeMillis()
        while (com.lankapos.app.core.PinLockoutPolicy.isLockedOut(pinLockoutUntilMs, nowMs)) {
            delay(500L)
            nowMs = System.currentTimeMillis()
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(20.dp))
                Box(Modifier.size(64.dp).background(BrandBlueTint, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Lock, null, tint = BrandBlue, modifier = Modifier.size(30.dp))
                }
                Text(shopName, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                Text("Active: $activeCashier", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hasAnyPin) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(maxOf(4, entered.length).coerceAtMost(8)) { i ->
                            Box(Modifier.size(15.dp).background(if (i < entered.length) BrandBlue else MaterialTheme.colorScheme.outline, CircleShape))
                        }
                    }
                    if (cooldown > 0) {
                        Text(
                            "Too many wrong PINs — wait ${cooldown}s",
                            color = AmberWarn,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    } else {
                        err?.let { Text(it, color = RoseDanger, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }

            if (hasAnyPin) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { d ->
                                Surface(onClick = { if (cooldown == 0 && entered.length < 8) { entered += d; err = null } }, shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = Modifier.size(72.dp)) {
                                    Box(contentAlignment = Alignment.Center) { Text(d, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Surface(onClick = { if (entered.isNotEmpty()) entered = entered.dropLast(1) }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(72.dp)) {
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Backspace, "Back", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Surface(onClick = { if (cooldown == 0 && entered.length < 8) { entered += "0"; err = null } }, shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = Modifier.size(72.dp)) {
                            Box(contentAlignment = Alignment.Center) { Text("0", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)) }
                        }
                        Surface(
                            onClick = {
                                if (cooldown == 0 && entered.length >= 4) {
                                    if (onUnlockPin(entered)) {
                                        entered = ""
                                        err = null
                                    } else {
                                        entered = ""
                                        nowMs = System.currentTimeMillis()
                                        val nextFails = pinFailCount + 1
                                        val lockSec = com.lankapos.app.core.PinLockoutPolicy.lockoutDurationSeconds(nextFails)
                                        err = if (lockSec > 0) "Locked for ${lockSec}s" else "Wrong PIN ($nextFails/${com.lankapos.app.core.PinLockoutPolicy.FIRST_LOCKOUT_THRESHOLD})"
                                    }
                                }
                            },
                            shape = CircleShape,
                            color = if (cooldown == 0 && entered.length >= 4) BrandBlue else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("OK", color = if (cooldown == 0 && entered.length >= 4) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("No PIN configured yet. Set a 4–8 digit Owner PIN in App Settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onContinueUnconfigured, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Open App") }
                }
            }
        }
    }
}

@Composable
fun SystemStatusScreen(
    shop: ShopEntity,
    isFirebaseConfigured: Boolean,
    signedInEmail: String,
    lastSyncMs: Long,
    pendingSyncCount: Int,
    productCount: Int,
    saleCount: Int,
    customerCount: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val printerState by ThermalPrinter.connectionState.collectAsState()
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val isOnline = cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    val hasCam = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val usbCount = (context.getSystemService(Context.USB_SERVICE) as? UsbManager)?.deviceList?.size ?: 0

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("System Status", onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { StatusRow("App Version", "BILLQIVA v${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})") }
            item { StatusRow("Database Engine", "Room SQLite (WAL mode) — Offline First ✓") }
            item { StatusRow("Network", if (isOnline) "Online" else "Offline (Billing still works!)") }
            item {
                StatusRow(
                    "Cloud Account",
                    when {
                        !isFirebaseConfigured -> "Local-only build"
                        signedInEmail.isNotBlank() -> signedInEmail
                        else -> "Not signed in"
                    }
                )
            }
            item { StatusRow("Firebase Cloud Sync", if (isFirebaseConfigured) "Configured ($pendingSyncCount pending)" else "Local-only mode") }
            item { StatusRow("Last Cloud Sync", Money.formatDateTime(lastSyncMs.takeIf { it > 0 })) }
            item { StatusRow("Thermal Printer", when (val st = printerState) { is PrinterConnState.Connected -> "Verified: ${st.label}"; is PrinterConnState.Error -> "Error: ${st.message}"; else -> "Not connected (${shop.printerType})" }) }
            item { StatusRow("Camera Permission", if (hasCam) "Granted ✓" else "Not granted") }
            item { StatusRow("USB Devices Detected", "$usbCount connected") }
            item { StatusRow("Local Records", "$productCount products • $saleCount sales • $customerCount customers") }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    PosCard {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(value, color = BrandBlue, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
        }
    }
}
