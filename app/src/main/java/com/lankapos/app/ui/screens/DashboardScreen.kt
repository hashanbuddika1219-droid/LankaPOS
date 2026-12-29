package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import com.lankapos.app.R
import com.lankapos.app.core.AppUpdateInfo
import com.lankapos.app.core.Money
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.local.CashDrawerSessionEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.DashboardUpdateBanner
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.rememberCachedBitmap
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
import com.lankapos.app.ui.viewmodel.DashboardSummary

@Composable
fun DashboardScreen(
    shop: ShopEntity,
    businessProfile: com.lankapos.app.core.BusinessTypeProfile = com.lankapos.app.core.BusinessProfileCatalog.DEFAULT_PROFILE,
    summary: DashboardSummary,
    openSession: CashDrawerSessionEntity?,
    activeCashier: String,
    currentUser: CloudUserInfo?,
    isSuperAdmin: Boolean,
    activeRepCode: String = "",
    globalBanner: String,
    adminNotice: String,
    availableUpdate: AppUpdateInfo?,
    syncState: CloudSyncState,
    pendingSyncCount: Int,
    lastSyncMs: Long,
    onStartBilling: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenCustomers: () -> Unit,
    onOpenSuppliers: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenBusinessProfiles: () -> Unit = {},
    onOpenLock: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onOpenRepPortal: () -> Unit = {},
    onOpenUpdate: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit
) {
    val s = LocalAppStrings.current
    val cur = shop.currency
    var showProfit by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }

    // Matches Cash Drawer screen formula exactly when shift is open
    val drawerCash = remember(openSession, summary.cashSalesCents) {
        if (openSession != null) {
            (openSession.openingCashCents + openSession.cashSalesCents + openSession.cashInCents - openSession.cashOutCents - openSession.refundCents)
                .coerceAtLeast(0L)
        } else {
            summary.cashSalesCents.coerceAtLeast(0L)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header with BILLQIVA/Shop Logo, Owner Admin shortcut (strictly owner-only), and Sign In / Account Avatar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val logoBmp = rememberCachedBitmap(shop.logoPath, maxPx = 140)
                    if (logoBmp != null) {
                        Image(
                            bitmap = logoBmp.asImageBitmap(),
                            contentDescription = shop.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                        )
                    } else {
                        Image(
                            painter = painterResource(R.drawable.zelvo_logo),
                            contentDescription = "BILLQIVA",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(shop.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Surface(
                                onClick = onOpenBusinessProfiles,
                                color = BrandBlueSoft,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    "${businessProfile.iconEmoji} ${businessProfile.displayName}",
                                    color = BrandBlueDark,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            val badgeText = when {
                                syncState is CloudSyncState.Syncing -> "Syncing..."
                                currentUser != null && pendingSyncCount > 0 -> "$pendingSyncCount ${s.pendingSync}"
                                currentUser != null -> s.synced
                                else -> s.offlineMode
                            }
                            StatusBadge(
                                text = badgeText,
                                fg = if (pendingSyncCount > 0 && currentUser != null) AmberWarn else EmeraldPay,
                                bg = if (pendingSyncCount > 0 && currentUser != null) AmberBg else EmeraldBg
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isSuperAdmin) {
                        Surface(
                            onClick = onOpenAdminPanel,
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF0F172A)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AdminPanelSettings, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(15.dp))
                                Text("Admin", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1)
                            }
                        }
                    }
                    if (activeRepCode.isNotBlank()) {
                        Surface(
                            onClick = onOpenRepPortal,
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF065F46)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Badge, null, tint = Color(0xFFA7F3D0), modifier = Modifier.size(14.dp))
                                Text("#$activeRepCode", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1)
                            }
                        }
                    }
                    if (currentUser != null) {
                        Surface(
                            onClick = { showAccountSheet = true },
                            shape = RoundedCornerShape(999.dp),
                            color = BrandBlueSoft,
                            border = BorderStroke(1.dp, BrandBlueTint)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(Modifier.size(26.dp).background(BrandBlue, CircleShape), contentAlignment = Alignment.Center) {
                                    Text(currentUser.initial, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                if (!isSuperAdmin && activeRepCode.isBlank()) {
                                    Text(
                                        currentUser.label.take(10),
                                        color = BrandBlueDark,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            onClick = onOpenSignIn,
                            shape = RoundedCornerShape(999.dp),
                            color = BrandBlue
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Login, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Text(s.signIn, color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                            }
                        }
                    }
                    IconButton(onClick = onOpenLock, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Lock, "Lock", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // In-App Auto-Update Banner (shown when a newer verified BILLQIVA release is ready)
        if (availableUpdate != null) {
            item {
                DashboardUpdateBanner(info = availableUpdate, onOpenUpdate = onOpenUpdate)
            }
        }

        // Optional Global Broadcast Banner or Direct Admin Notice to this shop
        if (globalBanner.isNotBlank() || adminNotice.isNotBlank()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (globalBanner.isNotBlank()) {
                        Surface(color = BrandBlueSoft, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, BrandBlueTint), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Campaign, null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                                Text(globalBanner, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = BrandBlueDark, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    if (adminNotice.isNotBlank()) {
                        Surface(color = AmberBg, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.NotificationsActive, null, tint = AmberWarn, modifier = Modifier.size(20.dp))
                                Text(adminNotice, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF92400E), modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Clean Blue Hero KPI Card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(BrandBlueDark, BrandBlue)))
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !showProfit,
                                    onClick = { showProfit = false },
                                    label = { Text(s.todaySales, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = BrandBlueDark,
                                        containerColor = Color.White.copy(alpha = 0.16f),
                                        labelColor = Color.White
                                    ),
                                    border = null
                                )
                                FilterChip(
                                    selected = showProfit,
                                    onClick = { showProfit = true },
                                    label = { Text(s.netProfit, fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = BrandBlueDark,
                                        containerColor = Color.White.copy(alpha = 0.16f),
                                        labelColor = Color.White
                                    ),
                                    border = null
                                )
                            }
                            Text("${summary.todayBills} ${s.billsCount}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                        }

                        Text(
                            text = if (showProfit) Money.format(summary.todayProfitCents - summary.todayExpensesCents, cur)
                            else Money.format(summary.todaySalesCents, cur),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum",
                                fontSize = 32.sp
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            HeroMiniStat(s.cash, Money.formatPlain(summary.cashSalesCents))
                            HeroMiniStat(s.card, Money.formatPlain(summary.cardSalesCents))
                            HeroMiniStat(s.bank, Money.formatPlain(summary.bankSalesCents))
                            HeroMiniStat(s.credit, Money.formatPlain(summary.creditSalesCents))
                        }
                    }
                }
            }
        }

        // Giant Rush-Hour Actions
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onStartBilling,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.4f).height(58.dp)
                ) {
                    Icon(Icons.Default.PointOfSale, null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (businessProfile.mode == com.lankapos.app.core.BusinessWorkspaceMode.RETAIL && businessProfile.id != "PHARMACY") s.startBilling else businessProfile.terminology.primaryActionLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onOpenScanner,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(58.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Scan", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
        }

        // Quick 4-tile shortcuts (unique high-frequency routes not on bottom nav)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickShortcut(
                    Icons.AutoMirrored.Filled.ReceiptLong,
                    if (businessProfile.mode == com.lankapos.app.core.BusinessWorkspaceMode.RETAIL) s.billsCount else businessProfile.terminology.billsLabel,
                    Modifier.weight(1f),
                    onOpenBills
                )
                QuickShortcut(Icons.Default.AccountBalanceWallet, "Drawer", Modifier.weight(1f), onOpenDrawer)
                QuickShortcut(Icons.Default.MoneyOff, s.expenses, Modifier.weight(1f), onOpenExpenses)
                QuickShortcut(Icons.Default.Assessment, "Reports", Modifier.weight(1f), onOpenReports)
            }
        }

        // Cash Drawer Card
        item {
            PosCard(onClick = onOpenDrawer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            if (openSession != null) s.cashInHand else "${s.cashInHand} (Today Cash)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            Money.format(drawerCash, cur),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum")
                        )
                    }
                    StatusBadge(
                        text = if (openSession != null) s.shiftOpen else s.shiftClosed,
                        fg = if (openSession != null) EmeraldPay else MaterialTheme.colorScheme.onSurfaceVariant,
                        bg = if (openSession != null) EmeraldBg else MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }

        // Alerts Row (shown for businesses that track physical stock/expiry)
        if (businessProfile.terminology.showStockAlerts && (summary.lowStockCount > 0 || summary.outOfStockCount > 0 || summary.expiredCount > 0 || summary.expiringCount > 0)) {
            item {
                PosCard(onClick = onOpenInventory, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Attention Needed", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (summary.outOfStockCount > 0) StatusBadge("${summary.outOfStockCount} Out", RoseDanger, RoseBg)
                            if (summary.lowStockCount > 0) StatusBadge("${summary.lowStockCount} Low", AmberWarn, AmberBg)
                            if (summary.expiredCount > 0) StatusBadge("${summary.expiredCount} Expired", RoseDanger, RoseBg)
                            if (summary.expiringCount > 0) StatusBadge("${summary.expiringCount} Expiring", AmberWarn, AmberBg)
                        }
                    }
                }
            }
        }

        // 7-day sales bar chart
        if (summary.weeklySalesCents.isNotEmpty()) {
            item {
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Last 7 Days Sales", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Text("${summary.productCount} products", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val maxVal = summary.weeklySalesCents.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                        Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
                            val count = summary.weeklySalesCents.size
                            val slotW = size.width / count
                            val barW = slotW * 0.56f
                            summary.weeklySalesCents.forEachIndexed { i, (_, value) ->
                                val h = (value.toFloat() / maxVal.toFloat()) * (size.height - 6f)
                                val x = i * slotW + (slotW - barW) / 2f
                                drawRoundRect(
                                    color = BrandBlueTint,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barW, size.height),
                                    cornerRadius = CornerRadius(10f, 10f)
                                )
                                if (h > 2f) {
                                    drawRoundRect(
                                        color = BrandBlue,
                                        topLeft = Offset(x, size.height - h),
                                        size = Size(barW, h),
                                        cornerRadius = CornerRadius(10f, 10f)
                                    )
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            summary.weeklySalesCents.forEach { (label, _) ->
                                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // Clickable Receivables & Payables (dark-mode safe colors)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosCard(onClick = onOpenCustomers, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.creditDue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            Money.format(summary.customerDueCents, cur),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = if (summary.customerDueCents > 0) RoseDanger else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                PosCard(onClick = onOpenSuppliers, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.supplierDue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            Money.format(summary.supplierDueCents, cur),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = if (summary.supplierDueCents > 0) AmberWarn else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    if (showAccountSheet && currentUser != null) {
        AccountQuickSheet(
            user = currentUser,
            syncState = syncState,
            pendingCount = pendingSyncCount,
            lastSyncMs = lastSyncMs,
            onSyncNow = onSyncNow,
            onOpenCloudScreen = onOpenSync,
            onSignOut = onSignOut,
            onDismiss = { showAccountSheet = false }
        )
    }
}

@Composable
private fun HeroMiniStat(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

@Composable
private fun QuickShortcut(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    PosCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(36.dp).background(BrandBlueSoft, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = BrandBlue, modifier = Modifier.size(19.dp))
            }
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
