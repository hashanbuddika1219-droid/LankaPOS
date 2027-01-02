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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.R
import com.lankapos.app.core.Money
import com.lankapos.app.core.SalesRepUtils
import com.lankapos.app.data.cloud.GlobalAppConfig
import com.lankapos.app.data.cloud.OwnerAdminConfig
import com.lankapos.app.data.cloud.RegisteredShopInfo
import com.lankapos.app.data.cloud.SalesRepInfo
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
import java.net.URLEncoder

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
            "Account Pending Approval",
            "Your BILLQIVA account is registered. This screen will unlock automatically as soon as the administrator activates your account."
        )
        "EXPIRED" -> GateStyle(
            RoseDanger, RoseBg, Icons.Default.EventBusy,
            "Subscription Expired",
            "Account Subscription Expired",
            "Your BILLQIVA subscription expired on ${Money.formatDate(expiresAt)}. Please contact the administrator below to renew."
        )
        "MAINTENANCE" -> GateStyle(
            BrandBlue, BrandBlueSoft, Icons.Default.BuildCircle,
            "System Maintenance",
            "System Maintenance in Progress",
            "BILLQIVA is currently under scheduled maintenance. Please try again shortly."
        )
        else -> GateStyle(
            RoseDanger, RoseBg, Icons.Default.Block,
            "Shop Account Deactivated",
            "Shop Account Deactivated",
            "Your BILLQIVA account has been temporarily deactivated by the administrator. Please contact support below to reactivate."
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
                contentDescription = "BILLQIVA",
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
                    Text("BILLQIVA Owner Support", fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
    reps: List<SalesRepInfo> = emptyList(),
    globalConfig: GlobalAppConfig,
    isLoading: Boolean,
    errorMessage: String?,
    onStartWatch: () -> Unit,
    onStopWatch: () -> Unit,
    onRefreshShops: () -> Unit = {},
    onQuickSetStatus: (RegisteredShopInfo, String, String) -> Unit,
    onRenew30Days: (RegisteredShopInfo) -> Unit = {},
    onUpdateShop: (RegisteredShopInfo, String, String, Long?, String, String, String, Boolean, Boolean, String, String) -> Unit,
    onDeleteShop: (RegisteredShopInfo) -> Unit,
    onSaveRep: (String, String, String, String, String, Long, Boolean, String, SalesRepInfo?, (Result<SalesRepInfo>) -> Unit) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onToggleRepActive: (SalesRepInfo, Boolean) -> Unit = { _, _ -> },
    onDeleteRep: (SalesRepInfo) -> Unit = {},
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
                subtitle = "This control center is strictly restricted to the BILLQIVA owner account."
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

    var sectionTab by remember { mutableIntStateOf(0) } // 0=Shops, 1=Reps, 2=Controls
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Online, 2=Active, 3=Pending, 4=Suspended, 5=Expired, 6=Outdated
    var selectedRepFilter by remember { mutableStateOf("ALL") } // "ALL", "DIRECT", or 4-digit repCode
    var selectedCategoryFilter by remember { mutableStateOf("ALL") } // "ALL" or resolved category displayName
    var search by remember { mutableStateOf("") }
    var repSearch by remember { mutableStateOf("") }
    var manageTarget by remember { mutableStateOf<RegisteredShopInfo?>(null) }
    var deactivateTarget by remember { mutableStateOf<RegisteredShopInfo?>(null) }
    var removeTarget by remember { mutableStateOf<RegisteredShopInfo?>(null) }
    var showRepEditor by remember { mutableStateOf(false) }
    var editRepTarget by remember { mutableStateOf<SalesRepInfo?>(null) }
    var deleteRepTarget by remember { mutableStateOf<SalesRepInfo?>(null) }

    val latestVer = com.lankapos.app.BuildConfig.VERSION_NAME
    val publicLatestVer = com.lankapos.app.BuildConfig.PUBLIC_APP_VERSION
    fun isShopOutdated(sh: RegisteredShopInfo): Boolean {
        val v = sh.appVersion.trim()
        if (v.isBlank()) return true
        val isTargetErpOrAdmin = OwnerAdminConfig.isSuperAdminEmail(sh.email) ||
            com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType).isManufacturingErpMode
        val expectedVer = if (isTargetErpOrAdmin) latestVer else publicLatestVer
        return com.lankapos.app.core.AppUpdateUtils.compareVersions(v, expectedVer) < 0
    }
    fun isShopUnused(sh: RegisteredShopInfo): Boolean {
        if (OwnerAdminConfig.isSuperAdminEmail(sh.email)) return false
        val online = sh.isCurrentlyOnline(nowMs)
        val idleOver7Days = !online && sh.lastSeenAt > 0L && (nowMs - sh.lastSeenAt) > 7L * 86_400_000L
        val zeroActivity = !online && sh.salesCount == 0 && sh.productCount == 0
        return zeroActivity || idleOver7Days || sh.status == "SUSPENDED" || sh.isExpired(nowMs)
    }

    val onlineCount = remember(shops, nowMs) { shops.count { it.isCurrentlyOnline(nowMs) } }
    val activeCount = remember(shops, nowMs) { shops.count { it.status == "ACTIVE" && !it.isExpired(nowMs) } }
    val pendingCount = remember(shops) { shops.count { it.status == "PENDING" } }
    val suspendedCount = remember(shops) { shops.count { it.status == "SUSPENDED" } }
    val expiredCount = remember(shops, nowMs) { shops.count { it.isExpired(nowMs) } }
    val outdatedCount = remember(shops) { shops.count { isShopOutdated(it) } }
    val unusedCount = remember(shops, nowMs) { shops.count { isShopUnused(it) } }
    val upToDateCount = (shops.size - outdatedCount).coerceAtLeast(0)
    val totalProducts = remember(shops) { shops.sumOf { it.productCount } }
    val totalTodaySales = remember(shops) { shops.sumOf { it.todaySalesCents } }

    val shopsByRepCode = remember(shops) { shops.filter { it.repCode.isNotBlank() }.groupBy { it.repCode } }
    val directShopsCount = remember(shops) { shops.count { it.repCode.isBlank() } }
    val repReferredCount = shops.size - directShopsCount

    val repFilterOptions = remember(reps, shopsByRepCode, shops.size, directShopsCount) {
        buildList {
            add(PosDropdownOption("ALL", "All Shops (${shops.size})", "Every registered shop"))
            add(PosDropdownOption("DIRECT", "Direct / No Rep ($directShopsCount)", "Registered without a Rep code"))
            val seenCodes = mutableSetOf<String>()
            reps.forEach { rep ->
                seenCodes.add(rep.repCode)
                val cnt = shopsByRepCode[rep.repCode]?.size ?: 0
                add(
                    PosDropdownOption(
                        value = rep.repCode,
                        label = "🤝 ${rep.name} (#${rep.repCode}) — $cnt",
                        subtitle = "${rep.area.ifBlank { rep.email }} • ${if (rep.active) "Active" else "Paused"}"
                    )
                )
            }
            // Include any shop repCodes whose Rep doc was deleted
            shopsByRepCode.forEach { (code, list) ->
                if (code !in seenCodes) {
                    val sampleName = list.firstOrNull()?.repName.orEmpty().ifBlank { "Rep #$code" }
                    add(PosDropdownOption(code, "🤝 $sampleName (#$code) — ${list.size}", "Archived Rep code"))
                }
            }
        }
    }
    val selectedRepFilterLabel = remember(selectedRepFilter, repFilterOptions) {
        repFilterOptions.firstOrNull { it.value == selectedRepFilter }?.label ?: "All Shops (${shops.size})"
    }

    val categoryFilterOptions = remember(shops) {
        val grouped = shops.groupBy { sh ->
            val prof = com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType)
            sh.businessType.trim().ifBlank { prof.displayName }
        }
        buildList {
            add(PosDropdownOption("ALL", "All Categories (${shops.size})", "Every business category"))
            grouped.entries
                .sortedByDescending { it.value.size }
                .forEach { (catName, list) ->
                    val prof = com.lankapos.app.core.BusinessProfileCatalog.resolve(catName)
                    add(PosDropdownOption(catName, "${prof.iconEmoji} $catName (${list.size})", prof.group))
                }
        }
    }
    val selectedCategoryFilterLabel = remember(selectedCategoryFilter, categoryFilterOptions) {
        categoryFilterOptions.firstOrNull { it.value == selectedCategoryFilter }?.label ?: "All Categories (${shops.size})"
    }

    val filteredShops = remember(shops, search, filterTab, selectedRepFilter, selectedCategoryFilter, nowMs) {
        val q = search.trim()
        shops.filter { sh ->
            val prof = com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType)
            val resolvedCat = sh.businessType.trim().ifBlank { prof.displayName }
            val repOk = when (selectedRepFilter) {
                "ALL" -> true
                "DIRECT" -> sh.repCode.isBlank()
                else -> sh.repCode == selectedRepFilter
            }
            val catOk = selectedCategoryFilter == "ALL" || resolvedCat.equals(selectedCategoryFilter, ignoreCase = true)
            val fOk = when (filterTab) {
                1 -> sh.isCurrentlyOnline(nowMs)
                2 -> sh.status == "ACTIVE" && !sh.isExpired(nowMs)
                3 -> sh.status == "PENDING"
                4 -> sh.status == "SUSPENDED"
                5 -> sh.isExpired(nowMs)
                6 -> isShopOutdated(sh)
                7 -> isShopUnused(sh)
                else -> true
            }
            val qOk = q.isEmpty() ||
                sh.shopName.contains(q, true) ||
                sh.businessType.contains(q, true) ||
                prof.displayName.contains(q, true) ||
                prof.group.contains(q, true) ||
                sh.email.contains(q, true) ||
                sh.phone.contains(q, true) ||
                sh.displayName.contains(q, true) ||
                sh.deviceModel.contains(q, true) ||
                sh.appVersion.contains(q, true) ||
                sh.repCode.contains(q, true) ||
                sh.repName.contains(q, true)
            repOk && catOk && fOk && qOk
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("BILLQIVA Owner Admin", onBack, actions = {
            IconButton(onClick = onRefreshShops) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh Registered Shops", tint = BrandBlue)
            }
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

        // Top Mode Switcher: Shops | Reps | Controls
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PosChip("Shops (${shops.size})", sectionTab == 0, { sectionTab = 0 }, modifier = Modifier.weight(1f))
                PosChip("Reps (${reps.size})", sectionTab == 1, { sectionTab = 1 }, modifier = Modifier.weight(1f))
                PosChip("Controls", sectionTab == 2, { sectionTab = 2 }, modifier = Modifier.weight(1f))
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
                                        contentDescription = "BILLQIVA",
                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text("BILLQIVA Super Admin", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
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
                                    AdminHeroStat("Via Reps", "$repReferredCount", Color(0xFFA7F3D0))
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

                // Search, Rep Filter Dropdown & Status Filter Chips
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text("Search name, business category, email, phone or Rep...") },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                            trailingIcon = if (search.isNotEmpty()) {
                                { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") } }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PosDropdownField(
                                label = "Filter by Sales Rep",
                                selectedLabel = selectedRepFilterLabel,
                                options = repFilterOptions,
                                onSelect = { selectedRepFilter = it.value },
                                modifier = Modifier.weight(1f)
                            )
                            if (selectedRepFilter != "ALL") {
                                FilledTonalIconButton(
                                    onClick = { selectedRepFilter = "ALL" },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.FilterAltOff, "Clear Rep Filter", tint = BrandBlue)
                                }
                            }
                        }
                        if (categoryFilterOptions.size > 2) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PosDropdownField(
                                    label = "Filter by Business Category",
                                    selectedLabel = selectedCategoryFilterLabel,
                                    options = categoryFilterOptions,
                                    onSelect = { selectedCategoryFilter = it.value },
                                    modifier = Modifier.weight(1f)
                                )
                                if (selectedCategoryFilter != "ALL") {
                                    FilledTonalIconButton(
                                        onClick = { selectedCategoryFilter = "ALL" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.FilterAltOff, "Clear Category Filter", tint = BrandBlue)
                                    }
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val chips = listOf(
                                "All (${shops.size})",
                                "Online ($onlineCount)",
                                "Active ($activeCount)",
                                "Pending ($pendingCount)",
                                "Suspended ($suspendedCount)",
                                "Expired ($expiredCount)",
                                "Outdated ($outdatedCount)",
                                "Unused ($unusedCount)"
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
                            subtitle = if (shops.isEmpty()) "When shops sign in to BILLQIVA, they appear here live." else "Try another search, category, Rep filter, or status tab."
                        )
                    }
                } else {
                    items(filteredShops, key = { it.uid }) { sh ->
                        val online = sh.isCurrentlyOnline(nowMs)
                        val expired = sh.isExpired(nowMs)
                        val outdated = isShopOutdated(sh)
                        val isSelf = sh.uid == currentUser?.uid
                        val bProfile = remember(sh.businessType) { com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType) }
                        val categoryLabel = sh.businessType.trim().ifBlank { bProfile.displayName }
                        val resolvedShopTitle = (if (sh.shopName.isBlank() || sh.shopName.trim() == "My BILLQIVA Shop")
                            sh.displayName.ifBlank { sh.email.substringBefore('@') }
                        else sh.shopName).ifBlank { "Unnamed Shop" }
                        val (catFg, catBg) = when {
                            bProfile.isCompanyAttendanceMode -> Color(0xFF0369A1) to Color(0xFFE0F2FE)
                            bProfile.isTuitionMode -> EmeraldPay to EmeraldBg
                            else -> BrandBlueDark to BrandBlueSoft
                        }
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
                                // Row 1: Online dot + Shop/Owner Name + Version & Status Badges
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        Modifier
                                            .size(11.dp)
                                            .background(if (online) EmeraldPay else Color(0xFF94A3B8), CircleShape)
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                resolvedShopTitle,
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
                                        // Business Category pill directly with the user/shop name
                                        Surface(
                                            onClick = {
                                                selectedCategoryFilter = if (selectedCategoryFilter.equals(categoryLabel, ignoreCase = true)) "ALL" else categoryLabel
                                            },
                                            color = catBg,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                "${bProfile.iconEmoji} $categoryLabel",
                                                color = catFg,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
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

                                // Row 2: Owner Name, Email & Phone
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    val ownerInfo = buildString {
                                        if (sh.displayName.isNotBlank() && !sh.displayName.trim().equals(resolvedShopTitle.trim(), ignoreCase = true)) {
                                            append("👤 ${sh.displayName.trim()} • ")
                                        }
                                        append(sh.email.ifBlank { sh.uid })
                                    }
                                    Text(
                                        ownerInfo,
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

                                // Row 2b: Sales Rep Attribution Badge (if registered via a Rep)
                                if (sh.repCode.isNotBlank()) {
                                    Surface(
                                        onClick = { selectedRepFilter = sh.repCode },
                                        color = EmeraldBg.copy(alpha = 0.85f),
                                        shape = RoundedCornerShape(9.dp),
                                        border = BorderStroke(1.dp, EmeraldPay.copy(alpha = 0.35f))
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Default.Badge, null, tint = EmeraldPay, modifier = Modifier.size(14.dp))
                                            Text(
                                                "Rep: ${sh.repName.ifBlank { "Sales Rep" }} (#${sh.repCode})",
                                                color = EmeraldPay,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }

                                // Row 3: Telemetry Metrics & Live 30-Day Activation Countdown
                                val cycleInfo = remember(sh.status, sh.plan, sh.expiresAt, sh.createdAt, isSelf, nowMs) {
                                    com.lankapos.app.core.ActivationCountdown.evaluate(
                                        status = sh.status,
                                        plan = sh.plan,
                                        expiresAt = sh.expiresAt,
                                        createdAt = sh.createdAt,
                                        isSuperAdmin = isSelf,
                                        nowMs = nowMs
                                    )
                                }
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Stock: ${sh.productCount}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            Text("Bills: ${sh.salesCount}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            Text("Today: ${Money.formatPlain(sh.todaySalesCents)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                        }
                                        if (cycleInfo != null) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "📅 ${cycleInfo.compactBadgeLabel()}",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = when {
                                                        cycleInfo.isHardExpired -> RoseDanger
                                                        cycleInfo.isDay28Warning -> AmberWarn
                                                        else -> EmeraldPay
                                                    }
                                                )
                                                Text(
                                                    text = "${sh.plan} • Ends ${Money.formatDate(cycleInfo.cycleEndMs)}",
                                                    fontSize = 10.5.sp,
                                                    color = InkSubtle,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = if (isSelf) "OWNER • Unlimited" else "${sh.plan} • Unlimited",
                                                fontSize = 11.sp,
                                                color = EmeraldPay,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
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

                                // Row 4: 1-Tap Activate 30d / +30d Renew / Deactivate + Full Control
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!isSelf) {
                                        if (sh.status == "ACTIVE" && !expired) {
                                            OutlinedButton(
                                                onClick = { deactivateTarget = sh },
                                                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.7f)),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f).height(40.dp),
                                                contentPadding = PaddingValues(horizontal = 6.dp)
                                            ) {
                                                Icon(Icons.Default.Block, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Deactivate", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                            FilledTonalButton(
                                                onClick = { onRenew30Days(sh) },
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = EmeraldBg,
                                                    contentColor = EmeraldPay
                                                ),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.height(40.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp)
                                            ) {
                                                Text("+30d", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            }
                                        } else {
                                            Button(
                                                onClick = { onQuickSetStatus(sh, "ACTIVE", "") },
                                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f).height(40.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp)
                                            ) {
                                                Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Activate 30d", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                            }
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { manageTarget = sh },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f).height(40.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Icon(Icons.Default.Tune, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Control", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                    if (!isSelf) {
                                        FilledTonalIconButton(
                                            onClick = { removeTarget = sh },
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = RoseBg,
                                                contentColor = RoseDanger
                                            ),
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteForever, "Deactivate & Remove Shop", modifier = Modifier.size(19.dp))
                                        }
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
        } else if (sectionTab == 1) {
            // TAB 1: Sales Reps & 4-Digit Referral Partner Team Management
            val activeRepsCount = remember(reps) { reps.count { it.active } }
            val totalEstCommissionCents = remember(reps, shopsByRepCode, nowMs) {
                reps.sumOf { rep ->
                    val actShops = shopsByRepCode[rep.repCode]?.count { it.status == "ACTIVE" && !it.isExpired(nowMs) } ?: 0
                    SalesRepUtils.calculateCommissionCents(actShops, rep.commissionPerShopCents)
                }
            }
            val filteredReps = remember(reps, repSearch) {
                val q = repSearch.trim()
                if (q.isEmpty()) reps
                else reps.filter { r ->
                    r.name.contains(q, true) ||
                        r.repCode.contains(q, true) ||
                        r.email.contains(q, true) ||
                        r.phone.contains(q, true) ||
                        r.area.contains(q, true)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Hero Sales Rep Partner Summary Card
                item {
                    Surface(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.linearGradient(listOf(Color(0xFF064E3B), Color(0xFF047857), Color(0xFF0F766E))))
                                .padding(16.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Sales Reps & Referral Partners", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                        Text(
                                            "Every Sales Rep gets a unique 4-digit referral code and dedicated Rep Portal.",
                                            color = Color.White.copy(alpha = 0.85f),
                                            fontSize = 11.5.sp
                                        )
                                    }
                                    Icon(Icons.Default.Groups, null, tint = Color(0xFFA7F3D0), modifier = Modifier.size(30.dp))
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    AdminHeroStat("Total Reps", "${reps.size}")
                                    AdminHeroStat("Active Reps", "$activeRepsCount", Color(0xFFA7F3D0))
                                    AdminHeroStat("Rep Shops", "$repReferredCount", Color(0xFF6EE7B7))
                                    AdminHeroStat("Direct", "$directShopsCount", Color.White.copy(alpha = 0.9f))
                                }
                                if (totalEstCommissionCents > 0L) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Total Est. Commission (Active Shops)", color = Color.White.copy(alpha = 0.84f), fontSize = 11.5.sp)
                                        Text(Money.format(totalEstCommissionCents, "LKR"), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Add New Rep CTA + Search
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                editRepTarget = null
                                showRepEditor = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.PersonAdd, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Add New Sales Rep (4-Digit Code)", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                        }
                        if (reps.isNotEmpty()) {
                            OutlinedTextField(
                                value = repSearch,
                                onValueChange = { repSearch = it },
                                placeholder = { Text("Search Rep name, 4-digit code, email, area...") },
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = EmeraldPay) },
                                trailingIcon = if (repSearch.isNotEmpty()) {
                                    { IconButton(onClick = { repSearch = "" }) { Icon(Icons.Default.Close, "Clear") } }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (filteredReps.isEmpty()) {
                    item {
                        EmptyBox(
                            icon = Icons.Default.Badge,
                            title = if (reps.isEmpty()) "No Sales Reps Yet" else "No Matching Reps",
                            subtitle = if (reps.isEmpty())
                                "Tap 'Add New Sales Rep' to create a 4-digit referral code for your first Sales Rep. When they sign in with their Gmail, their Rep Portal unlocks automatically!"
                            else
                                "Try another name, email, or 4-digit code."
                        )
                    }
                } else {
                    items(filteredReps, key = { it.email }) { rep ->
                        val repShops = shopsByRepCode[rep.repCode].orEmpty()
                        val repActiveShops = repShops.count { it.status == "ACTIVE" && !it.isExpired(nowMs) }
                        val repOnlineShops = repShops.count { it.isCurrentlyOnline(nowMs) }
                        val repPendingShops = repShops.count { it.status == "PENDING" }
                        val repCommCents = SalesRepUtils.calculateCommissionCents(repActiveShops, rep.commissionPerShopCents)

                        PosCard(borderColor = if (rep.active) EmeraldPay.copy(alpha = 0.45f) else AmberWarn.copy(alpha = 0.45f)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Row 1: 4-Digit Code Badge + Name + Status
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Surface(
                                        color = if (rep.active) EmeraldPay else Color(0xFF64748B),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            "#${rep.repCode}",
                                            color = Color.White,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 17.sp,
                                            letterSpacing = 2.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            rep.name,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            rep.email,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (rep.area.isNotBlank() || rep.phone.isNotBlank()) {
                                            Text(
                                                listOf(rep.area, rep.phone).filter { it.isNotBlank() }.joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BrandBlue,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    StatusBadge(
                                        if (rep.active) "ACTIVE" else "PAUSED",
                                        if (rep.active) EmeraldPay else AmberWarn,
                                        if (rep.active) EmeraldBg else AmberBg
                                    )
                                }

                                // Row 2: Live Referred Shop Metrics
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Shops: ${repShops.size}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlueDark)
                                        Text("Active: $repActiveShops", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = EmeraldPay)
                                        Text("Online: $repOnlineShops", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                        if (rep.commissionPerShopCents > 0L) {
                                            Text("Comm: ${Money.formatPlain(repCommCents)}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                        } else if (repPendingShops > 0) {
                                            Text("Pending: $repPendingShops", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AmberWarn)
                                        }
                                    }
                                }

                                if (rep.notes.isNotBlank()) {
                                    Text(rep.notes, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                }

                                // Row 3: Actions (View Rep's Shops, Share Code on WhatsApp, Edit, Pause/Activate, Delete)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Button(
                                        onClick = {
                                            selectedRepFilter = rep.repCode
                                            filterTab = 0
                                            sectionTab = 0
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        modifier = Modifier.weight(1.25f).height(38.dp)
                                    ) {
                                        Icon(Icons.Default.Storefront, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Shops (${repShops.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val welcomeText = SalesRepUtils.buildOwnerToRepWelcomeMessage(rep.name, rep.email, rep.repCode)
                                            val digits = rep.phone.filter { it.isDigit() }.let {
                                                if (it.startsWith("0") && it.length == 10) "94${it.drop(1)}" else it
                                            }
                                            val enc = runCatching { URLEncoder.encode(welcomeText, "UTF-8") }.getOrDefault(welcomeText)
                                            val uri = if (digits.isNotBlank()) Uri.parse("https://wa.me/$digits?text=$enc") else Uri.parse("https://wa.me/?text=$enc")
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }.onFailure {
                                                runCatching {
                                                    val share = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, welcomeText)
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    context.startActivity(Intent.createChooser(share, "Share Rep Code").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        modifier = Modifier.weight(1f).height(38.dp)
                                    ) {
                                        Icon(Icons.Default.Share, null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Share", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    IconButton(
                                        onClick = {
                                            editRepTarget = rep
                                            showRepEditor = true
                                        },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, "Edit Rep", tint = BrandBlue, modifier = Modifier.size(19.dp))
                                    }
                                    IconButton(
                                        onClick = { onToggleRepActive(rep, !rep.active) },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            if (rep.active) Icons.Default.PauseCircleOutline else Icons.Default.PlayCircleOutline,
                                            if (rep.active) "Pause Rep" else "Activate Rep",
                                            tint = if (rep.active) AmberWarn else EmeraldPay,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { deleteRepTarget = rep },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, "Delete Rep", tint = RoseDanger, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // TAB 2: Fleet Auto-Update & Global App-Wide Owner Controls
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
                            "New releases automatically prompt in-app updates with 100% data safety. Setting a minimum version below enforces updates for older apps.",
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
                                    context.startActivity(Intent.createChooser(shareIntent, "Share BILLQIVA Download Link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
                                    "When enabled, newly registered accounts stay PENDING until manually approved.",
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
                            placeholder = { Text("e.g. New BILLQIVA update available!") },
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
        var reason by remember(sh.uid) { mutableStateOf(sh.suspendedReason.ifBlank { "Account deactivated by admin. Please contact BILLQIVA support." }) }
        AlertDialog(
            onDismissRequest = { deactivateTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Default.Block, null, tint = RoseDanger) },
            title = { Text("Deactivate ${sh.shopName.ifBlank { sh.email }}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This shop's BILLQIVA app will be locked immediately.", style = MaterialTheme.typography.bodySmall, color = InkMuted)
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
                    OutlinedButton(
                        onClick = {
                            deactivateTarget = null
                            removeTarget = sh
                        },
                        border = BorderStroke(1.dp, RoseDanger),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteForever, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Deactivate & Remove Permanently", fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        onQuickSetStatus(sh, "SUSPENDED", reason)
                        deactivateTarget = null
                    }
                ) { Text("Deactivate Only", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deactivateTarget = null }) { Text("Cancel") } }
        )
    }

    // Direct Deactivate & Permanently Remove Unused Shop Confirmation Dialog
    removeTarget?.let { sh ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Default.DeleteForever, null, tint = RoseDanger) },
            title = { Text("Deactivate & Remove ${sh.shopName.ifBlank { sh.email }}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This will immediately deactivate & force sign-out this shop, and permanently remove it from your BILLQIVA Admin list.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted
                    )
                    Surface(color = RoseBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(sh.shopName.ifBlank { "Unnamed Shop" }, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RoseDanger)
                            Text(sh.email.ifBlank { sh.uid }, fontSize = 11.5.sp, color = InkMuted)
                            Text("Stock: ${sh.productCount} • Bills: ${sh.salesCount}", fontSize = 11.sp, color = InkSubtle)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        onDeleteShop(sh)
                        removeTarget = null
                    }
                ) { Text("Deactivate & Remove", fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Cancel") } }
        )
    }

    // Full Shop Control Bottom Sheet
    manageTarget?.let { sh ->
        ShopControlBottomSheet(
            shop = sh,
            reps = reps,
            currentAdminUid = currentUser?.uid.orEmpty(),
            onSave = { status, plan, expiresAt, reason, note, notice, cloudAllowed, forceSignOut, repCode, repName ->
                onUpdateShop(sh, status, plan, expiresAt, reason, note, notice, cloudAllowed, forceSignOut, repCode, repName)
                manageTarget = null
            },
            onDelete = {
                onDeleteShop(sh)
                manageTarget = null
            },
            onDismiss = { manageTarget = null }
        )
    }

    // Add / Edit Sales Rep Bottom Sheet
    if (showRepEditor) {
        SalesRepEditorSheet(
            existingRep = editRepTarget,
            existingCodes = reps.map { it.repCode }.toSet(),
            onSave = { email, repCode, name, phone, area, commCents, active, notes, onResult ->
                onSaveRep(email, repCode, name, phone, area, commCents, active, notes, editRepTarget) { res ->
                    onResult(res)
                    if (res.isSuccess) {
                        showRepEditor = false
                        editRepTarget = null
                    }
                }
            },
            onDismiss = {
                showRepEditor = false
                editRepTarget = null
            }
        )
    }

    // Delete Sales Rep Confirmation Dialog
    deleteRepTarget?.let { rep ->
        val count = shopsByRepCode[rep.repCode]?.size ?: 0
        AlertDialog(
            onDismissRequest = { deleteRepTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Default.DeleteOutline, null, tint = RoseDanger) },
            title = { Text("Delete Rep ${rep.name} (#${rep.repCode})?") },
            text = {
                Text(
                    buildString {
                        append("Removes ${rep.email} from Sales Reps and deactivates 4-digit code #${rep.repCode}.")
                        if (count > 0) {
                            append("\n\nExisting $count referred shop(s) keep their historical record and stay safely active.")
                        }
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        onDeleteRep(rep)
                        deleteRepTarget = null
                    }
                ) { Text("Delete Rep", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteRepTarget = null }) { Text("Cancel") } }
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
    reps: List<SalesRepInfo>,
    currentAdminUid: String,
    onSave: (String, String, Long?, String, String, String, Boolean, Boolean, String, String) -> Unit,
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
    var selectedRepCode by remember(shop.uid) { mutableStateOf(shop.repCode) }
    var selectedRepName by remember(shop.uid) { mutableStateOf(shop.repName) }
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
            PosDropdownOption("ACTIVE", "ACTIVE", "Shop can use BILLQIVA normally"),
            PosDropdownOption("PENDING", "PENDING", "Waiting for admin approval"),
            PosDropdownOption("SUSPENDED", "SUSPENDED", "Blocked & deactivated immediately")
        )
    }
    val repOptions = remember(reps, shop.repCode, shop.repName) {
        buildList {
            add(PosDropdownOption("", "Direct / No Rep", "Not linked to any Sales Rep"))
            val seen = mutableSetOf<String>()
            reps.forEach { rep ->
                seen.add(rep.repCode)
                add(
                    PosDropdownOption(
                        value = rep.repCode,
                        label = "🤝 ${rep.name} (#${rep.repCode})",
                        subtitle = "${rep.email}${if (!rep.active) " • Paused" else ""}"
                    )
                )
            }
            if (shop.repCode.isNotBlank() && shop.repCode !in seen) {
                add(PosDropdownOption(shop.repCode, "🤝 ${shop.repName.ifBlank { "Rep" }} (#${shop.repCode})", "Current assigned code"))
            }
        }
    }
    val selectedRepLabel = remember(selectedRepCode, selectedRepName, repOptions) {
        repOptions.firstOrNull { it.value == selectedRepCode }?.label
            ?: if (selectedRepCode.isBlank()) "Direct / No Rep" else "🤝 ${selectedRepName.ifBlank { "Rep" }} (#$selectedRepCode)"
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
            val sheetProfile = remember(shop.businessType) { com.lankapos.app.core.BusinessProfileCatalog.resolve(shop.businessType) }
            val sheetCategory = shop.businessType.trim().ifBlank { sheetProfile.displayName }
            val sheetTitle = (if (shop.shopName.isBlank() || shop.shopName.trim() == "My BILLQIVA Shop")
                shop.displayName.ifBlank { shop.email.substringBefore('@') }
            else shop.shopName).ifBlank { "Shop Control" }
            val (sheetCatFg, sheetCatBg) = when {
                sheetProfile.isCompanyAttendanceMode -> Color(0xFF0369A1) to Color(0xFFE0F2FE)
                sheetProfile.isTuitionMode -> EmeraldPay to EmeraldBg
                else -> BrandBlueDark to BrandBlueSoft
            }
            Text(sheetTitle, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold))
            Surface(color = sheetCatBg, shape = RoundedCornerShape(8.dp)) {
                Text(
                    "${sheetProfile.iconEmoji} $sheetCategory",
                    color = sheetCatFg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            Text(
                buildString {
                    if (shop.displayName.isNotBlank() && !shop.displayName.trim().equals(sheetTitle.trim(), ignoreCase = true)) {
                        append("👤 ${shop.displayName.trim()} • ")
                    }
                    append("${shop.email} • Joined ${Money.formatDate(shop.createdAt)}")
                },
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
                label = "Assigned Sales Rep (4-Digit Code)",
                selectedLabel = selectedRepLabel,
                options = repOptions,
                onSelect = { opt ->
                    selectedRepCode = opt.value
                    selectedRepName = if (opt.value.isBlank()) ""
                    else reps.firstOrNull { it.repCode == opt.value }?.name ?: shop.repName.ifBlank { "Rep #${opt.value}" }
                },
                modifier = Modifier.fillMaxWidth()
            )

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
                onClick = { onSave(status, plan, expiresAt, reason, note, notice, cloudAllowed, false, selectedRepCode, selectedRepName) },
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
                        onSave(status, plan, expiresAt, reason, note, notice, cloudAllowed, true, selectedRepCode, selectedRepName)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SalesRepEditorSheet(
    existingRep: SalesRepInfo?,
    existingCodes: Set<String>,
    onSave: (String, String, String, String, String, Long, Boolean, String, (Result<SalesRepInfo>) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val isEdit = existingRep != null
    val initialCode = remember(existingRep, existingCodes) {
        existingRep?.repCode?.takeIf { SalesRepUtils.isValid4DigitCode(it) }
            ?: runCatching { SalesRepUtils.generateUnique4DigitCode(existingCodes) }.getOrDefault("1001")
    }

    var name by remember(existingRep) { mutableStateOf(existingRep?.name.orEmpty()) }
    var email by remember(existingRep) { mutableStateOf(existingRep?.email.orEmpty()) }
    var repCode by remember(existingRep) { mutableStateOf(initialCode) }
    var phone by remember(existingRep) { mutableStateOf(existingRep?.phone.orEmpty()) }
    var area by remember(existingRep) { mutableStateOf(existingRep?.area.orEmpty()) }
    var commissionLkr by remember(existingRep) {
        val cents = existingRep?.commissionPerShopCents ?: 0L
        mutableStateOf(if (cents > 0L) (cents / 100L).toString() else "")
    }
    var active by remember(existingRep) { mutableStateOf(existingRep?.active ?: true) }
    var notes by remember(existingRep) { mutableStateOf(existingRep?.notes.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val codeValid = SalesRepUtils.isValid4DigitCode(repCode)
    val emailValid = OwnerAdminConfig.isValidEmailFormat(email.trim().lowercase())
    val canSave = !isSaving && name.trim().isNotEmpty() && emailValid && codeValid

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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isEdit) "Edit Sales Rep" else "Add New Sales Rep",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
                )
                StatusBadge(
                    if (codeValid) "#$repCode" else "4 Digits",
                    if (codeValid) EmeraldPay else AmberWarn,
                    if (codeValid) EmeraldBg else AmberBg
                )
            }

            errorMsg?.let { err ->
                Surface(color = RoseBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(err, color = RoseDanger, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                }
            }

            // 4-Digit Rep Code Card with Auto-Generate Button
            Surface(
                color = EmeraldBg.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, EmeraldPay.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Unique 4-Digit Rep Code", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = EmeraldPay)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = repCode,
                            onValueChange = { repCode = SalesRepUtils.sanitizeCodeInput(it); errorMsg = null },
                            placeholder = { Text("4821") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp,
                                letterSpacing = 6.sp
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                val next = runCatching {
                                    SalesRepUtils.generateUnique4DigitCode(existingCodes + repCode)
                                }.getOrDefault(initialCode)
                                repCode = next
                                errorMsg = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(54.dp)
                        ) {
                            Icon(Icons.Default.Casino, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Generate", fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        "New shops entering this 4-digit code at sign-in are automatically linked under this Rep.",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkMuted
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it; errorMsg = null },
                label = { Text("Sales Rep Full Name *") },
                placeholder = { Text("e.g. Kasun Perera") },
                leadingIcon = { Icon(Icons.Default.Person, null, tint = BrandBlue) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = email,
                onValueChange = { if (!isEdit) { email = it; errorMsg = null } },
                enabled = !isEdit,
                label = { Text("Rep's Google / Gmail Account *") },
                placeholder = { Text("e.g. kasun@gmail.com") },
                supportingText = {
                    Text(
                        if (isEdit) "Rep login Gmail cannot be changed after creation."
                        else "Signing in with this Gmail automatically unlocks the Rep Portal.",
                        fontSize = 11.sp
                    )
                },
                leadingIcon = { Icon(Icons.Default.Email, null, tint = BrandBlue) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone / WhatsApp") },
                    placeholder = { Text("07X-XXXXXXX") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = area,
                    onValueChange = { area = it },
                    label = { Text("Area / District") },
                    placeholder = { Text("e.g. Gampaha") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = commissionLkr,
                onValueChange = { raw -> commissionLkr = raw.filter { it.isDigit() }.take(7) },
                label = { Text("Commission per Active Shop (LKR — Optional)") },
                placeholder = { Text("e.g. 500") },
                leadingIcon = { Icon(Icons.Default.Payments, null, tint = EmeraldPay) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Rep Active Status", fontWeight = FontWeight.Bold)
                    Text("Turn OFF to pause this Rep's 4-digit code & Rep Portal access.", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                }
                Switch(checked = active, onCheckedChange = { active = it })
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (optional)") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    isSaving = true
                    errorMsg = null
                    val commCents = (commissionLkr.toLongOrNull() ?: 0L) * 100L
                    onSave(email.trim().lowercase(), repCode.trim(), name.trim(), phone.trim(), area.trim(), commCents, active, notes.trim()) { res ->
                        isSaving = false
                        res.onFailure { err -> errorMsg = err.localizedMessage ?: "Could not save Rep" }
                    }
                },
                enabled = canSave,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Save, null)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isEdit) "Save Sales Rep Changes" else "Create Sales Rep (#$repCode)", fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

