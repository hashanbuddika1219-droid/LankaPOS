package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.BuildConfig
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo

enum class MoreRoute {
    HUB, ADMIN_PANEL, REP_PORTAL, BILLS, SUPPLIERS, DRAWER, REPORTS, BRANCHES, BATCHES,
    RECEIPT_DESIGN, BARCODE_PRINT, PRINTER, STAFF, BUSINESSES, CLOUD, SETTINGS, STATUS
}

@Composable
fun MoreHubScreen(
    shopName: String,
    businessProfile: com.lankapos.app.core.BusinessTypeProfile = com.lankapos.app.core.BusinessProfileCatalog.DEFAULT_PROFILE,
    activeCashier: String,
    currentUser: CloudUserInfo?,
    activeRepProfile: com.lankapos.app.data.cloud.SalesRepInfo? = null,
    referredShopCount: Int = 0,
    openShiftActive: Boolean,
    pendingSyncCount: Int,
    onNavigate: (MoreRoute) -> Unit,
    onOpenSignIn: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onLockNow: () -> Unit
) {
    val s = LocalAppStrings.current
    val terms = businessProfile.terminology
    var askSignOut by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text(s.navMore, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                Text(
                    "$shopName • ${businessProfile.iconEmoji} ${businessProfile.displayName} • $activeCashier",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Owner Super Admin Control Panel — ONLY visible to hashanbuddika1219@gmail.com!
        if (currentUser?.isSuperAdmin == true) {
            item {
                Surface(
                    onClick = { onNavigate(MoreRoute.ADMIN_PANEL) },
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0F172A),
                    border = BorderStroke(1.dp, BrandBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).background(Color(0xFF1E293B), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(24.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("BILLQIVA Owner Admin Panel", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                            Text("Shops, Sales Reps (#Codes) • Live Online monitor", color = Color.White.copy(alpha = 0.78f), fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Color.White)
                    }
                }
            }
        }

        // Dedicated Sales Rep Portal — ONLY visible to verified active Sales Reps!
        if (activeRepProfile != null && activeRepProfile.active) {
            item {
                Surface(
                    onClick = { onNavigate(MoreRoute.REP_PORTAL) },
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF064E3B),
                    border = BorderStroke(1.dp, EmeraldPay),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(42.dp).background(Color(0xFF065F46), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Badge, null, tint = Color(0xFFA7F3D0), modifier = Modifier.size(24.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Sales Rep Portal (#${activeRepProfile.repCode})", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                            Text("My Referred Shops: $referredShopCount • Share 4-digit code", color = Color(0xFFD1FAE5), fontSize = 11.5.sp)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Color.White)
                    }
                }
            }
        }

        // Prominent Account Card (Sign In with Google OR Signed-In Profile + Sign Out)
        item {
            PosCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (currentUser != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp).background(BrandBlue, CircleShape), contentAlignment = Alignment.Center) {
                                Text(currentUser.initial, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(currentUser.label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(currentUser.email, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusBadge(
                                if (pendingSyncCount > 0) "$pendingSyncCount pending" else s.synced,
                                if (pendingSyncCount > 0) AmberWarn else EmeraldPay,
                                if (pendingSyncCount > 0) AmberBg else EmeraldBg
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onSyncNow,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CloudSync, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(s.syncNow, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { askSignOut = true },
                                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.65f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(s.signOut, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp).background(BrandBlueSoft, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.AccountCircle, null, tint = BrandBlue, modifier = Modifier.size(26.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(s.cloudSync, fontWeight = FontWeight.Bold)
                                Text(
                                    "${s.notSignedIn} • Sign in with Google or Email to back up your shop.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = onOpenSignIn,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${s.signIn} / Google", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (!businessProfile.isManufacturingErpMode && (terms.showPosBilling || terms.showCashDrawer || terms.showSuppliers)) {
            item {
                PosCard {
                    Column {
                        if (terms.showPosBilling) {
                            HubRow(
                                Icons.AutoMirrored.Filled.ReceiptLong,
                                if (businessProfile.mode == com.lankapos.app.core.BusinessWorkspaceMode.RETAIL) s.invoices else terms.billsLabel,
                                BrandBlue,
                                BrandBlueSoft
                            ) { onNavigate(MoreRoute.BILLS) }
                        }
                        if (terms.showSuppliers) {
                            HubRow(Icons.Default.LocalShipping, s.suppliers, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.SUPPLIERS) }
                        }
                        if (terms.showCashDrawer) {
                            HubRow(Icons.Default.AccountBalanceWallet, s.cashDrawer, if (openShiftActive) EmeraldPay else BrandBlue, if (openShiftActive) EmeraldBg else BrandBlueSoft) { onNavigate(MoreRoute.DRAWER) }
                        }
                        HubRow(Icons.Default.Assessment, s.reports, BrandBlue, BrandBlueSoft, showDivider = false) { onNavigate(MoreRoute.REPORTS) }
                    }
                }
            }
        }
        item {
            PosCard {
                Column {
                    if (!businessProfile.isManufacturingErpMode) {
                        HubRow(
                            Icons.Default.Store,
                            if (businessProfile.isCompanyAttendanceMode) s.branchesLocations else s.branches,
                            BrandBlue,
                            BrandBlueSoft
                        ) { onNavigate(MoreRoute.BRANCHES) }
                        if (terms.showBatchesExpiry) {
                            HubRow(Icons.Default.EventAvailable, s.batches, AmberWarn, AmberBg) { onNavigate(MoreRoute.BATCHES) }
                        }
                        if (terms.showBarcodeSystem) {
                            HubRow(
                                Icons.Default.QrCode2,
                                if (businessProfile.isTuitionMode) terms.barcodeMenuLabel else s.barcodeLabels,
                                EmeraldPay,
                                EmeraldBg
                            ) { onNavigate(MoreRoute.BARCODE_PRINT) }
                        }
                        if (terms.showReceiptPrinter) {
                            HubRow(Icons.Default.Palette, s.receiptDesign, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.RECEIPT_DESIGN) }
                            HubRow(Icons.Default.Print, s.printerSetup, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.PRINTER) }
                        }
                    }
                    HubRow(
                        Icons.Default.Group,
                        if (businessProfile.isCompanyAttendanceMode || businessProfile.isManufacturingErpMode) s.appUsersPinRoles else s.staffRoles,
                        BrandBlue,
                        BrandBlueSoft
                    ) { onNavigate(MoreRoute.STAFF) }
                    HubRow(Icons.Default.Business, "${s.businessProfiles} (${businessProfile.iconEmoji})", BrandBlue, BrandBlueSoft, showDivider = false) { onNavigate(MoreRoute.BUSINESSES) }
                }
            }
        }
        item {
            PosCard {
                Column {
                    HubRow(Icons.Default.CloudSync, "${s.cloudSync}${if (pendingSyncCount > 0) " ($pendingSyncCount)" else ""}", EmeraldPay, EmeraldBg) { onNavigate(MoreRoute.CLOUD) }
                    HubRow(Icons.Default.Lock, s.lockScreen, BrandBlue, BrandBlueSoft) { onLockNow() }
                    HubRow(Icons.Default.Speed, s.systemStatus, EmeraldPay, EmeraldBg) { onNavigate(MoreRoute.STATUS) }
                    HubRow(Icons.Default.Settings, s.appSettings, BrandBlue, BrandBlueSoft, showDivider = false) { onNavigate(MoreRoute.SETTINGS) }
                }
            }
        }
        item {
            Text(
                when {
                    businessProfile.isManufacturingErpMode -> "BILLQIVA v${BuildConfig.VERSION_NAME} • Manufacturing ERP"
                    businessProfile.isCompanyAttendanceMode -> "BILLQIVA v${BuildConfig.VERSION_NAME} • Company Attendance"
                    else -> "BILLQIVA v${BuildConfig.VERSION_NAME} • Smart POS & Billing"
                },
                style = MaterialTheme.typography.labelSmall,
                color = InkSubtle,
                modifier = Modifier.padding(4.dp)
            )
        }
    }

    if (askSignOut && currentUser != null) {
        SignOutConfirmDialog(
            email = currentUser.email,
            onConfirm = { askSignOut = false; onSignOut() },
            onDismiss = { askSignOut = false }
        )
    }
}

@Composable
private fun HubRow(icon: ImageVector, title: String, fg: Color, bg: Color, showDivider: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(bg, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Icon(Icons.Default.ChevronRight, null, tint = InkSubtle)
            }
            if (showDivider) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), modifier = Modifier.padding(start = 64.dp, end = 12.dp))
        }
    }
}
