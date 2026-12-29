package com.lankapos.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.BusinessProfileCatalog
import com.lankapos.app.core.Money
import com.lankapos.app.core.SalesRepUtils
import com.lankapos.app.data.cloud.RegisteredShopInfo
import com.lankapos.app.data.cloud.SalesRepInfo
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.delay
import java.net.URLEncoder

private fun formatRepRelativeTime(epochMs: Long, nowMs: Long): String {
    if (epochMs <= 0L) return "Never"
    val diffSec = ((nowMs - epochMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "Just now"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86_400 -> "${diffSec / 3600}h ago"
        else -> "${diffSec / 86_400}d ago"
    }
}

private fun shareRepWhatsAppText(context: Context, phone: String, text: String, onNotify: (String) -> Unit) {
    val digits = phone.filter { it.isDigit() }.let {
        if (it.startsWith("0") && it.length == 10) "94${it.drop(1)}" else it
    }
    val encoded = runCatching { URLEncoder.encode(text, "UTF-8") }.getOrDefault(text)
    val uri = if (digits.isNotBlank()) Uri.parse("https://wa.me/$digits?text=$encoded")
    else Uri.parse("https://wa.me/?text=$encoded")
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(send, "Share Rep Code").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { onNotify("Could not open share dialog") }
    }
}

/**
 * Dedicated Sales Rep Partner Portal — visible ONLY to active verified Sales Reps registered
 * by the BILLQIVA Owner in `/sales_reps/{email}`. Displays their unique 4-digit Rep Code,
 * 1-tap Copy & WhatsApp Invite share, commission summary, and ONLY the shops registered under their code.
 */
@Composable
fun RepPortalScreen(
    repProfile: SalesRepInfo?,
    referredShops: List<RegisteredShopInfo>,
    isLoading: Boolean,
    errorMessage: String?,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current

    if (repProfile == null || !repProfile.active) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            TopBarHeader("Sales Rep Portal", onBack)
            EmptyBox(
                icon = Icons.Default.Badge,
                title = if (repProfile == null) "Sales Rep Access Only" else "Rep Account Paused",
                subtitle = if (repProfile == null)
                    "This portal is available to verified BILLQIVA Sales Partners added by the BILLQIVA owner."
                else
                    "Your Sales Rep account (#${repProfile.repCode}) is currently inactive. Contact the BILLQIVA owner."
            )
        }
        return
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    var search by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Online, 2=Active, 3=Pending, 4=Suspended

    val onlineCount = remember(referredShops, nowMs) { referredShops.count { it.isCurrentlyOnline(nowMs) } }
    val activeCount = remember(referredShops, nowMs) { referredShops.count { it.status == "ACTIVE" && !it.isExpired(nowMs) } }
    val pendingCount = remember(referredShops) { referredShops.count { it.status == "PENDING" } }
    val suspendedCount = remember(referredShops) { referredShops.count { it.status == "SUSPENDED" } }
    val estCommissionCents = remember(activeCount, repProfile.commissionPerShopCents) {
        SalesRepUtils.calculateCommissionCents(activeCount, repProfile.commissionPerShopCents)
    }

    val filteredShops = remember(referredShops, search, filterTab, nowMs) {
        val q = search.trim()
        referredShops.filter { sh ->
            val fOk = when (filterTab) {
                1 -> sh.isCurrentlyOnline(nowMs)
                2 -> sh.status == "ACTIVE" && !sh.isExpired(nowMs)
                3 -> sh.status == "PENDING"
                4 -> sh.status == "SUSPENDED" || sh.isExpired(nowMs)
                else -> true
            }
            val qOk = q.isEmpty() ||
                sh.shopName.contains(q, true) ||
                sh.email.contains(q, true) ||
                sh.phone.contains(q, true) ||
                sh.businessType.contains(q, true)
            fOk && qOk
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("BILLQIVA Sales Rep Portal", onBack, actions = {
            Surface(color = EmeraldBg, shape = RoundedCornerShape(999.dp)) {
                Text(
                    "#${repProfile.repCode}",
                    color = EmeraldPay,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        })

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero 4-Digit Rep Code Card
            item {
                Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.linearGradient(listOf(Color(0xFF064E3B), Color(0xFF047857), Color(0xFF0F766E))))
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        repProfile.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 18.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        buildString {
                                            append(repProfile.email)
                                            if (repProfile.area.isNotBlank()) append(" • ${repProfile.area}")
                                        },
                                        color = Color.White.copy(alpha = 0.82f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(color = Color.White.copy(alpha = 0.18f), shape = RoundedCornerShape(999.dp)) {
                                    Text(
                                        "VERIFIED REP",
                                        color = Color(0xFFA7F3D0),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 10.sp,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // Big 4-Digit Code Display Box
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "YOUR 4-DIGIT REFERRAL CODE",
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        SalesRepUtils.formatSpacedCode(repProfile.repCode),
                                        color = Color.White,
                                        fontSize = 34.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 6.sp
                                    )
                                    Text(
                                        "Have new shops enter this 4-digit code when signing in to BILLQIVA.",
                                        color = Color(0xFFD1FAE5),
                                        fontSize = 11.sp
                                    )
                                }
                            }

                            // 1-Tap Copy & WhatsApp Invite Actions
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("BILLQIVA Rep Code", repProfile.repCode))
                                        onNotify("Copied Rep Code #${repProfile.repCode} ✓")
                                    },
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(44.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy Code", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                                Button(
                                    onClick = {
                                        val msg = SalesRepUtils.buildRepShareInviteMessage(repProfile.name, repProfile.repCode)
                                        shareRepWhatsAppText(context, "", msg, onNotify)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF065F46)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1.35f).height(44.dp)
                                ) {
                                    Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share WhatsApp", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                                }
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.18f))

                            // Live KPI Row
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                RepHeroMetric("My Shops", "${referredShops.size}", Color.White)
                                RepHeroMetric("Active", "$activeCount", Color(0xFFA7F3D0))
                                RepHeroMetric("Online", "$onlineCount", Color(0xFF6EE7B7))
                                RepHeroMetric("Pending", "$pendingCount", if (pendingCount > 0) Color(0xFFFDE68A) else Color.White)
                            }

                            if (repProfile.commissionPerShopCents > 0L) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text("Estimated Commission ($activeCount active shops)", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                                            Text(
                                                "${Money.format(repProfile.commissionPerShopCents, "LKR")} / active shop",
                                                color = Color(0xFFA7F3D0),
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        Text(
                                            Money.format(estCommissionCents, "LKR"),
                                            color = Color.White,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Surface(color = RoseBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(errorMessage, color = RoseDanger, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            // Search & Filter Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "My Referred Shops (${referredShops.size})",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                    )
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search shop name, phone, business type...") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = EmeraldPay) },
                        trailingIcon = if (search.isNotEmpty()) {
                            { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") } }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val chips = listOf(
                            "All (${referredShops.size})",
                            "Online ($onlineCount)",
                            "Active ($activeCount)",
                            "Pending ($pendingCount)",
                            "Suspended ($suspendedCount)"
                        )
                        chips.forEachIndexed { idx, lbl ->
                            item { PosChip(lbl, filterTab == idx, { filterTab = idx }) }
                        }
                    }
                }
            }

            if (isLoading && referredShops.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = EmeraldPay)
                    }
                }
            } else if (filteredShops.isEmpty()) {
                item {
                    EmptyBox(
                        icon = Icons.Default.Storefront,
                        title = if (referredShops.isEmpty()) "No Shops Registered Yet" else "No Matching Shops",
                        subtitle = if (referredShops.isEmpty())
                            "Share your 4-digit Rep Code (#${repProfile.repCode}) with shop owners. Every shop that signs up with your code appears here live!"
                        else
                            "Try another search term or status filter."
                    )
                }
            } else {
                items(filteredShops, key = { it.uid }) { sh ->
                    val online = sh.isCurrentlyOnline(nowMs)
                    val expired = sh.isExpired(nowMs)
                    val profile = remember(sh.businessType) { BusinessProfileCatalog.resolve(sh.businessType) }
                    val (stLabel, stFg, stBg) = when {
                        sh.status == "SUSPENDED" -> Triple("SUSPENDED", RoseDanger, RoseBg)
                        sh.status == "PENDING" -> Triple("PENDING", AmberWarn, AmberBg)
                        expired -> Triple("EXPIRED", RoseDanger, RoseBg)
                        else -> Triple("ACTIVE", EmeraldPay, EmeraldBg)
                    }

                    PosCard(borderColor = if (online) EmeraldPay.copy(alpha = 0.55f) else null) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .size(10.dp)
                                        .background(if (online) EmeraldPay else Color(0xFF94A3B8), CircleShape)
                                )
                                Column(Modifier.weight(1f)) {
                                    val repDisplayTitle = (if (sh.shopName.isBlank() || sh.shopName.trim() == "My BILLQIVA Shop")
                                        sh.displayName.ifBlank { sh.email.substringBefore('@') }
                                    else sh.shopName).ifBlank { "Unnamed BILLQIVA Shop" }
                                    Text(
                                        repDisplayTitle,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${profile.iconEmoji} ${profile.displayName} • ${if (online) "Online now" else "Seen ${formatRepRelativeTime(sh.lastSeenAt, nowMs)}"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (online) EmeraldPay else InkSubtle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusBadge(stLabel, stFg, stBg)
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    sh.email.ifBlank { "Shop account" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (sh.appVersion.isNotBlank()) {
                                    StatusBadge("v${sh.appVersion}", BrandBlue, BrandBlueSoft)
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Joined: ${Money.formatDate(sh.createdAt)} • Plan: ${sh.plan}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSubtle
                                )
                                if (sh.phone.isNotBlank()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:${sh.phone}"))
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                }
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.Call, "Call Shop", tint = BrandBlue, modifier = Modifier.size(17.dp))
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                val hi = "Hello ${sh.shopName.ifBlank { "there" }}! This is ${repProfile.name} from BILLQIVA Support (Rep #${repProfile.repCode}). How is BILLQIVA working for your shop?"
                                                shareRepWhatsAppText(context, sh.phone, hi, onNotify)
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.Chat, "WhatsApp Shop", tint = EmeraldPay, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepHeroMetric(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
    }
}
