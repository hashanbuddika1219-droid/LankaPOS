package com.lankapos.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lankapos.app.BuildConfig
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.theme.*

enum class MoreRoute {
    HUB, BILLS, SUPPLIERS, DRAWER, REPORTS, BRANCHES, BATCHES,
    RECEIPT_DESIGN, PRINTER, STAFF, BUSINESSES, CLOUD, SETTINGS, STATUS
}

@Composable
fun MoreHubScreen(
    shopName: String,
    activeCashier: String,
    openShiftActive: Boolean,
    pendingSyncCount: Int,
    onNavigate: (MoreRoute) -> Unit,
    onLockNow: () -> Unit
) {
    val s = LocalAppStrings.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text(s.navMore, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                Text("$shopName • $activeCashier", style = MaterialTheme.typography.labelMedium, color = InkSubtle)
            }
        }
        item {
            PosCard {
                Column {
                    HubRow(Icons.AutoMirrored.Filled.ReceiptLong, s.invoices, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.BILLS) }
                    HubRow(Icons.Default.LocalShipping, s.suppliers, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.SUPPLIERS) }
                    HubRow(Icons.Default.AccountBalanceWallet, s.cashDrawer, if (openShiftActive) EmeraldPay else BrandBlue, if (openShiftActive) EmeraldBg else BrandBlueSoft) { onNavigate(MoreRoute.DRAWER) }
                    HubRow(Icons.Default.Assessment, s.reports, BrandBlue, BrandBlueSoft, showDivider = false) { onNavigate(MoreRoute.REPORTS) }
                }
            }
        }
        item {
            PosCard {
                Column {
                    HubRow(Icons.Default.Store, s.branches, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.BRANCHES) }
                    HubRow(Icons.Default.EventAvailable, s.batches, AmberWarn, AmberBg) { onNavigate(MoreRoute.BATCHES) }
                    HubRow(Icons.Default.Palette, "Receipt & Logo Design", BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.RECEIPT_DESIGN) }
                    HubRow(Icons.Default.Print, s.printerSetup, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.PRINTER) }
                    HubRow(Icons.Default.Group, s.staffRoles, BrandBlue, BrandBlueSoft) { onNavigate(MoreRoute.STAFF) }
                    HubRow(Icons.Default.Business, s.businessProfiles, BrandBlue, BrandBlueSoft, showDivider = false) { onNavigate(MoreRoute.BUSINESSES) }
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
            Text("LankaPOS v${BuildConfig.VERSION_NAME} • Offline-First Room SQLite", style = MaterialTheme.typography.labelSmall, color = InkSubtle, modifier = Modifier.padding(4.dp))
        }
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
