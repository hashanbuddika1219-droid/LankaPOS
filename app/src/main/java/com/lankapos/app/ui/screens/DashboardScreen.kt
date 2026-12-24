package com.lankapos.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.CashDrawerSessionEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.DashboardSummary

@Composable
fun DashboardScreen(
    shop: ShopEntity,
    summary: DashboardSummary,
    openSession: CashDrawerSessionEntity?,
    activeCashier: String,
    pendingSyncCount: Int,
    onStartBilling: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenSync: () -> Unit
) {
    val s = LocalAppStrings.current
    val cur = shop.currency
    var showProfit by remember { mutableStateOf(false) }

    val drawerCash = remember(openSession, summary.cashSalesCents, summary.todayExpensesCents) {
        val base = openSession?.openingCashCents ?: 0L
        val cashIn = openSession?.cashInCents ?: 0L
        val cashOut = openSession?.cashOutCents ?: 0L
        (base + summary.cashSalesCents + cashIn - cashOut - (openSession?.refundCents ?: 0L)).coerceAtLeast(0L)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val logoBmp = remember(shop.logoPath) { if (shop.logoPath.isNotBlank()) MediaStoreHelper.loadBitmap(shop.logoPath) else null }
                    if (logoBmp != null) {
                        Image(
                            bitmap = logoBmp.asImageBitmap(),
                            contentDescription = shop.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(shop.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(activeCashier, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StatusBadge(
                                text = if (pendingSyncCount > 0) "$pendingSyncCount ${s.pendingSync}" else s.offlineMode,
                                fg = if (pendingSyncCount > 0) AmberWarn else EmeraldPay,
                                bg = if (pendingSyncCount > 0) AmberBg else EmeraldBg
                            )
                        }
                    }
                }
                Row {
                    IconButton(onClick = onOpenSync) { Icon(Icons.Default.CloudSync, "Sync", tint = MaterialTheme.colorScheme.primary) }
                    IconButton(onClick = onOpenLock) { Icon(Icons.Default.Lock, "Lock", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                            HeroMiniStat("Cash", Money.formatPlain(summary.cashSalesCents))
                            HeroMiniStat("Card", Money.formatPlain(summary.cardSalesCents))
                            HeroMiniStat("Credit", Money.formatPlain(summary.creditSalesCents))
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
                    Text(s.startBilling, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1)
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

        // Quick 4-tile shortcuts
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickShortcut(Icons.Default.Inventory2, s.navInventory, Modifier.weight(1f), onOpenInventory)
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
                        Text(s.cashInHand, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            Money.format(drawerCash, cur),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum")
                        )
                    }
                    StatusBadge(
                        text = if (openSession != null) "Shift Open" else "Closed",
                        fg = if (openSession != null) EmeraldPay else InkMuted,
                        bg = if (openSession != null) EmeraldBg else InputBgLight
                    )
                }
            }
        }

        // Alerts Row
        if (summary.lowStockCount > 0 || summary.outOfStockCount > 0 || summary.expiredCount > 0 || summary.expiringCount > 0) {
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

        // Receivables & Payables
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosCard(modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.creditDue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Money.format(summary.customerDueCents, cur), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = if (summary.customerDueCents > 0) RoseDanger else InkDark)
                    }
                }
                PosCard(modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.supplierDue, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Money.format(summary.supplierDueCents, cur), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = if (summary.supplierDueCents > 0) AmberWarn else InkDark)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMiniStat(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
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
