package com.lankapos.app.ui.screens

import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.util.UUID
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.R
import com.lankapos.app.core.*
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
import com.lankapos.app.ui.viewmodel.DashboardSummary
import com.lankapos.app.ui.viewmodel.TuitionAttendanceScanFeedback
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.Calendar

private fun playTuitionScanBeep(isPaid: Boolean) {
    runCatching {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        tone.startTone(if (isPaid) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_BEEP2, 140)
    }
}

private fun shiftDateKey(dateKey: String, deltaDays: Int): String {
    val parts = dateKey.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: return TuitionHelpers.todayDateKey()
    val m = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
    val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, y)
        set(Calendar.MONTH, m)
        set(Calendar.DAY_OF_MONTH, d)
        add(Calendar.DAY_OF_MONTH, deltaDays)
    }
    return "%04d-%02d-%02d".format(
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )
}

private fun openWhatsAppMessage(context: android.content.Context, phone: String, text: String, onNotify: (String) -> Unit) {
    val digits = phone.filter { it.isDigit() }.let {
        when {
            it.startsWith("0") && it.length == 10 -> "94${it.drop(1)}"
            else -> it
        }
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
            context.startActivity(Intent.createChooser(send, "Share Message").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { onNotify("Could not open WhatsApp") }
    }
}

// =========================================================================================
// 1. TUITION / ACADEMY DASHBOARD SCREEN
// =========================================================================================

@Composable
fun TuitionDashboardScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    summary: DashboardSummary,
    classes: List<TuitionClassEntity>,
    students: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    feePayments: List<TuitionFeePaymentEntity>,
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
    onOpenAttendance: () -> Unit,
    onOpenFees: () -> Unit,
    onOpenClasses: () -> Unit,
    onOpenStudents: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenBusinessProfiles: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onOpenRepPortal: () -> Unit = {},
    onOpenUpdate: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit
) {
    val cur = shop.currency
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val monthKey = remember { TuitionHelpers.currentMonthKey() }
    val monthLabel = remember(monthKey) { TuitionHelpers.formatMonthLabel(monthKey) }
    var showTodayIncome by remember { mutableStateOf(false) }

    val todayAttendance = remember(attendance, todayKey) { attendance.filter { it.dateKey == todayKey } }
    val todayPresent = remember(todayAttendance) { todayAttendance.count { it.status == "PRESENT" } }
    val todayLate = remember(todayAttendance) { todayAttendance.count { it.status == "LATE" } }
    val todayAbsent = remember(todayAttendance) { todayAttendance.count { it.status == "ABSENT" } }

    val monthFees = remember(feePayments, monthKey) { feePayments.filter { it.monthKey == monthKey } }
    val monthCollectedCents = remember(monthFees) { monthFees.sumOf { it.amountCents } }

    // Expected & unpaid enrollments for current month
    val feeOverview = remember(classes, students, monthFees) {
        val classMap = classes.associateBy { it.id }
        val paidPairs = monthFees.map { "${it.studentId}_${it.classId}" }.toSet()
        var totalEnrollments = 0
        var paidCount = 0
        var unpaidCount = 0
        var pendingCents = 0L
        students.forEach { st ->
            val enrolled = TuitionHelpers.parseEnrolledClassIds(st.enrolledClassIds)
            enrolled.forEach { cid ->
                val cls = classMap[cid] ?: return@forEach
                totalEnrollments++
                val netFee = TuitionHelpers.calculateNetFeeCents(cls.monthlyFeeCents, st.feeConcessionPercent)
                if (netFee == 0L || "${st.id}_$cid" in paidPairs) {
                    paidCount++
                } else {
                    unpaidCount++
                    pendingCents += netFee
                }
            }
        }
        listOf(totalEnrollments.toLong(), paidCount.toLong(), unpaidCount.toLong(), pendingCents)
    }
    val totalEnrollments = feeOverview[0].toInt()
    val paidCount = feeOverview[1].toInt()
    val unpaidCount = feeOverview[2].toInt()
    val pendingCents = feeOverview[3]

    val drawerCash = remember(openSession, summary.cashSalesCents) {
        if (openSession != null) {
            (openSession.openingCashCents + openSession.cashSalesCents + openSession.cashInCents - openSession.cashOutCents - openSession.refundCents)
                .coerceAtLeast(0L)
        } else summary.cashSalesCents.coerceAtLeast(0L)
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                            contentDescription = "ZELVO",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            shop.name,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = onOpenBusinessProfiles,
                                color = BrandBlueSoft,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    "${profile.iconEmoji} ${profile.displayName}",
                                    color = BrandBlueDark,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            if (currentUser != null && pendingSyncCount > 0) {
                                StatusBadge("$pendingSyncCount pending", AmberWarn, AmberBg)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isSuperAdmin) {
                        Surface(onClick = onOpenAdminPanel, shape = RoundedCornerShape(999.dp), color = Color(0xFF0F172A)) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AdminPanelSettings, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(15.dp))
                                Text("Admin", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold))
                            }
                        }
                    }
                    if (activeRepCode.isNotBlank()) {
                        Surface(onClick = onOpenRepPortal, shape = RoundedCornerShape(999.dp), color = Color(0xFF065F46)) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Badge, null, tint = Color(0xFFA7F3D0), modifier = Modifier.size(14.dp))
                                Text("#$activeRepCode", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold))
                            }
                        }
                    }
                    if (currentUser == null) {
                        Surface(onClick = onOpenSignIn, shape = RoundedCornerShape(999.dp), color = BrandBlue) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Login, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Text("Sign In", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    IconButton(onClick = onOpenLock, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Lock, "Lock", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        if (availableUpdate != null) {
            item { DashboardUpdateBanner(info = availableUpdate, onOpenUpdate = onOpenUpdate) }
        }

        if (globalBanner.isNotBlank() || adminNotice.isNotBlank()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (globalBanner.isNotBlank()) {
                        Surface(color = BrandBlueSoft, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Campaign, null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                                Text(globalBanner, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = BrandBlueDark)
                            }
                        }
                    }
                    if (adminNotice.isNotBlank()) {
                        Surface(color = AmberBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.NotificationsActive, null, tint = AmberWarn, modifier = Modifier.size(20.dp))
                                Text(adminNotice, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF92400E))
                            }
                        }
                    }
                }
            }
        }

        // Hero Tuition Fee Card
        item {
            Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(Color(0xFF1E3A8A), BrandBlue)))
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
                                    selected = !showTodayIncome,
                                    onClick = { showTodayIncome = false },
                                    label = { Text("$monthLabel Fees", fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = BrandBlueDark,
                                        containerColor = Color.White.copy(alpha = 0.16f),
                                        labelColor = Color.White
                                    ),
                                    border = null
                                )
                                FilterChip(
                                    selected = showTodayIncome,
                                    onClick = { showTodayIncome = true },
                                    label = { Text("Today", fontWeight = FontWeight.Bold) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color.White,
                                        selectedLabelColor = BrandBlueDark,
                                        containerColor = Color.White.copy(alpha = 0.16f),
                                        labelColor = Color.White
                                    ),
                                    border = null
                                )
                            }
                            Text(
                                "${monthFees.size} receipts",
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        Text(
                            text = Money.format(if (showTodayIncome) summary.todaySalesCents else monthCollectedCents, cur),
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
                            TuitionHeroStat(terms.partyPlural, students.size.toString())
                            TuitionHeroStat(terms.itemPlural, classes.size.toString())
                            TuitionHeroStat("Paid ($monthLabel)", "$paidCount/$totalEnrollments")
                            TuitionHeroStat("Unpaid", unpaidCount.toString())
                        }
                    }
                }
            }
        }

        // Giant Rush-Hour Tuition Actions
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenAttendance,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.15f).height(58.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, null)
                    Spacer(Modifier.width(7.dp))
                    Text(terms.primaryActionLabel, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onOpenFees,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(58.dp)
                ) {
                    Icon(Icons.Default.Payments, null)
                    Spacer(Modifier.width(6.dp))
                    Text(terms.secondaryActionLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // First-time quick setup guide if no classes or students yet
        if (classes.isEmpty() || students.isEmpty()) {
            item {
                PosCard(borderColor = BrandBlue.copy(alpha = 0.45f)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "${profile.iconEmoji} ${profile.displayName} — ඉක්මනින් ආරම්භ කරන්න",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = BrandBlueDark
                        )
                        Text(
                            "1) මුලින්ම ${terms.itemPlural} (පන්ති / මාසික ගාස්තුව) ඇඩ් කරන්න.\n2) ඉන්පසු ${terms.partyPlural} ලියාපදිංචි කරන්න — QR/Barcode ID පත්‍රය ඉබේම හැදේ.\n3) පන්තියට එද්දී ID එක scan කළ ගමන් පැමිණීම + පන්ති ගාස්තු ගෙවා ඇත්දැයි පෙන්වයි!",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = onOpenClasses, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add ${terms.itemSingular}")
                            }
                            OutlinedButton(onClick = onOpenStudents, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add ${terms.partySingular}")
                            }
                        }
                    }
                }
            }
        }

        // Today's Attendance & Monthly Fee Summary
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosCard(onClick = onOpenAttendance, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Today's Attendance", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text("$todayPresent Present", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold), color = EmeraldPay)
                        Text("Late: $todayLate • Absent: $todayAbsent", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                    }
                }
                PosCard(onClick = onOpenFees, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Pending Fees ($monthLabel)", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text(
                            Money.format(pendingCents, cur),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (unpaidCount > 0) RoseDanger else EmeraldPay,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (unpaidCount > 0) "$unpaidCount unpaid • Tap to collect" else "All fees settled ✓",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkMuted
                        )
                    }
                }
            }
        }

        // Quick 4 shortcuts
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TuitionShortcutTile(Icons.AutoMirrored.Filled.ReceiptLong, terms.billsLabel, Modifier.weight(1f), onOpenBills)
                TuitionShortcutTile(Icons.Default.AccountBalanceWallet, "Drawer", Modifier.weight(1f), onOpenDrawer)
                TuitionShortcutTile(Icons.Default.MoneyOff, "Expenses", Modifier.weight(1f), onOpenExpenses)
                TuitionShortcutTile(Icons.Default.Assessment, "Reports", Modifier.weight(1f), onOpenReports)
            }
        }

        // Cash in hand card
        item {
            PosCard(onClick = onOpenDrawer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Cash in Hand (${if (openSession != null) "Shift Open" else "Today Cash"})", style = MaterialTheme.typography.labelMedium, color = InkSubtle)
                        Text(Money.format(drawerCash, cur), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                    }
                    StatusBadge(
                        text = if (openSession != null) "Open" else "Today",
                        fg = EmeraldPay,
                        bg = EmeraldBg
                    )
                }
            }
        }
    }
}

@Composable
private fun TuitionHeroStat(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
        Text(value, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
    }
}

@Composable
private fun TuitionShortcutTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    PosCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, tint = BrandBlue, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// =========================================================================================
// 2. TUITION ATTENDANCE (QR / BARCODE + 1-TAP) & MONTHLY FEES SCREEN
// =========================================================================================

@Composable
fun TuitionAttendanceAndFeesScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    classes: List<TuitionClassEntity>,
    students: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    feePayments: List<TuitionFeePaymentEntity>,
    initialSubTab: Int = 0, // 0=Attendance, 1=Class Fees
    initialClassId: String = "",
    onOpenClasses: () -> Unit,
    onOpenStudents: () -> Unit,
    onMarkAttendance: (TuitionClassEntity, TuitionStudentEntity, String, String) -> Unit,
    onMarkRemainingAbsent: (TuitionClassEntity, List<TuitionStudentEntity>, Set<String>, String) -> Unit,
    onScanStudentCode: (String, TuitionClassEntity?, String, String, (TuitionAttendanceScanFeedback) -> Unit) -> Unit,
    onCollectFee: (TuitionStudentEntity, TuitionClassEntity, String, Long, String, String, (SaleEntity, List<SaleItemEntity>) -> Unit) -> Unit,
    onOpenScannerDialog: ((String) -> Unit) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    val terms = profile.terminology

    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    var selectedClassId by remember(classes, initialClassId) {
        mutableStateOf(
            when {
                initialClassId.isNotBlank() && classes.any { it.id == initialClassId } -> initialClassId
                classes.isNotEmpty() -> classes.first().id
                else -> ""
            }
        )
    }
    var dateKey by remember { mutableStateOf(TuitionHelpers.todayDateKey()) }
    var monthKey by remember { mutableStateOf(TuitionHelpers.currentMonthKey()) }
    var search by remember { mutableStateOf("") }
    var attFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Present, 2=Absent, 3=Unpaid
    var feeFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Unpaid, 2=Paid
    var scanFeedback by remember { mutableStateOf<TuitionAttendanceScanFeedback?>(null) }

    // Fee payment modal + Receipt preview modal
    var feeDialogTarget by remember { mutableStateOf<Pair<TuitionStudentEntity, TuitionClassEntity>?>(null) }
    var lastReceipt by remember { mutableStateOf<Pair<SaleEntity, List<SaleItemEntity>>?>(null) }

    val selectedClass = remember(classes, selectedClassId) { classes.firstOrNull { it.id == selectedClassId } }
    val classOptions = remember(classes, cur) {
        val base = if (subTab == 1) listOf(PosDropdownOption("", "All ${terms.itemPlural}", "Show all enrollments")) else emptyList()
        base + classes.map { c ->
            PosDropdownOption(
                value = c.id,
                label = c.name,
                subtitle = "${c.grade} • ${c.subject} • ${Money.format(c.monthlyFeeCents, cur)}/mo"
            )
        }
    }

    val paidMapForMonth = remember(feePayments, monthKey) {
        feePayments.filter { it.monthKey == monthKey }.associateBy { "${it.studentId}_${it.classId}" }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Header + Sub-tab switcher
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (subTab == 0) "${terms.navPrimary} (පැමිණීම)" else "Class Fees (පන්ති සල්ලි)",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PosChip(terms.navPrimary, subTab == 0, {
                            subTab = 0
                            if (selectedClassId.isBlank() && classes.isNotEmpty()) selectedClassId = classes.first().id
                        })
                        PosChip("Fees (සල්ලි)", subTab == 1, { subTab = 1 })
                    }
                }

                if (classes.isNotEmpty()) {
                    PosDropdownField(
                        label = "${terms.itemSingular} (▼ තෝරන්න)",
                        selectedLabel = selectedClass?.name ?: if (subTab == 1) "All ${terms.itemPlural}" else "Select ${terms.itemSingular}",
                        options = classOptions,
                        onSelect = { opt -> selectedClassId = opt.value }
                    )
                }

                // Date or Month bar + Scan ID button
                if (subTab == 0) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { dateKey = shiftDateKey(dateKey, -1) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.ChevronLeft, "Previous Day")
                                }
                                Text(
                                    text = if (dateKey == TuitionHelpers.todayDateKey()) "Today ($dateKey)" else dateKey,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                IconButton(onClick = { dateKey = shiftDateKey(dateKey, 1) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.ChevronRight, "Next Day")
                                }
                            }
                        }
                        Button(
                            onClick = {
                                onOpenScannerDialog { rawCode ->
                                    onScanStudentCode(rawCode, selectedClass, dateKey, monthKey) { fb ->
                                        scanFeedback = fb
                                        playTuitionScanBeep(fb.found && fb.feePaidForMonth)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Scan ID", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                        }
                    }
                } else {
                    Surface(
                        color = BrandBlueSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { monthKey = TuitionHelpers.shiftMonthKey(monthKey, -1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ChevronLeft, "Prev Month", tint = BrandBlueDark)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    TuitionHelpers.formatMonthLabel(monthKey),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    color = BrandBlueDark
                                )
                                Text("Monthly Fee Register ($monthKey)", fontSize = 10.5.sp, color = InkSubtle)
                            }
                            IconButton(onClick = { monthKey = TuitionHelpers.shiftMonthKey(monthKey, 1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ChevronRight, "Next Month", tint = BrandBlueDark)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search ${terms.partySingular.lowercase()} name, ID code or phone") },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                    trailingIcon = {
                        if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        // Empty state if no classes or students exist
        if (classes.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyBox(Icons.Default.School, "No ${terms.itemPlural} yet", "Create your first ${terms.itemSingular.lowercase()} with monthly fee to track attendance & payments.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenClasses) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Create First ${terms.itemSingular}")
                }
            }
            return
        }

        if (students.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyBox(Icons.Default.People, "No ${terms.partyPlural} registered", "Register ${terms.partyPlural.lowercase()} to scan ID cards, mark attendance & collect monthly fees.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenStudents) {
                    Icon(Icons.Default.PersonAdd, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Register First ${terms.partySingular}")
                }
            }
            return
        }

        // ==================== SUB-TAB 0: ATTENDANCE ====================
        if (subTab == 0) {
            val cls = selectedClass ?: classes.first()
            val enrolledStudents = remember(students, cls.id) {
                val enrolled = students.filter { cls.id in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
                enrolled.ifEmpty { students }
            }
            val attMapForDay = remember(attendance, cls.id, dateKey) {
                attendance.filter { it.classId == cls.id && it.dateKey == dateKey }.associateBy { it.studentId }
            }
            val presentCount = remember(attMapForDay) { attMapForDay.values.count { it.status == "PRESENT" } }
            val lateCount = remember(attMapForDay) { attMapForDay.values.count { it.status == "LATE" } }
            val absentCount = remember(attMapForDay) { attMapForDay.values.count { it.status == "ABSENT" } }

            val filteredStudents = remember(enrolledStudents, search, attFilter, attMapForDay, paidMapForMonth, cls) {
                val q = search.trim()
                enrolledStudents.filter { st ->
                    val matchQ = q.isEmpty() || st.name.contains(q, true) || st.studentCode.contains(q, true) || st.phone.contains(q, true) || st.parentPhone.contains(q, true)
                    val rec = attMapForDay[st.id]
                    val netFee = TuitionHelpers.calculateNetFeeCents(cls.monthlyFeeCents, st.feeConcessionPercent)
                    val isPaid = netFee == 0L || "${st.id}_${cls.id}" in paidMapForMonth
                    val matchF = when (attFilter) {
                        1 -> rec?.status == "PRESENT" || rec?.status == "LATE"
                        2 -> rec?.status == "ABSENT"
                        3 -> !isPaid
                        else -> true
                    }
                    matchQ && matchF
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Live Gate Scan Banner (after QR/Barcode ID scan!)
                scanFeedback?.let { fb ->
                    item {
                        val bg = when {
                            !fb.found -> RoseBg
                            fb.feePaidForMonth -> EmeraldBg
                            else -> AmberBg
                        }
                        val fg = when {
                            !fb.found -> RoseDanger
                            fb.feePaidForMonth -> EmeraldPay
                            else -> Color(0xFFB45309)
                        }
                        Surface(
                            color = bg,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.2.dp, fg.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(fb.message, color = fg, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { scanFeedback = null }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Close, "Dismiss", tint = fg, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (fb.found && !fb.feePaidForMonth && fb.student != null && fb.targetClass != null) {
                                    Button(
                                        onClick = { feeDialogTarget = fb.student to fb.targetClass },
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(40.dp)
                                    ) {
                                        Icon(Icons.Default.Payments, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Collect ${TuitionHelpers.formatMonthLabel(fb.monthKey)} Fee (${Money.format(fb.netFeeCents, cur)}) Now", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Attendance Stats + Quick Bulk Actions
                item {
                    PosCard {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                StatusBadge("Present: $presentCount", EmeraldPay, EmeraldBg)
                                StatusBadge("Late: $lateCount", AmberWarn, AmberBg)
                                StatusBadge("Absent: $absentCount", RoseDanger, RoseBg)
                                StatusBadge("Total: ${enrolledStudents.size}", BrandBlue, BrandBlueSoft)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PosChip("All", attFilter == 0, { attFilter = 0 })
                                PosChip("Present", attFilter == 1, { attFilter = 1 })
                                PosChip("Absent", attFilter == 2, { attFilter = 2 })
                                PosChip("Fee Unpaid", attFilter == 3, { attFilter = 3 })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onMarkRemainingAbsent(cls, enrolledStudents, attMapForDay.keys, dateKey) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("Mark Remaining Absent", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val msg = buildString {
                                            appendLine("*${shop.name}* — Attendance Summary")
                                            appendLine("Class: ${cls.name} (${cls.grade})")
                                            appendLine("Date: $dateKey")
                                            appendLine("Present: $presentCount | Late: $lateCount | Absent: $absentCount / ${enrolledStudents.size}")
                                            val absNames = enrolledStudents.filter { attMapForDay[it.id]?.status == "ABSENT" }.map { it.name }
                                            if (absNames.isNotEmpty()) {
                                                appendLine("\nAbsent: ${absNames.joinToString(", ")}")
                                            }
                                        }
                                        openWhatsAppMessage(context, "", msg, onNotify)
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Share, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("WhatsApp", fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }

                items(filteredStudents, key = { it.id }) { st ->
                    val rec = attMapForDay[st.id]
                    val netFee = TuitionHelpers.calculateNetFeeCents(cls.monthlyFeeCents, st.feeConcessionPercent)
                    val paidRec = paidMapForMonth["${st.id}_${cls.id}"]
                    val isFree = netFee == 0L
                    val isPaid = isFree || paidRec != null

                    PosCard {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(st.name, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(st.studentCode, fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusBadge(
                                        text = when {
                                            isFree -> "Free Card"
                                            isPaid -> "${TuitionHelpers.formatMonthLabel(monthKey)} Paid ✓"
                                            else -> "Fee Unpaid • ${Money.format(netFee, cur)}"
                                        },
                                        fg = if (isPaid) EmeraldPay else RoseDanger,
                                        bg = if (isPaid) EmeraldBg else RoseBg
                                    )
                                    if (!isPaid) {
                                        Surface(
                                            onClick = { feeDialogTarget = st to cls },
                                            color = BrandBlue,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text("Pay", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                        }
                                    }
                                }
                            }
                            // 1-Tap P / L / A buttons
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                AttendanceStatePill("P", rec?.status == "PRESENT", EmeraldPay) { onMarkAttendance(cls, st, dateKey, "PRESENT") }
                                AttendanceStatePill("L", rec?.status == "LATE", AmberWarn) { onMarkAttendance(cls, st, dateKey, "LATE") }
                                AttendanceStatePill("A", rec?.status == "ABSENT", RoseDanger) { onMarkAttendance(cls, st, dateKey, "ABSENT") }
                            }
                        }
                    }
                }
            }
        } else {
            // ==================== SUB-TAB 1: MONTHLY CLASS FEES (පන්ති සල්ලි) ====================
            val classMap = remember(classes) { classes.associateBy { it.id } }
            data class FeeRowModel(
                val student: TuitionStudentEntity,
                val cls: TuitionClassEntity,
                val netFeeCents: Long,
                val payment: TuitionFeePaymentEntity?
            ) {
                val isFree: Boolean get() = netFeeCents == 0L
                val isPaid: Boolean get() = isFree || payment != null
            }

            val allFeeRows = remember(students, classes, selectedClassId, paidMapForMonth) {
                val rows = mutableListOf<FeeRowModel>()
                students.forEach { st ->
                    val enrolled = TuitionHelpers.parseEnrolledClassIds(st.enrolledClassIds)
                    val targetIds = if (selectedClassId.isNotBlank()) {
                        if (selectedClassId in enrolled || enrolled.isEmpty()) listOf(selectedClassId) else emptyList()
                    } else {
                        if (enrolled.isNotEmpty()) enrolled.toList() else classes.take(1).map { it.id }
                    }
                    targetIds.forEach { cid ->
                        val cls = classMap[cid] ?: return@forEach
                        val net = TuitionHelpers.calculateNetFeeCents(cls.monthlyFeeCents, st.feeConcessionPercent)
                        val pay = paidMapForMonth["${st.id}_$cid"]
                        rows += FeeRowModel(st, cls, net, pay)
                    }
                }
                rows.sortedWith(compareBy<FeeRowModel> { it.isPaid }.thenBy { it.student.name })
            }

            val paidRowsCount = remember(allFeeRows) { allFeeRows.count { it.isPaid } }
            val collectedTotal = remember(allFeeRows) { allFeeRows.sumOf { it.payment?.amountCents ?: 0L } }
            val pendingTotal = remember(allFeeRows) { allFeeRows.filter { !it.isPaid }.sumOf { it.netFeeCents } }

            val visibleRows = remember(allFeeRows, search, feeFilter) {
                val q = search.trim()
                allFeeRows.filter { r ->
                    val matchQ = q.isEmpty() || r.student.name.contains(q, true) || r.student.studentCode.contains(q, true) || r.cls.name.contains(q, true) || r.student.parentPhone.contains(q, true)
                    val matchF = when (feeFilter) {
                        1 -> !r.isPaid
                        2 -> r.isPaid
                        else -> true
                    }
                    matchQ && matchF
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    PosCard {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Collected (${TuitionHelpers.formatMonthLabel(monthKey)})", fontSize = 11.sp, color = InkSubtle)
                                    Text(Money.format(collectedTotal, cur), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = EmeraldPay)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Pending ($paidRowsCount/${allFeeRows.size} Paid)", fontSize = 11.sp, color = InkSubtle)
                                    Text(Money.format(pendingTotal, cur), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = if (pendingTotal > 0) RoseDanger else EmeraldPay)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PosChip("All (${allFeeRows.size})", feeFilter == 0, { feeFilter = 0 })
                                PosChip("Unpaid (${allFeeRows.size - paidRowsCount})", feeFilter == 1, { feeFilter = 1 })
                                PosChip("Paid ($paidRowsCount)", feeFilter == 2, { feeFilter = 2 })
                            }
                        }
                    }
                }

                items(visibleRows, key = { "${it.student.id}_${it.cls.id}" }) { row ->
                    PosCard(borderColor = if (row.isPaid) EmeraldPay.copy(alpha = 0.35f) else null) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(row.student.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(row.student.studentCode, fontSize = 11.5.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                    }
                                    Text(
                                        "${row.cls.name} • ${TuitionHelpers.concessionLabel(row.student.feeConcessionPercent)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkSubtle
                                    )
                                }
                                StatusBadge(
                                    text = when {
                                        row.isFree -> "Free Card"
                                        row.payment != null -> "PAID ✓"
                                        else -> Money.format(row.netFeeCents, cur)
                                    },
                                    fg = if (row.isPaid) EmeraldPay else RoseDanger,
                                    bg = if (row.isPaid) EmeraldBg else RoseBg
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                if (row.payment != null) {
                                    Text(
                                        "${row.payment.receiptNumber} • ${row.payment.paymentMethod} • ${Money.formatDate(row.payment.paidAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldPay
                                    )
                                } else if (row.isFree) {
                                    Text("100% Free Card Concession", style = MaterialTheme.typography.labelSmall, color = EmeraldPay)
                                } else {
                                    val reminderPhone = row.student.parentPhone.ifBlank { row.student.phone }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = { feeDialogTarget = row.student to row.cls },
                                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Default.Payments, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("Collect Fee", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        if (reminderPhone.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    val msg = "ආයුබෝවන්!\n${shop.name} — ${row.cls.name} පන්තියේ ${TuitionHelpers.formatMonthLabel(monthKey)} මාසික ගාස්තුව (${Money.format(row.netFeeCents, cur)}) ${row.student.name} (${row.student.studentCode}) සඳහා තවම ගෙවා නොමැති බව කාරුණිකව මතක් කරමු.\nස්තූතියි!"
                                                    openWhatsAppMessage(context, reminderPhone, msg, onNotify)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Icon(Icons.Default.Send, null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Remind", fontSize = 11.5.sp)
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

    // Collect Tuition Fee Dialog
    feeDialogTarget?.let { (student, cls) ->
        val defaultAmt = TuitionHelpers.calculateNetFeeCents(cls.monthlyFeeCents, student.feeConcessionPercent)
        var amtStr by remember(student.id, cls.id, monthKey) { mutableStateOf(Money.formatInput(defaultAmt)) }
        var method by remember { mutableStateOf("CASH") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { feeDialogTarget = null },
            title = {
                Column {
                    Text("Collect Class Fee (පන්ති ගාස්තු)", fontWeight = FontWeight.ExtraBold)
                    Text("${student.name} (${student.studentCode}) • ${cls.name}", style = MaterialTheme.typography.labelMedium, color = BrandBlue)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusBadge("Month: ${TuitionHelpers.formatMonthLabel(monthKey)} ($monthKey)", BrandBlueDark, BrandBlueSoft)
                    if (student.feeConcessionPercent > 0.0) {
                        StatusBadge("Card Type: ${TuitionHelpers.concessionLabel(student.feeConcessionPercent)}", EmeraldPay, EmeraldBg)
                    }
                    OutlinedTextField(
                        value = amtStr,
                        onValueChange = { amtStr = it },
                        label = { Text("Fee Amount ($cur)*") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CASH", "CARD", "BANK").forEach { m ->
                            PosChip(m, method == m, { method = m })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cents = Money.parseToCents(amtStr)
                        feeDialogTarget = null
                        onCollectFee(student, cls, monthKey, cents, method, note) { sale, items ->
                            lastReceipt = sale to items
                            scanFeedback = scanFeedback?.let { fb ->
                                if (fb.student?.id == student.id && fb.targetClass?.id == cls.id) {
                                    fb.copy(feePaidForMonth = true, message = "${student.name} (${student.studentCode}) • PRESENT ✓ • Fee PAID ✓")
                                } else fb
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Save & Issue Receipt", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { feeDialogTarget = null }) { Text("Cancel") } }
        )
    }

    // Fee Receipt Preview + Thermal Print + WhatsApp Share Dialog
    lastReceipt?.let { (sale, items) ->
        var printing by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { lastReceipt = null },
            title = { Text("Fee Receipt Issued ✓", fontWeight = FontWeight.ExtraBold, color = EmeraldPay) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReceiptPreviewCard(shop = shop, sale = sale, items = items)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            ReceiptAndReportExporter.shareReceiptText(context, shop, sale, items)
                                .onFailure { onNotify("Share failed") }
                        }
                    ) {
                        Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WhatsApp")
                    }
                    Button(
                        enabled = !printing,
                        onClick = {
                            printing = true
                            scope.launch {
                                ThermalPrinter.printReceipt(context, shop, sale, items)
                                    .onSuccess { onNotify("Fee receipt printed ✓") }
                                    .onFailure { onNotify(it.localizedMessage ?: "Connect printer in Printer Setup") }
                                printing = false
                            }
                        }
                    ) {
                        Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (printing) "Printing..." else "Print")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { lastReceipt = null }) { Text("Done") } }
        )
    }
}

@Composable
private fun AttendanceStatePill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.size(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp
            )
        }
    }
}

// =========================================================================================
// 3. TUITION CLASSES / SUBJECTS SCREEN
// =========================================================================================

@Composable
fun TuitionClassesScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    classes: List<TuitionClassEntity>,
    students: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    feePayments: List<TuitionFeePaymentEntity>,
    onSaveClass: (TuitionClassEntity) -> Unit,
    onDeleteClass: (String) -> Unit,
    onOpenClassAttendance: (String) -> Unit,
    onOpenClassFees: (String) -> Unit
) {
    val cur = shop.currency
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val monthKey = remember { TuitionHelpers.currentMonthKey() }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionClassEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionClassEntity?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${terms.itemPlural} (${profile.iconEmoji})", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                        Text("Manage subjects, grades, schedules & monthly fees", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                    }
                    StatusBadge("${classes.size} Active", BrandBlue, BrandBlueSoft)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (classes.isEmpty()) {
                EmptyBox(Icons.Default.School, "No ${terms.itemPlural} yet", "Tap '+ Add ${terms.itemSingular}' below to add your classes and monthly fees.")
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(classes, key = { it.id }) { cls ->
                        val enrolledCount = students.count { cls.id in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
                        val todayPresent = attendance.count { it.classId == cls.id && it.dateKey == todayKey && (it.status == "PRESENT" || it.status == "LATE") }
                        val monthPaid = feePayments.count { it.classId == cls.id && it.monthKey == monthKey }
                        PosCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(Modifier.weight(1f)) {
                                        Text(cls.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                                        Text(
                                            listOf(cls.grade, cls.subject, cls.teacherName).filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkSubtle
                                        )
                                        if (cls.schedule.isNotBlank()) {
                                            Text("🕒 ${cls.schedule}", style = MaterialTheme.typography.labelSmall, color = BrandBlue)
                                        }
                                    }
                                    StatusBadge("${Money.format(cls.monthlyFeeCents, cur)}/mo", EmeraldPay, EmeraldBg)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    StatusBadge("$enrolledCount ${terms.partyPlural}", BrandBlue, BrandBlueSoft)
                                    StatusBadge("Today: $todayPresent", EmeraldPay, EmeraldBg)
                                    StatusBadge("Paid: $monthPaid", AmberWarn, AmberBg)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(
                                            onClick = { onOpenClassAttendance(cls.id) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) { Text(terms.navPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                        OutlinedButton(
                                            onClick = { onOpenClassFees(cls.id) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) { Text("Fees", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    }
                                    Row {
                                        IconButton(onClick = { editing = cls; showEditor = true }) { Icon(Icons.Default.Edit, "Edit") }
                                        IconButton(onClick = { deleteTarget = cls }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { editing = null; showEditor = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Add ${terms.itemSingular}", fontWeight = FontWeight.Bold) },
            containerColor = BrandBlue,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showEditor) {
        var name by remember { mutableStateOf(editing?.name.orEmpty()) }
        var subject by remember { mutableStateOf(editing?.subject ?: profile.defaultCategories.firstOrNull().orEmpty().ifBlank { "Mathematics" }) }
        var grade by remember { mutableStateOf(editing?.grade ?: "Grade 11 (O/L)") }
        var teacher by remember { mutableStateOf(editing?.teacherName.orEmpty()) }
        var schedule by remember { mutableStateOf(editing?.schedule.orEmpty()) }
        var feeStr by remember { mutableStateOf(editing?.let { Money.formatInput(it.monthlyFeeCents) }.orEmpty()) }

        val subjectOpts = remember(profile.defaultCategories) {
            (profile.defaultCategories + BusinessProfileCatalog.TUITION_SUBJECTS).distinct().map { PosDropdownOption(it, it) }
        }
        val gradeOpts = remember { BusinessProfileCatalog.TUITION_GRADES.map { PosDropdownOption(it, it) } }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editing == null) "Add ${terms.itemSingular}" else "Edit ${terms.itemSingular}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("${terms.itemSingular} Name* (e.g. Grade 11 Maths)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = "Subject / Category (▼)",
                        selectedLabel = subject,
                        options = subjectOpts,
                        allowCustom = true,
                        onSelect = { subject = it.label }
                    )
                    PosDropdownField(
                        label = "Grade / Batch (▼)",
                        selectedLabel = grade,
                        options = gradeOpts,
                        allowCustom = true,
                        onSelect = { grade = it.label }
                    )
                    OutlinedTextField(
                        value = feeStr,
                        onValueChange = { feeStr = it },
                        label = { Text("Monthly Fee ($cur)*") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("Teacher / Instructor") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = schedule, onValueChange = { schedule = it }, label = { Text("Day & Time (e.g. Sat 8:00 AM)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSaveClass(
                            (editing ?: TuitionClassEntity(id = "", shopId = shop.id, name = name.trim())).copy(
                                name = name.trim(),
                                subject = subject.trim(),
                                grade = grade.trim(),
                                teacherName = teacher.trim(),
                                schedule = schedule.trim(),
                                monthlyFeeCents = Money.parseToCents(feeStr)
                            )
                        )
                        showEditor = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { cls ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove ${cls.name}?") },
            text = { Text("Past fee receipts and attendance records remain preserved in reports.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = { onDeleteClass(cls.id); deleteTarget = null }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

// =========================================================================================
// 4. TUITION STUDENTS DIRECTORY + ID CARD BARCODE STICKER PRINTER
// =========================================================================================

@Composable
fun TuitionStudentsScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    classes: List<TuitionClassEntity>,
    students: List<TuitionStudentEntity>,
    feePayments: List<TuitionFeePaymentEntity>,
    barcodeLabelConfig: BarcodeLabelConfig,
    onSaveStudent: (TuitionStudentEntity) -> Unit,
    onSaveStudentsBatch: (List<TuitionStudentEntity>) -> Unit = { list -> list.forEach(onSaveStudent) },
    onImportStudentsSpreadsheet: (ByteArray, String, String) -> Unit = { _, _, _ -> },
    onDeleteStudent: (String) -> Unit,
    onOpenScannerForId: ((String) -> Unit) -> Unit,
    onOpenStudentFees: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val terms = profile.terminology
    val monthKey = remember { TuitionHelpers.currentMonthKey() }
    var search by remember { mutableStateOf("") }
    var classFilterId by remember { mutableStateOf("") }
    var showRapidAdd by remember { mutableStateOf(false) }
    var showBulkImportDialog by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var idCardTarget by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var printingBulkIds by remember { mutableStateOf(false) }

    val studentImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment.orEmpty()
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                bytes to fileName
            }.onSuccess { (bytes, fname) ->
                if (bytes.isEmpty()) {
                    onNotify("Selected file is empty")
                } else {
                    showBulkImportDialog = false
                    onImportStudentsSpreadsheet(bytes, fname, classFilterId)
                }
            }.onFailure {
                onNotify("Could not read file: ${it.localizedMessage ?: "Permission denied"}")
            }
        }
    }

    val classMap = remember(classes) { classes.associateBy { it.id } }
    val paidPairs = remember(feePayments, monthKey) {
        feePayments.filter { it.monthKey == monthKey }.map { "${it.studentId}_${it.classId}" }.toSet()
    }
    val filterOptions = remember(classes) {
        listOf(PosDropdownOption("", "All ${terms.itemPlural}")) + classes.map { PosDropdownOption(it.id, it.name, it.grade) }
    }

    val filtered = remember(students, search, classFilterId) {
        val q = search.trim()
        students.filter { st ->
            val matchQ = q.isEmpty() || st.name.contains(q, true) || st.studentCode.contains(q, true) || st.phone.contains(q, true) || st.parentPhone.contains(q, true) || st.schoolName.contains(q, true)
            val matchC = classFilterId.isBlank() || classFilterId in TuitionHelpers.parseEnrolledClassIds(st.enrolledClassIds)
            matchQ && matchC
        }
    }

    // Full-Screen Rapid Student Entry Mode (stays open until user explicitly exits!)
    if (showRapidAdd) {
        RapidStudentEntryScreen(
            shopId = shop.id,
            terms = terms,
            classes = classes,
            initialClassId = classFilterId,
            onScanId = onOpenScannerForId,
            onSaveBatch = onSaveStudentsBatch,
            onNotify = onNotify,
            onClose = { showRapidAdd = false }
        )
        return
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${terms.partyPlural} (සිසුන්)", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                            Text("${students.size} registered • Rapid Add & Excel/Phone Import", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (filtered.isNotEmpty()) {
                                IconButton(
                                    enabled = !printingBulkIds,
                                    onClick = {
                                        printingBulkIds = true
                                        scope.launch {
                                            val jobs = filtered.map { st ->
                                                val p = ProductEntity(id = st.id, shopId = shop.id, name = st.name, barcode = st.studentCode, unit = st.grade)
                                                BarcodePrintJobItem(p, st.studentCode, 1)
                                            }
                                            ThermalPrinter.printBarcodeLabels(
                                                context,
                                                shop,
                                                jobs,
                                                barcodeLabelConfig.copy(showShopName = true, showPrice = false, showBarcodeText = true)
                                            ).onSuccess {
                                                onNotify("Printed ${jobs.size} ${terms.partySingular} ID stickers ✓")
                                            }.onFailure {
                                                onNotify(it.localizedMessage ?: "Connect sticker printer in Printer Setup")
                                            }
                                            printingBulkIds = false
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.QrCode2, "Print All ID Stickers", tint = EmeraldPay)
                                }
                            }
                            FilledTonalButton(
                                onClick = { showBulkImportDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = BrandBlueSoft,
                                    contentColor = BrandBlueDark
                                )
                            ) {
                                Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Excel / Import", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search name, Student ID, phone or school") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (classes.isNotEmpty()) {
                        PosDropdownField(
                            label = "Filter by ${terms.itemSingular} (▼)",
                            selectedLabel = classMap[classFilterId]?.name ?: "All ${terms.itemPlural}",
                            options = filterOptions,
                            onSelect = { classFilterId = it.value }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (filtered.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyBox(Icons.Default.People, "No ${terms.partyPlural} yet", "Tap '+ Add ${terms.partyPlural}' for rapid continuous entry, or 'Excel / Import' to upload your class list at once!")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showRapidAdd = true }) {
                            Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Rapid Add")
                        }
                        OutlinedButton(onClick = { showBulkImportDialog = true }) {
                            Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Excel / Phone Import")
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { st ->
                        val enrolledIds = TuitionHelpers.parseEnrolledClassIds(st.enrolledClassIds)
                        val enrolledClasses = enrolledIds.mapNotNull { classMap[it] }
                        val contactPhone = st.parentPhone.ifBlank { st.phone }

                        PosCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(st.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                                            StatusBadge(st.studentCode, BrandBlueDark, BrandBlueSoft)
                                        }
                                        val sub = listOf(st.grade, st.schoolName, contactPhone).filter { it.isNotBlank() }.joinToString(" • ")
                                        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                    }
                                    if (st.feeConcessionPercent > 0.0) {
                                        StatusBadge(TuitionHelpers.concessionLabel(st.feeConcessionPercent), EmeraldPay, EmeraldBg)
                                    }
                                }

                                if (enrolledClasses.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                        enrolledClasses.take(3).forEach { c ->
                                            val paid = TuitionHelpers.calculateNetFeeCents(c.monthlyFeeCents, st.feeConcessionPercent) == 0L || "${st.id}_${c.id}" in paidPairs
                                            StatusBadge(
                                                "${c.name}: ${if (paid) "✓" else "Due"}",
                                                if (paid) EmeraldPay else RoseDanger,
                                                if (paid) EmeraldBg else RoseBg
                                            )
                                        }
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        OutlinedButton(
                                            onClick = { idCardTarget = st },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Default.QrCode2, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("ID Card", fontSize = 11.5.sp)
                                        }
                                        if (enrolledClasses.isNotEmpty()) {
                                            FilledTonalButton(
                                                onClick = { onOpenStudentFees(enrolledClasses.first().id) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) { Text("Fees", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (contactPhone.isNotBlank()) {
                                            IconButton(onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$contactPhone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                            }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Call, "Call", tint = EmeraldPay, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        IconButton(onClick = { editing = st; showEditor = true }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.Edit, "Edit", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deleteTarget = st }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showRapidAdd = true },
            icon = { Icon(Icons.Default.PersonAdd, null) },
            text = { Text("Add ${terms.partyPlural}", fontWeight = FontWeight.Bold) },
            containerColor = BrandBlue,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    // Bulk Import & Separate PC Excel / Phone Sample Templates Modal (Matches Inventory Screen!)
    if (showBulkImportDialog) {
        val classNamesList = remember(classes) { classes.map { it.name } }
        AlertDialog(
            onDismissRequest = { showBulkImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.TableChart, null, tint = BrandBlue)
                    Column {
                        Text("Bulk Student Import & Templates", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                        Text("Excel හා Phone මගින් සිසුන් ඔක්කොම එක පාර Import කරන්න", fontSize = 11.5.sp, color = InkSubtle)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. IMPORT FILLED FILE
                    Surface(
                        color = BrandBlueSoft,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("1. Import Filled File (Excel / Phone)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = BrandBlueDark)
                            Text(
                                "Fill කළ .xlsx (Excel / Sheets) හෝ Phone Form එකෙන් save කළ .csv file එක මෙතනින් තෝරන්න. නැති පන්ති පවා ඉබේම සෑදේ!",
                                fontSize = 12.sp,
                                color = InkMuted
                            )
                            Button(
                                onClick = { studentImportLauncher.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose File & Import (.xlsx / .csv)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // 2. EXCEL SAMPLE (PC / EXCEL / SHEETS)
                    PosCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("2. Excel Sample File (PC / Excel)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            Text(
                                "Computer / Excel / Google Sheets වලින් සිසුන් ටික Type කරන්න පහසු Sample .xlsx file එක (උදාහරණ + සිංහල Guide සහිතයි).",
                                fontSize = 12.sp,
                                color = InkSubtle
                            )
                            OutlinedButton(
                                onClick = {
                                    ReceiptAndReportExporter.downloadExcelStudentTemplate(context, classNamesList)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved ZELVO-Excel-Student-Template.xlsx in Downloads/ZELVO ✓" else "Excel Student Sample ready ✓")
                                        }
                                        .onFailure { onNotify("Could not generate Excel template") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                                Spacer(Modifier.width(6.dp))
                                Text("Download Excel Sample (.xlsx)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // 3. PHONE SAMPLE FILL FILES
                    PosCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("3. Phone Sample Fill (පෝන් එකෙන් Fill කරන්න)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            Text(
                                "Excel නැතුව පෝන් එකේ Chrome වලින්ම සිසුන් Type කරලා Import File එක හදාගන්න (හෝ Mobile Sheet එක ගන්න).",
                                fontSize = 12.sp,
                                color = InkSubtle
                            )
                            Button(
                                onClick = {
                                    ReceiptAndReportExporter.downloadPhoneEasyFillStudentsForm(context, shop.name, classNamesList)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved ZELVO-Phone-Student-Fill.html in Downloads/ZELVO! Open in Chrome ✓" else "Phone Fill Form ready — open in Chrome ✓")
                                        }
                                        .onFailure { onNotify("Could not generate Phone form") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Smartphone, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download Phone Easy-Fill Form", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    ReceiptAndReportExporter.downloadPhoneCompactStudentTemplate(context, classNamesList)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved ZELVO-Phone-Student-Sheet.xlsx in Downloads/ZELVO ✓" else "Phone Sheet ready ✓")
                                        }
                                        .onFailure { onNotify("Could not generate Phone sheet") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.TableView, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                                Spacer(Modifier.width(6.dp))
                                Text("Download Mobile Sheet (.xlsx)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // 4. EXPORT CURRENT STUDENTS LIST
                    if (students.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                ReceiptAndReportExporter.exportStudentsExcelXlsx(context, students, classes)
                                    .onSuccess { saved ->
                                        onNotify(if (saved) "Exported ${students.size} students to Downloads/ZELVO ✓" else "Export ready ✓")
                                    }
                                    .onFailure { onNotify("Export failed") }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export Current ${students.size} ${terms.partyPlural} (.xlsx)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBulkImportDialog = false }) { Text("Close") } }
        )
    }

    // Add / Edit Student Dialog
    if (showEditor) {
        var name by remember { mutableStateOf(editing?.name.orEmpty()) }
        var studentCode by remember { mutableStateOf(editing?.studentCode.orEmpty()) }
        var grade by remember { mutableStateOf(editing?.grade ?: "Grade 11 (O/L)") }
        var school by remember { mutableStateOf(editing?.schoolName.orEmpty()) }
        var phone by remember { mutableStateOf(editing?.phone.orEmpty()) }
        var parentName by remember { mutableStateOf(editing?.parentName.orEmpty()) }
        var parentPhone by remember { mutableStateOf(editing?.parentPhone.orEmpty()) }
        var concessionPct by remember { mutableDoubleStateOf(editing?.feeConcessionPercent ?: 0.0) }
        var notes by remember { mutableStateOf(editing?.notes.orEmpty()) }
        val selectedClassIds = remember(editing) {
            mutableStateListOf<String>().apply {
                val parsed = TuitionHelpers.parseEnrolledClassIds(editing?.enrolledClassIds.orEmpty())
                if (parsed.isNotEmpty()) addAll(parsed)
                else if (classes.size == 1) add(classes.first().id)
            }
        }
        val gradeOpts = remember { BusinessProfileCatalog.TUITION_GRADES.map { PosDropdownOption(it, it) } }
        val concessionOpts = remember {
            listOf(
                PosDropdownOption("0", "Full Fee (0% Off)", "Standard monthly fee"),
                PosDropdownOption("50", "Half Card (50% Off)", "Pays 50% of monthly fee"),
                PosDropdownOption("100", "Free Card (100% Free)", "No monthly fee charged")
            )
        }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editing == null) "Register ${terms.partySingular}" else "Edit ${terms.partySingular}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("${terms.partySingular} Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = studentCode,
                        onValueChange = { studentCode = it },
                        label = { Text("ID / Barcode (blank = Auto ST1001)") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { onOpenScannerForId { scanned -> studentCode = scanned.trim() } }) {
                                Icon(Icons.Default.QrCodeScanner, "Scan ID", tint = BrandBlue)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    PosDropdownField(
                        label = "Grade / Batch (▼)",
                        selectedLabel = grade,
                        options = gradeOpts,
                        allowCustom = true,
                        onSelect = { grade = it.label }
                    )
                    OutlinedTextField(value = school, onValueChange = { school = it }, label = { Text("School / Institution") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("${terms.partySingular} Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = parentName, onValueChange = { parentName = it }, label = { Text("Parent / Guardian Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = parentPhone, onValueChange = { parentPhone = it }, label = { Text("Parent WhatsApp / Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())

                    PosDropdownField(
                        label = "Fee Card Type (▼)",
                        selectedLabel = TuitionHelpers.concessionLabel(concessionPct),
                        options = concessionOpts,
                        onSelect = { concessionPct = it.value.toDoubleOrNull() ?: 0.0 }
                    )

                    if (classes.isNotEmpty()) {
                        Text("Enrolled ${terms.itemPlural} (Tap to select):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            classes.forEach { c ->
                                val isEnrolled = c.id in selectedClassIds
                                PosChip(
                                    label = "${if (isEnrolled) "✓ " else ""}${c.name} (${c.grade})",
                                    selected = isEnrolled,
                                    onClick = {
                                        if (isEnrolled) selectedClassIds.remove(c.id) else selectedClassIds.add(c.id)
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSaveStudent(
                            (editing ?: TuitionStudentEntity(id = "", shopId = shop.id, studentCode = studentCode, name = name.trim())).copy(
                                name = name.trim(),
                                studentCode = studentCode.trim(),
                                grade = grade.trim(),
                                schoolName = school.trim(),
                                phone = phone.trim(),
                                parentName = parentName.trim(),
                                parentPhone = parentPhone.trim(),
                                enrolledClassIds = TuitionHelpers.formatEnrolledClassIds(selectedClassIds),
                                feeConcessionPercent = concessionPct,
                                notes = notes.trim()
                            )
                        )
                        showEditor = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }

    // Student ID Card Barcode Sticker Preview + Print Dialog (reuses saved 30x15 / 40x30 sticker size!)
    idCardTarget?.let { st ->
        var busy by remember { mutableStateOf(false) }
        val effectiveDims = remember(shop, barcodeLabelConfig) {
            ThermalPrinter.resolveEffectiveLabelDimensions(shop, barcodeLabelConfig)
        }
        val previewW = if (effectiveDims.isTwoUp) 280 else effectiveDims.dotWidthPx
        val previewH = if (effectiveDims.isTwoUp) 216 else effectiveDims.dotHeightPx
        val previewRatio = (previewW.toFloat() / previewH.coerceAtLeast(1).toFloat()).coerceIn(1.2f, 2.5f)
        val bmp = remember(st, shop.name, previewW, previewH) {
            BarcodeUtils.generateLabelBitmap(
                shopName = shop.name,
                productName = st.name,
                priceText = st.grade.ifBlank { terms.partySingular },
                barcodeValue = st.studentCode,
                widthPx = previewW,
                heightPx = previewH,
                config = barcodeLabelConfig.copy(showShopName = true, showPrice = true, showBarcodeText = true)
            )
        }
        AlertDialog(
            onDismissRequest = { idCardTarget = null },
            title = {
                Column {
                    Text("${terms.partySingular} ID Barcode Sticker", fontWeight = FontWeight.ExtraBold)
                    Text("Size: ${effectiveDims.displayLabel} • Scan at gate for Attendance", style = MaterialTheme.typography.labelSmall, color = EmeraldPay)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier.fillMaxWidth().aspectRatio(previewRatio)
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Student ID Barcode",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(4.dp)
                        )
                    }
                    Text("Code: ${st.studentCode}", fontWeight = FontWeight.Bold, color = BrandBlue)
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val dummyProduct = ProductEntity(
                                id = st.id,
                                shopId = shop.id,
                                name = st.name,
                                barcode = st.studentCode,
                                unit = st.grade,
                                sellingPriceCents = 0L
                            )
                            val job = BarcodePrintJobItem(dummyProduct, st.studentCode, 1)
                            ThermalPrinter.printBarcodeLabels(
                                context,
                                shop,
                                listOf(job),
                                barcodeLabelConfig.copy(showShopName = true, showPrice = false, showBarcodeText = true)
                            ).onSuccess {
                                onNotify("Printed ${st.name} ID sticker (${effectiveDims.displayLabel}) ✓")
                            }.onFailure {
                                onNotify(it.localizedMessage ?: "Connect sticker printer in Printer Setup")
                            }
                            busy = false
                        }
                    }
                ) {
                    Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (busy) "Printing..." else "Print ID Sticker")
                }
            },
            dismissButton = { TextButton(onClick = { idCardTarget = null }) { Text("Close") } }
        )
    }

    deleteTarget?.let { st ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove ${st.name}?") },
            text = { Text("Past fee receipts and attendance records remain preserved.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = { onDeleteStudent(st.id); deleteTarget = null }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

private data class StudentDraftRow(
    val id: String = "stu_${UUID.randomUUID().toString().take(10)}",
    val name: String = "",
    val studentCode: String = "",
    val grade: String = "Grade 11 (O/L)",
    val parentPhone: String = "",
    val parentName: String = "",
    val phone: String = "",
    val schoolName: String = "",
    val enrolledClassIds: Set<String> = emptySet(),
    val concessionPct: Double = 0.0,
    val notes: String = "",
    val showMore: Boolean = false,
    val isSaved: Boolean = false
)

/**
 * Full-Screen Rapid Continuous Student Registration — stays open until the user explicitly exits!
 * Select a default Class & Grade once at the top, then rapidly add student after student down the page
 * with '+' or Scan ID, auto-saving as you go.
 */
@Composable
private fun RapidStudentEntryScreen(
    shopId: String,
    terms: BusinessTerminology,
    classes: List<TuitionClassEntity>,
    initialClassId: String,
    onScanId: ((String) -> Unit) -> Unit,
    onSaveBatch: (List<TuitionStudentEntity>) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val defaultCls = classes.firstOrNull { it.id == initialClassId } ?: classes.firstOrNull()
    var defaultClassId by remember { mutableStateOf(defaultCls?.id.orEmpty()) }
    var defaultGrade by remember { mutableStateOf(defaultCls?.grade?.takeIf { it.isNotBlank() && it != "All Grades" } ?: "Grade 11 (O/L)") }

    var rows by remember {
        mutableStateOf(
            listOf(
                StudentDraftRow(
                    grade = defaultGrade,
                    enrolledClassIds = if (defaultClassId.isNotBlank()) setOf(defaultClassId) else emptySet()
                )
            )
        )
    }
    var totalSavedSession by remember { mutableIntStateOf(0) }
    var askExitConfirm by remember { mutableStateOf(false) }

    val classOptions = remember(classes) {
        listOf(PosDropdownOption("", "No Default Class")) + classes.map { PosDropdownOption(it.id, it.name, it.grade) }
    }
    val gradeOptions = remember { BusinessProfileCatalog.TUITION_GRADES.map { PosDropdownOption(it, it) } }
    val concessionOptions = remember {
        listOf(
            PosDropdownOption("0", "Full Fee (0%)", "Standard monthly fee"),
            PosDropdownOption("50", "Half Card (50%)", "50% off monthly fee"),
            PosDropdownOption("100", "Free Card (100%)", "No monthly fee")
        )
    }

    fun toEntity(r: StudentDraftRow): TuitionStudentEntity = TuitionStudentEntity(
        id = r.id,
        shopId = shopId,
        studentCode = r.studentCode.trim(),
        name = r.name.trim(),
        grade = r.grade.trim(),
        phone = r.phone.trim().ifBlank { r.parentPhone.trim() },
        parentName = r.parentName.trim(),
        parentPhone = r.parentPhone.trim(),
        schoolName = r.schoolName.trim(),
        enrolledClassIds = TuitionHelpers.formatEnrolledClassIds(r.enrolledClassIds),
        feeConcessionPercent = r.concessionPct,
        notes = r.notes.trim()
    )

    fun saveUnsavedRows(appendBlankAfter: Boolean = false): Int {
        val toSave = rows.filter { !it.isSaved && it.name.isNotBlank() }
        if (toSave.isNotEmpty()) {
            onSaveBatch(toSave.map { toEntity(it) })
            totalSavedSession += toSave.size
            rows = rows.map { if (!it.isSaved && it.name.isNotBlank()) it.copy(isSaved = true) else it }
        }
        if (appendBlankAfter) {
            val nextClassIds = if (defaultClassId.isNotBlank()) setOf(defaultClassId) else rows.lastOrNull()?.enrolledClassIds.orEmpty()
            val nextGrade = defaultGrade.ifBlank { rows.lastOrNull()?.grade ?: "Grade 11 (O/L)" }
            rows = rows + StudentDraftRow(grade = nextGrade, enrolledClassIds = nextClassIds)
            scope.launch { listState.animateScrollToItem(rows.lastIndex) }
        }
        return toSave.size
    }

    fun handleScanNextId() {
        onScanId { raw ->
            val clean = raw.trim()
            if (clean.isEmpty()) return@onScanId
            val last = rows.lastOrNull()
            if (last != null && !last.isSaved && last.studentCode.isBlank() && last.name.isBlank()) {
                rows = rows.dropLast(1) + last.copy(studentCode = clean)
            } else {
                saveUnsavedRows(appendBlankAfter = false)
                val nextClassIds = if (defaultClassId.isNotBlank()) setOf(defaultClassId) else emptySet()
                rows = rows + StudentDraftRow(studentCode = clean, grade = defaultGrade, enrolledClassIds = nextClassIds)
                scope.launch { listState.animateScrollToItem(rows.lastIndex) }
            }
        }
    }

    val unsavedValidCount = rows.count { !it.isSaved && it.name.isNotBlank() }

    fun requestClose() {
        if (unsavedValidCount > 0) askExitConfirm = true else onClose()
    }

    BackHandler { requestClose() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { requestClose() }) { Icon(Icons.Default.ArrowBack, "Back") }
                            Column {
                                Text("Rapid Add ${terms.partyPlural}", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                Text(
                                    "Saved this session: $totalSavedSession • පහළට එක දිගට ඇඩ් කරන්න",
                                    fontSize = 11.sp,
                                    color = EmeraldPay,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        TextButton(onClick = { requestClose() }) {
                            Text("Done", fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                        }
                    }
                    // Sticky Default Class + Grade Pickers (auto-applied to every new row!)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (classes.isNotEmpty()) {
                            PosDropdownField(
                                label = "Default ${terms.itemSingular} (▼)",
                                selectedLabel = classes.firstOrNull { it.id == defaultClassId }?.name ?: "None",
                                options = classOptions,
                                onSelect = { opt ->
                                    defaultClassId = opt.value
                                    val c = classes.firstOrNull { it.id == opt.value }
                                    if (c != null && c.grade.isNotBlank() && c.grade != "All Grades") {
                                        defaultGrade = c.grade
                                    }
                                    // Update current blank unsaved last row too
                                    val last = rows.lastOrNull()
                                    if (last != null && !last.isSaved && last.name.isBlank()) {
                                        rows = rows.dropLast(1) + last.copy(
                                            grade = defaultGrade,
                                            enrolledClassIds = if (defaultClassId.isNotBlank()) setOf(defaultClassId) else emptySet()
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1.1f)
                            )
                        }
                        PosDropdownField(
                            label = "Default Grade (▼)",
                            selectedLabel = defaultGrade,
                            options = gradeOptions,
                            allowCustom = true,
                            onSelect = { opt ->
                                defaultGrade = opt.label
                                val last = rows.lastOrNull()
                                if (last != null && !last.isSaved && last.name.isBlank()) {
                                    rows = rows.dropLast(1) + last.copy(grade = defaultGrade)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { handleScanNextId() },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan ID", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        FilledTonalButton(
                            onClick = { saveUnsavedRows(appendBlankAfter = true) },
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = BrandBlueSoft, contentColor = BrandBlueDark),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("+ Next", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                        }
                        Button(
                            enabled = unsavedValidCount > 0,
                            onClick = {
                                val count = saveUnsavedRows(appendBlankAfter = false)
                                if (count > 0) onNotify("Saved $count ${terms.partyPlural.lowercase()} ✓")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save ($unsavedValidCount)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                        }
                    }
                }
            }
        }
    ) { pad ->
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().padding(pad)
        ) {
            itemsIndexed(rows, key = { _, r -> r.id }) { index, row ->
                fun updateRow(transform: (StudentDraftRow) -> StudentDraftRow) {
                    rows = rows.map { if (it.id == row.id) transform(it).copy(isSaved = false) else it }
                }

                PosCard(borderColor = if (row.isSaved) EmeraldPay.copy(alpha = 0.5f) else BrandBlue.copy(alpha = 0.25f)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusBadge("#${index + 1}", BrandBlueDark, BrandBlueSoft)
                                if (row.isSaved) StatusBadge("Saved ✓", EmeraldPay, EmeraldBg)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { rows = rows.map { if (it.id == row.id) it.copy(showMore = !it.showMore) else it } },
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text(if (row.showMore) "Less ▲" else "More ▼", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                if (rows.size > 1) {
                                    IconButton(
                                        onClick = { rows = rows.filterNot { it.id == row.id } },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Close, "Remove Row", tint = RoseDanger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        // Essential fast fields (Name + Parent Phone + optional ID)
                        OutlinedTextField(
                            value = row.name,
                            onValueChange = { v -> updateRow { it.copy(name = v) } },
                            label = { Text("${terms.partySingular} Name* (සිසුවාගේ නම)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = row.parentPhone,
                                onValueChange = { v -> updateRow { it.copy(parentPhone = v) } },
                                label = { Text("Parent Phone / WA") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.weight(1.1f)
                            )
                            OutlinedTextField(
                                value = row.studentCode,
                                onValueChange = { v -> updateRow { it.copy(studentCode = v) } },
                                label = { Text("ID (Auto)") },
                                singleLine = true,
                                trailingIcon = {
                                    IconButton(
                                        onClick = { onScanId { scanned -> updateRow { it.copy(studentCode = scanned.trim()) } } },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.QrCodeScanner, "Scan", tint = BrandBlue, modifier = Modifier.size(17.dp))
                                    }
                                },
                                modifier = Modifier.weight(0.95f)
                            )
                        }

                        if (row.showMore) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                PosDropdownField(
                                    label = "Grade (▼)",
                                    selectedLabel = row.grade,
                                    options = gradeOptions,
                                    allowCustom = true,
                                    onSelect = { opt -> updateRow { it.copy(grade = opt.label) } },
                                    modifier = Modifier.weight(1f)
                                )
                                PosDropdownField(
                                    label = "Fee Card (▼)",
                                    selectedLabel = TuitionHelpers.concessionLabel(row.concessionPct),
                                    options = concessionOptions,
                                    onSelect = { opt -> updateRow { it.copy(concessionPct = opt.value.toDoubleOrNull() ?: 0.0) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = row.schoolName,
                                    onValueChange = { v -> updateRow { it.copy(schoolName = v) } },
                                    label = { Text("School") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = row.parentName,
                                    onValueChange = { v -> updateRow { it.copy(parentName = v) } },
                                    label = { Text("Parent Name") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (classes.isNotEmpty()) {
                                Text("Enrolled ${terms.itemPlural}:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = InkSubtle)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    classes.forEach { c ->
                                        val enr = c.id in row.enrolledClassIds
                                        PosChip(
                                            label = "${if (enr) "✓ " else ""}${c.name}",
                                            selected = enr,
                                            onClick = {
                                                updateRow {
                                                    val next = if (enr) it.enrolledClassIds - c.id else it.enrolledClassIds + c.id
                                                    it.copy(enrolledClassIds = next)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (askExitConfirm) {
        AlertDialog(
            onDismissRequest = { askExitConfirm = false },
            title = { Text("Save $unsavedValidCount unsaved ${terms.partyPlural.lowercase()}?") },
            text = { Text("Do you want to save the remaining students before leaving?") },
            confirmButton = {
                Button(onClick = {
                    saveUnsavedRows(appendBlankAfter = false)
                    askExitConfirm = false
                    onClose()
                }) { Text("Save & Close") }
            },
            dismissButton = {
                TextButton(onClick = { askExitConfirm = false; onClose() }) { Text("Discard") }
            }
        )
    }
}
