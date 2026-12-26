package com.lankapos.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.R
import com.lankapos.app.core.Money
import com.lankapos.app.data.cloud.GlobalAppConfig
import com.lankapos.app.data.cloud.OwnerAdminConfig
import com.lankapos.app.data.cloud.RegisteredShopInfo
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
import kotlinx.coroutines.delay

private fun formatRelativeTime(epochMs: Long, nowMs: Long): String {
    if (epochMs <= 0L) return "Never"
    val diffSec = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86400L -> "${diffSec / 3600L}h ago"
        diffSec < 86400L * 30L -> "${diffSec / 86400L}d ago"
        else -> Money.formatDate(epochMs)
    }
}

/**
 * Full-screen Gate shown to any non-owner shop that is SUSPENDED, PENDING approval, EXPIRED, or during Maintenance Mode.
 * Unlocks automatically in real time as soon as the Owner taps Activate in the Admin Panel!
 */
private data class GateStyle(
    val accent: Color,
    val badgeBg: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val titleEn: String,
    val titleSi: String,
    val defaultBody: String
)

@Composable
fun AccountAccessGateScreen(
    mode: String, // SUSPENDED, PENDING, EXPIRED, MAINTENANCE
    email: String,
    reason: String,
    expiresAt: Long?,
    supportPhone: String,
    supportEmail: String,
    onRefreshStatus: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val style = when (mode) {
        "PENDING" -> GateStyle(
            AmberWarn, AmberBg, Icons.Default.HourglassTop,
            "Waiting for Admin Approval",
            "Admin අනුමැතිය බලාපොරොත්තුවෙන්",
            "ඔබගේ ZELVO ගිණුම ලියාපදිංචි වී ඇත. App අයිතිකරු විසින් Activate කළ වහාම මෙම පිටුව ඉබේම විවෘත වේ."
        )
        "EXPIRED" -> GateStyle(
            RoseDanger, RoseBg, Icons.Default.EventBusy,
            "Subscription Expired",
            "ගිණුමේ කාලය අවසන් වී ඇත",
            "ඔබගේ ZELVO ශොප් ගිණුමේ වලංගු කාලය (${Money.formatDate(expiresAt)}) අවසන් වී ඇත. නැවත Activate කර ගැනීමට Admin සම්බන්ධ කරගන්න."
        )
        "MAINTENANCE" -> GateStyle(
            BrandBlue, BrandBlueSoft, Icons.Default.BuildCircle,
            "System Maintenance",
            "පද්ධති නඩත්තු කටයුතු සිදුවේ",
            "ZELVO පද්ධතිය යාවත්කාලීන කරමින් පවතී. කරුණාකර සුළු වේලාවකින් නැවත උත්සාහ කරන්න."
        )
        else -> GateStyle(
            RoseDanger, RoseBg, Icons.Default.Block,
            "Shop Account Deactivated",
            "ශොප් ගිණුම අක්‍රිය (Deactivate) කර ඇත",
            "ඔබගේ ZELVO ශොප් ගිණුම Admin විසින් තාවකාලිකව අක්‍රිය කර ඇත. නැවත සක්‍රිය කර ගැනීමට පහත Admin අංකය/ඊමේල් හරහා සම්බන්ධ වන්න."
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(R.drawable.zelvo_logo),
                contentDescription = "ZELVO",
                modifier = Modifier.size(88.dp).clip(RoundedCornerShape(20.dp))
            )
            Spacer(Modifier.height(14.dp))
            Surface(color = style.badgeBg, shape = CircleShape) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    Icon(style.icon, null, tint = style.accent, modifier = Modifier.size(30.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                style.titleEn,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                textAlign = TextAlign.Center
            )
            Text(
                style.titleSi,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = style.accent,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        reason.ifBlank { style.defaultBody },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (email.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        Text(
                            "Account: $email",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSubtle,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ZELVO Owner Support", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "Email: ${supportEmail.ifBlank { OwnerAdminConfig.OWNER_EMAIL }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (supportPhone.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$supportPhone"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(i)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Call, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Call Admin: $supportPhone", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onRefreshStatus,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Check Status Again", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSignOut,
                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Super Admin Panel — exclusively accessible when signed in as `hashanbuddika1219@gmail.com`.
 * Monitors all registered shops + live online presence, activates/deactivates shops with 1 tap,
 * manages subscription plans/expiry/notices/cloud sync/force sign-out, and controls app-wide settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerAdminPanelScreen(
    currentUser: CloudUserInfo?,
    shops: List<RegisteredShopInfo>,
    globalConfig: GlobalAppConfig,
    isLoading: Boolean,
    errorMessage: String?,
    onStartWatch: () -> Unit,
    onStopWatch: () -> Unit,
    onQuickSetStatus: (RegisteredShopInfo, String, String) -> Unit,
    onUpdateShop: (RegisteredShopInfo, String, String, Long?, String, String, String, Boolean, Boolean) -> Unit,
    onDeleteShop: (RegisteredShopInfo) -> Unit,
    onSaveGlobalConfig: (GlobalAppConfig) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isOwner = OwnerAdminConfig.isSuperAdminEmail(currentUser?.email)

    if (!isOwner) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            TopBarHeader("Admin Panel", onBack)
            EmptyBox(
                icon = Icons.Default.AdminPanelSettings,
                title = "Owner Access Only",
                subtitle = "This control center is strictly restricted to the ZELVO owner account."
            )
        }
        return
    }

    DisposableEffect(Unit) {
        onStartWatch()
        onDispose { onStopWatch() }
    }

    // Live 30s ticker so "Online now" and "Xm ago" update automatically
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    var sectionTab by remember { mutableIntStateOf(0) } // 0=Shops, 1=Global Controls
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Online, 2=Active, 3=Pending, 4=Suspended, 5=Expired, 6=Outdated
    var search by remember { mutableStateOf("") }
    var manageTarget by remember { mutableStateOf<RegisteredShopInfo?>(null) }
    var deactivateTarget by remember { mutableStateOf<RegisteredShopInfo?>(null) }

    val latestVer = com.lankapos.app.BuildConfig.VERSION_NAME
    fun isShopOutdated(sh: RegisteredShopInfo): Boolean {
        val v = sh.appVersion.trim()
        if (v.isBlank()) return true
        return com.lankapos.app.core.AppUpdateUtils.compareVersions(v, latestVer) < 0
    }

    val onlineCount = remember(shops, nowMs) { shops.count { it.isCurrentlyOnline(nowMs) } }
    val activeCount = remember(shops, nowMs) { shops.count { it.status == "ACTIVE" && !it.isExpired(nowMs) } }
    val pendingCount = remember(shops) { shops.count { it.status == "PENDING" } }
    val suspendedCount = remember(shops) { shops.count { it.status == "SUSPENDED" } }
    val expiredCount = remember(shops, nowMs) { shops.count { it.isExpired(nowMs) } }
    val outdatedCount = remember(shops) { shops.count { isShopOutdated(it) } }
    val upToDateCount = (shops.size - outdatedCount).coerceAtLeast(0)
    val totalProducts = remember(shops) { shops.sumOf { it.productCount } }
    val totalTodaySales = remember(shops) { shops.sumOf { it.todaySalesCents } }

    val filteredShops = remember(shops, search, filterTab, nowMs) {
        val q = search.trim()
        shops.filter { sh ->
            val fOk = when (filterTab) {
                1 -> sh.isCurrentlyOnline(nowMs)
                2 -> sh.status == "ACTIVE" && !sh.isExpired(nowMs)
                3 -> sh.status == "PENDING"
                4 -> sh.status == "SUSPENDED"
                5 -> sh.isExpired(nowMs)
                6 -> isShopOutdated(sh)
                else -> true
            }
            val qOk = q.isEmpty() ||
                sh.shopName.contains(q, true) ||
                sh.email.contains(q, true) ||
                sh.phone.contains(q, true) ||
                sh.displayName.contains(q, true) ||
                sh.deviceModel.contains(q, true) ||
                sh.appVersion.contains(q, true)
            fOk && qOk
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("ZELVO Owner Admin", onBack, actions = {
            Surface(color = EmeraldBg, shape = RoundedCornerShape(999.dp)) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(8.dp).background(EmeraldPay, CircleShape))
                    Text("$onlineCount Online", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = EmeraldPay)
                }
            }
            Spacer(Modifier.width(8.dp))
        })

        // Top Mode Switcher: Shops vs App-Wide Global Controls
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PosChip("Shops (${shops.size})", sectionTab == 0, { sectionTab = 0 }, modifier = Modifier.weight(1f))
                PosChip("Updates & Controls", sectionTab == 1, { sectionTab = 1 }, modifier = Modifier.weight(1f))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))

        if (sectionTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Hero Owner Summary Card
                item {
                    Surface(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.linearGradient(listOf(Color(0xFF0F172A), BrandBlueDark, BrandBlue)))
                                .padding(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Image(
                                        painter = painterResource(R.drawable.zelvo_logo),
                                        contentDescription = "ZELVO",
                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text("ZELVO Super Admin", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                        Text(
                                            currentUser?.email.orEmpty(),
                                            color = Color.White.copy(alpha = 0.85f),
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp)) {
                                        Text(
                                            if (globalConfig.requireApprovalForNewShops) "Manual Approve" else "Auto Approve",
                                            color = Color.White,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    AdminHeroStat("Registered", "${shops.size}")
                                    AdminHeroStat("Online Now", "$onlineCount", Color(0xFF4ADE80))
                                    AdminHeroStat("v$latestVer+", "$upToDateCount", Color(0xFF93C5FD))
                                    AdminHeroStat("Outdated", "$outdatedCount", if (outdatedCount > 0) Color(0xFFFDE68A) else Color.White)
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("All Shops Stock: $totalProducts items", color = Color.White.copy(alpha = 0.88f), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Today: ${Money.format(totalTodaySales, "LKR")}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }

                // Error Banner (if Firestore rejects e.g. unverified password login)
                if (!errorMessage.isNullOrBlank()) {
                    item {
                        Surface(color = RoseBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Admin Connection Notice", color = RoseDanger, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(errorMessage, color = RoseDanger, fontSize = 12.sp)
                                Text(
                                    "Tip: Sign in using 'Continue with Google' with hashanbuddika1219@gmail.com so your email is verified.",
                                    color = InkMuted, fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                // Search & Status Filter Chips
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search shop name, email, phone, version...") },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                            trailingIcon = if (search.isNotEmpty()) {
                                { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") } }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val chips = listOf(
                                "All (${shops.size})",
                                "Online ($onlineCount)",
                                "Active ($activeCount)",
                                "Pending ($pendingCount)",
                                "Suspended ($suspendedCount)",
                                "Expired ($expiredCount)",
                                "Outdated ($outdatedCount)"
                            )
                            chips.forEachIndexed { idx, label ->
                                item { PosChip(label, filterTab == idx, { filterTab = idx }) }
                            }
                        }
                    }
                }

                if (isLoading && shops.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = BrandBlue)
                        }
                    }
                } else if (filteredShops.isEmpty()) {
                    item {
                        EmptyBox(
                            icon = Icons.Default.Storefront,
                            title = "No matching shops",
                            subtitle = if (shops.isEmpty()) "When shops sign in to ZELVO, they appear here live." else "Try another search or filter tab."
                        )
                    }
                } else {
                    items(filteredShops, key = { it.uid }) { sh ->
                        val online = sh.isCurrentlyOnline(nowMs)
                        val expired = sh.isExpired(nowMs)
                        val outdated = isShopOutdated(sh)
                        val isSelf = sh.uid == currentUser?.uid
                        val (stLabel, stFg, stBg) = when {
                            sh.status == "SUSPENDED" -> Triple("SUSPENDED", RoseDanger, RoseBg)
                            sh.status == "PENDING" -> Triple("PENDING", AmberWarn, AmberBg)
                            expired -> Triple("EXPIRED", RoseDanger, RoseBg)
                            else -> Triple("ACTIVE", EmeraldPay, EmeraldBg)
                        }

                        PosCard(
                            borderColor = when {
                                sh.status == "SUSPENDED" -> RoseDanger.copy(alpha = 0.45f)
                                online -> EmeraldPay.copy(alpha = 0.55f)
                                else -> null
                            }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Row 1: Online dot + Shop Name + Version & Status Badges
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        Modifier
                                            .size(11.dp)
                                            .background(if (online) EmeraldPay else Color(0xFF94A3B8), CircleShape)
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                sh.shopName.ifBlank { "Unnamed Shop" },
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (isSelf) {
                                                StatusBadge("OWNER", BrandBlue, BrandBlueSoft)
                                            }
                                        }
                                        Text(
                                            buildString {
                                                append(if (online) "Online now" else "Last seen ${formatRelativeTime(sh.lastSeenAt, nowMs)}")
                                                if (sh.deviceModel.isNotBlank()) append(" • ${sh.deviceModel}")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (online) EmeraldPay else InkSubtle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (sh.appVersion.isNotBlank()) {
                                            StatusBadge(
                                                text = if (outdated) "v${sh.appVersion} Old" else "v${sh.appVersion} ✓",
                                                fg = if (outdated) AmberWarn else EmeraldPay,
                                                bg = if (outdated) AmberBg else EmeraldBg
                                            )
                                        }
                                        StatusBadge(stLabel, stFg, stBg)
                                    }
                                }

                                // Row 2: Owner Email & Phone
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        sh.email.ifBlank { sh.uid },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (sh.phone.isNotBlank()) {
                                        Text(sh.phone, style = MaterialTheme.typography.labelSmall, color = BrandBlue, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Row 3: Telemetry Metrics
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Stock: ${sh.productCount}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text("Bills: ${sh.salesCount}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text("Today: ${Money.formatPlain(sh.todaySalesCents)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                        Text(
                                            buildString {
                                                append(sh.plan)
                                                if (sh.expiresAt != null && sh.expiresAt > 0L) append(" • ${Money.formatDate(sh.expiresAt)}")
                                            },
                                            fontSize = 11.sp,
                                            color = if (expired) RoseDanger else InkSubtle,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }

                                if (sh.suspendedReason.isNotBlank()) {
                                    Text("Reason: ${sh.suspendedReason}", fontSize = 11.5.sp, color = RoseDanger)
                                }
                                if (sh.adminNotice.isNotBlank()) {
                                    Text("Notice sent: ${sh.adminNotice}", fontSize = 11.5.sp, color = BrandBlue)
                                }
                                if (!sh.cloudSyncAllowed) {
                                    Text("Cloud Sync: Disabled by Admin", fontSize = 11.sp, color = AmberWarn, fontWeight = FontWeight.Bold)
                                }

                                // Row 4: 1-Tap Activate / Deactivate + Full Control
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!isSelf) {
                                        if (sh.status == "ACTIVE") {
                                            OutlinedButton(
                                                onClick = { deactivateTarget = sh },
                                                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.7f)),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f).height(40.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp)
                                            ) {
                                                Icon(Icons.Default.Block, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Deactivate", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        } else {
                                            Button(
                                                onClick = { onQuickSetStatus(sh, "ACTIVE", "") },
                                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f).height(40.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp)
                                            ) {
                                                Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Activate", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { manageTarget = sh },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f).height(40.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Full Control", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    if (sh.phone.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:${sh.phone}"))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }
                                            },
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(Icons.Default.Call, "Call", tint = BrandBlue)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // TAB 1: Fleet Auto-Update & Global App-Wide Owner Controls
            var requireApproval by remember(globalConfig) { mutableStateOf(globalConfig.requireApprovalForNewShops) }
            var maintMode by remember(globalConfig) { mutableStateOf(globalConfig.maintenanceMode) }
            var maintMsg by remember(globalConfig) { mutableStateOf(globalConfig.maintenanceMessage) }
            var banner by remember(globalConfig) { mutableStateOf(globalConfig.globalBanner) }
            var supportPhone by remember(globalConfig) { mutableStateOf(globalConfig.ownerSupportPhone) }
            var supportEmail by remember(globalConfig) { mutableStateOf(globalConfig.ownerSupportEmail.ifBlank { OwnerAdminConfig.OWNER_EMAIL }) }
            var minVersion by remember(globalConfig) { mutableStateOf(globalConfig.minAppVersion) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Dedicated Fleet Auto-Update Control Card (100+ Shops!)
                PosCard(borderColor = BrandBlue.copy(alpha = 0.45f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Fleet Auto-Update Control", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, color = BrandBlueDark)
                            StatusBadge("$upToDateCount/${shops.size} Updated", EmeraldPay, EmeraldBg)
                        }
                        Text(
                            "අලුත් ZELVO release එකක් දාපු ගමන් කඩ 100+ ඔක්කොටම ඉබේම In-App Update popup එක එනවා (Data 100% safe!). පහත Force Update version එක දැම්මොත් පරණ version තියෙන කඩවලට update කිරීම අනිවාර්ය වේ.",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkMuted
                        )
                        OutlinedTextField(
                            value = minVersion,
                            onValueChange = { minVersion = it },
                            label = { Text("Minimum Required Version (Force Update)") },
                            placeholder = { Text("Empty = Optional • e.g. $latestVer") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PosChip("Off (Optional)", minVersion.isBlank(), { minVersion = "" })
                            PosChip("Force v$latestVer+", minVersion.trim() == latestVer, { minVersion = latestVer })
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        Text("Permanent New-Shop Download Link (Always Latest APK):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Surface(color = BrandBlueSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                com.lankapos.app.core.AppUpdateManager.PERMANENT_DOWNLOAD_URL,
                                fontSize = 11.5.sp,
                                color = BrandBlueDark,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "ZELVO POS Android App (Latest Official APK):\n${com.lankapos.app.core.AppUpdateManager.PERMANENT_DOWNLOAD_URL}\n\nZELVO Web / iPhone App:\nhttps://zelvo-pos-opsmiuckhq-as.a.run.app"
                                        )
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share ZELVO Download Link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share Permanent Download Link (WhatsApp)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }

                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("New Shop Registration Control", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Require Admin Approval", fontWeight = FontWeight.Bold)
                                Text(
                                    "ON කළොත් අලුතින් register වන හැම ශොප් එකක්ම ඔයා Activate කරනකම් PENDING වෙලා තියෙනවා.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSubtle
                                )
                            }
                            Switch(checked = requireApproval, onCheckedChange = { requireApproval = it })
                        }
                    }
                }

                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Broadcast Announcement (All Shops)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        OutlinedTextField(
                            value = banner,
                            onValueChange = { banner = it },
                            label = { Text("Global Banner Message (empty = hide)") },
                            placeholder = { Text("e.g. New ZELVO update available!") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Maintenance Mode (Emergency Lock)", fontWeight = FontWeight.ExtraBold, color = if (maintMode) RoseDanger else MaterialTheme.colorScheme.onSurface)
                                Text("Temporarily pauses all non-owner shops with a notice.", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            }
                            Switch(checked = maintMode, onCheckedChange = { maintMode = it })
                        }
                        if (maintMode) {
                            OutlinedTextField(
                                value = maintMsg,
                                onValueChange = { maintMsg = it },
                                label = { Text("Maintenance Message") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Owner Support Contact (Shown on Deactivated Screen)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        OutlinedTextField(
                            value = supportPhone,
                            onValueChange = { supportPhone = it },
                            label = { Text("Owner Phone / WhatsApp Number") },
                            placeholder = { Text("07X-XXXXXXX") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = supportEmail,
                            onValueChange = { supportEmail = it },
                            label = { Text("Owner Support Email") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Button(
                    onClick = {
                        onSaveGlobalConfig(
                            GlobalAppConfig(
                                requireApprovalForNewShops = requireApproval,
                                maintenanceMode = maintMode,
                                maintenanceMessage = maintMsg,
                                globalBanner = banner,
                                ownerSupportPhone = supportPhone,
                                ownerSupportEmail = supportEmail,
                                minAppVersion = minVersion.trim()
                            )
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(Icons.Default.Save, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save Global Controls", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }

    // Quick Deactivate Confirmation Dialog with preset reasons
    deactivateTarget?.let { sh ->
        var reason by remember(sh.uid) { mutableStateOf(sh.suspendedReason.ifBlank { "Account deactivated by admin. Please contact ZELVO support." }) }
        AlertDialog(
            onDismissRequest = { deactivateTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Default.Block, null, tint = RoseDanger) },
            title = { Text("Deactivate ${sh.shopName.ifBlank { sh.email }}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("මෙම ශොප් එකේ ZELVO ඇප් එක වහාම lock වේ.", style = MaterialTheme.typography.bodySmall, color = InkMuted)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Subscription expired", "Payment pending", "Account under review").forEach { preset ->
                            item { PosChip(preset, reason == preset, { reason = preset }) }
                        }
                    }
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason shown to shop") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        onQuickSetStatus(sh, "SUSPENDED", reason)
                        deactivateTarget = null
                    }
                ) { Text("Deactivate Now", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deactivateTarget = null }) { Text("Cancel") } }
        )
    }

    // Full Shop Control Bottom Sheet
    manageTarget?.let { sh ->
        ShopControlBottomSheet(
            shop = sh,
            currentAdminUid = currentUser?.uid.orEmpty(),
            onSave = { status, plan, expiresAt, reason, note, notice, cloudAllowed, forceSignOut ->
                onUpdateShop(sh, status, plan, expiresAt, reason, note, notice, cloudAllowed, forceSignOut)
                manageTarget = null
            },
            onDelete = {
                onDeleteShop(sh)
                manageTarget = null
            },
            onDismiss = { manageTarget = null }
        )
    }
}

@Composable
private fun AdminHeroStat(label: String, value: String, valueColor: Color = Color.White) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShopControlBottomSheet(
    shop: RegisteredShopInfo,
    currentAdminUid: String,
    onSave: (String, String, Long?, String, String, String, Boolean, Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val isSelf = currentAdminUid.isNotBlank() && shop.uid == currentAdminUid
    var status by remember(shop.uid) { mutableStateOf(shop.status) }
    var plan by remember(shop.uid) { mutableStateOf(shop.plan) }
    var expiresAt by remember(shop.uid) { mutableStateOf(shop.expiresAt) }
    var reason by remember(shop.uid) { mutableStateOf(shop.suspendedReason) }
    var note by remember(shop.uid) { mutableStateOf(shop.adminNote) }
    var notice by remember(shop.uid) { mutableStateOf(shop.adminNotice) }
    var cloudAllowed by remember(shop.uid) { mutableStateOf(shop.cloudSyncAllowed) }
    var askForceSignOut by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    val planOptions = remember {
        listOf(
            PosDropdownOption("FREE", "FREE", "Standard free access"),
            PosDropdownOption("TRIAL", "TRIAL", "Trial period"),
            PosDropdownOption("MONTHLY", "MONTHLY", "Monthly subscription"),
            PosDropdownOption("YEARLY", "YEARLY", "Annual subscription"),
            PosDropdownOption("LIFETIME", "LIFETIME", "Permanent access")
        )
    }
    val statusOptions = remember {
        listOf(
            PosDropdownOption("ACTIVE", "ACTIVE", "Shop can use ZELVO normally"),
            PosDropdownOption("PENDING", "PENDING", "Waiting for admin approval"),
            PosDropdownOption("SUSPENDED", "SUSPENDED", "Blocked & deactivated immediately")
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(shop.shopName.ifBlank { "Shop Control" }, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold))
            Text(
                "${shop.email} • Joined ${Money.formatDate(shop.createdAt)}",
                style = MaterialTheme.typography.labelMedium,
                color = InkSubtle
            )

            if (!isSelf) {
                PosDropdownField(
                    label = "Shop Status",
                    selectedLabel = status,
                    options = statusOptions,
                    onSelect = { status = it.value },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            PosDropdownField(
                label = "Subscription Plan",
                selectedLabel = plan,
                options = planOptions,
                onSelect = { plan = it.value },
                modifier = Modifier.fillMaxWidth()
            )

            // Expiry quick extend buttons
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Expiry Date: ${if (expiresAt != null && expiresAt!! > 0L) Money.formatDate(expiresAt) else "No Expiry (Unlimited)"}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = BrandBlue
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val dayMs = 86_400_000L
                    val base = maxOf(System.currentTimeMillis(), expiresAt ?: 0L)
                    item { PosChip("No Expiry", expiresAt == null, { expiresAt = null }) }
                    item { PosChip("+7d", false, { expiresAt = base + 7L * dayMs }) }
                    item { PosChip("+30d", false, { expiresAt = base + 30L * dayMs }) }
                    item { PosChip("+90d", false, { expiresAt = base + 90L * dayMs }) }
                    item { PosChip("+1 Year", false, { expiresAt = base + 365L * dayMs }) }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Allow Firebase Cloud Sync", fontWeight = FontWeight.Bold)
                    Text("Turn OFF to block cloud backup/sync for this shop.", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                }
                Switch(checked = cloudAllowed, onCheckedChange = { cloudAllowed = it })
            }

            if (status != "ACTIVE") {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Deactivation / Pending Reason (shown to shop)") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = notice,
                onValueChange = { notice = it },
                label = { Text("Direct Message / Banner to Shop (optional)") },
                placeholder = { Text("Shown inside this shop's Dashboard") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Private Admin Note (only you see this)") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onSave(status, plan, expiresAt, reason, note, notice, cloudAllowed, false) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Default.Save, null)
                Spacer(Modifier.width(8.dp))
                Text("Save Shop Controls", fontWeight = FontWeight.ExtraBold)
            }

            if (!isSelf) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { askForceSignOut = true },
                        border = BorderStroke(1.dp, AmberWarn),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberWarn),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Force Sign Out", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { askDelete = true },
                        border = BorderStroke(1.dp, RoseDanger),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Remove Record", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (askForceSignOut) {
        AlertDialog(
            onDismissRequest = { askForceSignOut = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Force Sign Out?") },
            text = { Text("This immediately signs out ${shop.shopName.ifBlank { shop.email }} on their device.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = Color.White),
                    onClick = {
                        askForceSignOut = false
                        onSave(status, plan, expiresAt, reason, note, notice, cloudAllowed, true)
                    }
                ) { Text("Force Sign Out") }
            },
            dismissButton = { TextButton(onClick = { askForceSignOut = false }) { Text("Cancel") } }
        )
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Remove Shop from Registry?") },
            text = { Text("Deletes ${shop.shopName.ifBlank { shop.email }} from the admin registry list.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = { askDelete = false; onDelete() }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } }
        )
    }
}
