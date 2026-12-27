package com.lankapos.app.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
import java.net.URLEncoder
import java.util.UUID

private fun shareCompanyText(context: android.content.Context, text: String, title: String, onNotify: (String) -> Unit) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { onNotify("Could not open share menu") }
}

private fun openEmployeeWhatsApp(context: android.content.Context, phone: String, text: String, onNotify: (String) -> Unit) {
    val digits = phone.filter { it.isDigit() }.let {
        if (it.startsWith("0") && it.length == 10) "94${it.drop(1)}" else it
    }
    val encoded = runCatching { URLEncoder.encode(text, "UTF-8") }.getOrDefault(text)
    val uri = if (digits.isNotBlank()) Uri.parse("https://wa.me/$digits?text=$encoded")
    else Uri.parse("https://wa.me/?text=$encoded")
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        shareCompanyText(context, text, "Share Message", onNotify)
    }
}

private fun dialEmployeePhone(context: android.content.Context, phone: String, onNotify: (String) -> Unit) {
    val clean = phone.trim()
    if (clean.isBlank()) {
        onNotify("No phone number saved")
        return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { onNotify("Could not open dialer") }
}

// =========================================================================================
// 1. COMPANY ATTENDANCE DASHBOARD (CLEAN — NO BARCODE / NO POS / NO CASH DRAWER)
// =========================================================================================

@Composable
fun CompanyAttendanceDashboardScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    activeUserLabel: String,
    currentUser: CloudUserInfo?,
    isSuperAdmin: Boolean = false,
    activeRepCode: String = "",
    globalBanner: String = "",
    adminNotice: String = "",
    availableUpdate: AppUpdateInfo? = null,
    syncState: CloudSyncState,
    pendingSyncCount: Int,
    onOpenDailyAttendance: (String) -> Unit,
    onOpenMonthlyReport: () -> Unit,
    onOpenDepartments: () -> Unit,
    onOpenEmployees: () -> Unit,
    onQuickSeedDepartments: () -> Unit,
    onOpenBusinessProfiles: () -> Unit,
    onOpenLock: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenAdminPanel: () -> Unit = {},
    onOpenRepPortal: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val monthKey = remember { TuitionHelpers.currentMonthKey() }
    val monthLabel = remember(monthKey) { TuitionHelpers.formatMonthLabel(monthKey) }
    var showAccountMenu by remember { mutableStateOf(false) }
    var askSignOut by remember { mutableStateOf(false) }

    val todayMap = remember(attendance, todayKey) {
        attendance.filter { it.dateKey == todayKey }.associateBy { it.studentId }
    }
    val todayPresent = remember(todayMap) { todayMap.values.count { it.status == CompanyAttendanceHelpers.STATUS_PRESENT } }
    val todayLate = remember(todayMap) { todayMap.values.count { it.status == CompanyAttendanceHelpers.STATUS_LATE } }
    val todayHalfOrLeave = remember(todayMap) {
        todayMap.values.count { it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY || it.status == CompanyAttendanceHelpers.STATUS_LEAVE }
    }
    val todayAbsent = remember(todayMap) { todayMap.values.count { it.status == CompanyAttendanceHelpers.STATUS_ABSENT } }
    val todayOnDuty = todayPresent + todayLate
    val todayUnmarked = (employees.size - todayMap.size).coerceAtLeast(0)
    val todayPct = if (employees.isEmpty()) 0 else ((todayOnDuty * 100) / employees.size).coerceIn(0, 100)

    val monthRecords = remember(attendance, monthKey) { attendance.filter { it.dateKey.startsWith(monthKey) } }
    val monthSummary = remember(monthRecords) {
        CompanyAttendanceHelpers.summarizeRecords(monthRecords.map { it.status to it.note })
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(R.drawable.zelvo_logo),
                        contentDescription = "ZELVO",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            shop.name,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = onOpenBusinessProfiles,
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFE0F2FE)
                            ) {
                                Text(
                                    "${profile.iconEmoji} ${profile.displayName}",
                                    color = Color(0xFF0369A1),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                activeUserLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSubtle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isSuperAdmin) {
                        Surface(
                            onClick = onOpenAdminPanel,
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0F172A)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AdminPanelSettings, "Owner Admin", tint = Color(0xFF4ADE80), modifier = Modifier.size(16.dp))
                                Text("Admin", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    if (activeRepCode.isNotBlank()) {
                        Surface(
                            onClick = onOpenRepPortal,
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF064E3B)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Badge, "Sales Rep Portal", tint = Color(0xFFA7F3D0), modifier = Modifier.size(15.dp))
                                Text("#$activeRepCode", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    IconButton(onClick = onOpenLock, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Lock, "Lock", tint = InkSubtle, modifier = Modifier.size(19.dp))
                    }
                    if (currentUser != null) {
                        Box {
                            Surface(
                                onClick = { showAccountMenu = true },
                                shape = CircleShape,
                                color = BrandBlue,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(currentUser.initial, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                }
                            }
                            DropdownMenu(expanded = showAccountMenu, onDismissRequest = { showAccountMenu = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(currentUser.label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(currentUser.email, fontSize = 11.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    },
                                    onClick = { showAccountMenu = false }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(if (pendingSyncCount > 0) "Sync Now ($pendingSyncCount)" else "Sync Cloud") },
                                    leadingIcon = { Icon(Icons.Default.CloudSync, null, tint = EmeraldPay) },
                                    onClick = { showAccountMenu = false; onSyncNow() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sign Out", color = RoseDanger, fontWeight = FontWeight.Bold) },
                                    leadingIcon = { Icon(Icons.Default.Logout, null, tint = RoseDanger) },
                                    onClick = { showAccountMenu = false; askSignOut = true }
                                )
                            }
                        }
                    } else {
                        Surface(onClick = onOpenSignIn, shape = RoundedCornerShape(10.dp), color = BrandBlueSoft) {
                            Row(
                                Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Login, null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                                Text("Sign In", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // In-App Update Banner
        if (availableUpdate != null) {
            item {
                Surface(
                    onClick = onOpenUpdate,
                    shape = RoundedCornerShape(16.dp),
                    color = EmeraldBg,
                    border = BorderStroke(1.2.dp, EmeraldPay),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.SystemUpdate, null, tint = EmeraldPay, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text("ZELVO v${availableUpdate.versionName} Update Available!", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = Color(0xFF065F46))
                            Text("Tap to update inside app — all attendance data stays 100% safe.", fontSize = 11.sp, color = Color(0xFF047857))
                        }
                        StatusBadge("Update", Color.White, EmeraldPay)
                    }
                }
            }
        }

        if (globalBanner.isNotBlank() || adminNotice.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmberBg,
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Campaign, null, tint = AmberWarn, modifier = Modifier.size(20.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (globalBanner.isNotBlank()) Text(globalBanner, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF78350F))
                            if (adminNotice.isNotBlank()) Text(adminNotice, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = Color(0xFF92400E))
                        }
                    }
                }
            }
        }

        // Hero Today's Workforce Attendance Card
        item {
            Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF0369A1))))
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(color = Color.White.copy(alpha = 0.16f), shape = RoundedCornerShape(10.dp)) {
                                Text(
                                    "Today • $todayKey",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Text(
                                "${departments.size} ${terms.itemPlural} • ${employees.size} ${terms.partyPlural}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    "$todayOnDuty / ${employees.size}",
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFeatureSettings = "tnum",
                                        fontSize = 34.sp
                                    ),
                                    color = Color.White
                                )
                                Text(
                                    "On Duty Today (පැමිණි සේවකයින්)",
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 12.sp
                                )
                            }
                            Surface(
                                color = if (todayPct >= 80) EmeraldPay else if (todayPct >= 50) AmberWarn else Color.White.copy(alpha = 0.22f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    "$todayPct%",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 20.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            CompanyHeroStat("Present", todayPresent.toString())
                            CompanyHeroStat("Late", todayLate.toString())
                            CompanyHeroStat("Half / Leave", todayHalfOrLeave.toString())
                            CompanyHeroStat("Absent", todayAbsent.toString())
                            CompanyHeroStat("Pending", todayUnmarked.toString())
                        }
                    }
                }
            }
        }

        // Two Clean Primary Actions (NO Barcode / NO Fees / NO POS)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onOpenDailyAttendance("") },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.15f).height(56.dp)
                ) {
                    Icon(Icons.Default.FactCheck, null)
                    Spacer(Modifier.width(7.dp))
                    Text(terms.primaryActionLabel, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onOpenMonthlyReport,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(56.dp)
                ) {
                    Icon(Icons.Default.Assessment, null)
                    Spacer(Modifier.width(6.dp))
                    Text(terms.secondaryActionLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // First-time quick setup guide if no departments or employees yet
        if (departments.isEmpty() || employees.isEmpty()) {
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
                            "1) මුලින්ම ${terms.itemPlural} (අංශ / Shifts) සකසන්න.\n2) ඉන්පසු ${terms.partyPlural} ඇඩ් කරන්න (Rapid Add හෝ Excel Import).\n3) Barcode හෝ POS කරදර නැතිව 1-Tap එකෙන් Present / Late / Half-Day / Leave / Absent, In-Out වෙලාව සහ OT සටහන් කර මාසික Excel වාර්තාව ගන්න!",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (departments.isEmpty()) {
                                Button(onClick = onQuickSeedDepartments, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Auto-Add ${terms.itemPlural}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else {
                                OutlinedButton(onClick = onOpenDepartments, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add ${terms.itemSingular}")
                                }
                            }
                            Button(
                                onClick = onOpenEmployees,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add ${terms.partyPlural}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Monthly Summary & Quick Export Card
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosCard(onClick = onOpenMonthlyReport, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$monthLabel Attendance", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text("${monthSummary.attendancePercent}%", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = BrandBlue)
                        Text("Payable: ${CompanyAttendanceHelpers.formatDays(monthSummary.payableDays)} man-days", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                    }
                }
                PosCard(onClick = onOpenMonthlyReport, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$monthLabel Total OT", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text("${CompanyAttendanceHelpers.formatHours(monthSummary.totalOtHours)} hrs", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = EmeraldPay)
                        Text("Leave: ${monthSummary.leaveDays} • Absent: ${monthSummary.absentDays}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                    }
                }
            }
        }

        // Quick 3 Utility Tiles (Only what's relevant!)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompanyShortcutTile(Icons.Default.Apartment, terms.itemPlural, Modifier.weight(1f), onOpenDepartments)
                CompanyShortcutTile(Icons.Default.People, terms.partyPlural, Modifier.weight(1f), onOpenEmployees)
                CompanyShortcutTile(Icons.Default.TableChart, "Excel Sheet", Modifier.weight(1f)) {
                    if (employees.isEmpty()) {
                        onNotify("Add ${terms.partyPlural.lowercase()} first to export Excel sheet")
                    } else {
                        ReceiptAndReportExporter.exportCompanyMonthlyAttendanceXlsx(
                            context = context,
                            companyName = shop.name,
                            monthKey = monthKey,
                            departments = departments,
                            employees = employees,
                            attendance = attendance
                        ).onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                    }
                }
            }
        }

        // Today's Department Breakdown
        if (departments.isNotEmpty()) {
            item {
                Text(
                    "Today by ${terms.itemSingular}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(departments, key = { it.id }) { dept ->
                val deptEmps = remember(employees, dept.id) {
                    employees.filter { dept.id in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
                }
                val deptOnDuty = remember(deptEmps, todayMap) {
                    deptEmps.count {
                        val st = todayMap[it.id]?.status
                        st == CompanyAttendanceHelpers.STATUS_PRESENT || st == CompanyAttendanceHelpers.STATUS_LATE
                    }
                }
                val pct = if (deptEmps.isEmpty()) 0f else (deptOnDuty.toFloat() / deptEmps.size.toFloat()).coerceIn(0f, 1f)
                PosCard(onClick = { onOpenDailyAttendance(dept.id) }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(dept.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (dept.schedule.isNotBlank() || dept.teacherName.isNotBlank()) {
                                    Text(
                                        listOf(dept.schedule, dept.teacherName.takeIf { it.isNotBlank() }?.let { "Lead: $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" • "),
                                        fontSize = 11.5.sp,
                                        color = InkSubtle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            StatusBadge(
                                "$deptOnDuty / ${deptEmps.size}",
                                if (deptEmps.isNotEmpty() && deptOnDuty == deptEmps.size) EmeraldPay else BrandBlueDark,
                                if (deptEmps.isNotEmpty() && deptOnDuty == deptEmps.size) EmeraldBg else BrandBlueSoft
                            )
                        }
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = if (pct >= 0.8f) EmeraldPay else BrandBlue,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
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
private fun CompanyHeroStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 10.5.sp)
    }
}

@Composable
private fun CompanyShortcutTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    PosCard(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, null, tint = BrandBlue, modifier = Modifier.size(22.dp))
            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// =========================================================================================
// 2. DAILY ROLL-CALL & MONTHLY ATTENDANCE SHEET (NO BARCODE SCANNER!)
// =========================================================================================

@Composable
fun CompanyDailyAttendanceScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    initialSubTab: Int = 0, // 0 = Daily Roll-Call, 1 = Monthly Sheet
    initialDeptId: String = "",
    onOpenDepartments: () -> Unit,
    onOpenEmployees: () -> Unit,
    onMarkAttendance: (TuitionClassEntity?, TuitionStudentEntity, String, String, CompanyAttendanceMeta) -> Unit,
    onBulkMarkStatus: (TuitionClassEntity?, List<TuitionStudentEntity>, Set<String>, String, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val terms = profile.terminology
    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    var selectedDeptId by remember(initialDeptId) { mutableStateOf(initialDeptId) }
    var dateKey by remember { mutableStateOf(TuitionHelpers.todayDateKey()) }
    var monthKey by remember { mutableStateOf(TuitionHelpers.currentMonthKey()) }
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Present, 2=Late, 3=Half/Leave, 4=Absent, 5=Unmarked

    var editTimeTarget by remember { mutableStateOf<Pair<TuitionStudentEntity, TuitionAttendanceEntity?>?>(null) }
    var historyEmployee by remember { mutableStateOf<TuitionStudentEntity?>(null) }

    val deptMap = remember(departments) { departments.associateBy { it.id } }
    val selectedDept = remember(departments, selectedDeptId) { departments.firstOrNull { it.id == selectedDeptId } }
    val deptOptions = remember(departments, terms) {
        listOf(PosDropdownOption("", "All ${terms.itemPlural}", "Show everyone")) +
            departments.map { d ->
                PosDropdownOption(d.id, d.name, d.schedule.ifBlank { d.teacherName })
            }
    }

    val scopedEmployees = remember(employees, selectedDeptId) {
        if (selectedDeptId.isBlank()) employees
        else employees.filter { selectedDeptId in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
    }

    val dayMap = remember(attendance, dateKey) {
        attendance.filter { it.dateKey == dateKey }.associateBy { it.studentId }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (subTab == 0) "Daily Attendance (පැමිණීම)" else "Monthly Sheet (වාර්තාව)",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PosChip("Daily", subTab == 0, { subTab = 0 })
                        PosChip("Monthly", subTab == 1, { subTab = 1 })
                    }
                }

                if (departments.isNotEmpty()) {
                    PosDropdownField(
                        label = "${terms.itemSingular} (▼ තෝරන්න)",
                        selectedLabel = selectedDept?.name ?: "All ${terms.itemPlural}",
                        options = deptOptions,
                        onSelect = { selectedDeptId = it.value }
                    )
                }

                if (subTab == 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { dateKey = CompanyAttendanceHelpers.shiftDateKey(dateKey, -1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ChevronLeft, "Previous Day")
                            }
                            Text(
                                if (dateKey == TuitionHelpers.todayDateKey()) "Today ($dateKey)" else dateKey,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                            IconButton(onClick = { dateKey = CompanyAttendanceHelpers.shiftDateKey(dateKey, 1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ChevronRight, "Next Day")
                            }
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
                                Icon(Icons.Default.ChevronLeft, "Previous Month", tint = BrandBlueDark)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(TuitionHelpers.formatMonthLabel(monthKey), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = BrandBlueDark)
                                Text("Monthly Attendance & OT Register ($monthKey)", fontSize = 10.5.sp, color = InkSubtle)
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
                    placeholder = { Text("Search ${terms.partySingular.lowercase()} name, Emp No or role") },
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

        if (employees.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyBox(Icons.Default.People, "No ${terms.partyPlural} yet", "Add your ${terms.partyPlural.lowercase()} first to mark daily attendance & generate monthly Excel sheets.")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (departments.isEmpty()) {
                        OutlinedButton(onClick = onOpenDepartments) { Text("Add ${terms.itemPlural}") }
                    }
                    Button(onClick = onOpenEmployees) {
                        Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Add ${terms.partyPlural}")
                    }
                }
            }
            return
        }

        if (subTab == 0) {
            // ================= DAILY ROLL-CALL =================
            val filteredEmps = remember(scopedEmployees, search, statusFilter, dayMap) {
                val q = search.trim()
                scopedEmployees.filter { emp ->
                    val matchQ = q.isEmpty() || emp.name.contains(q, true) || emp.studentCode.contains(q, true) ||
                        emp.grade.contains(q, true) || emp.phone.contains(q, true)
                    val st = dayMap[emp.id]?.status
                    val matchStatus = when (statusFilter) {
                        1 -> st == CompanyAttendanceHelpers.STATUS_PRESENT
                        2 -> st == CompanyAttendanceHelpers.STATUS_LATE
                        3 -> st == CompanyAttendanceHelpers.STATUS_HALF_DAY || st == CompanyAttendanceHelpers.STATUS_LEAVE
                        4 -> st == CompanyAttendanceHelpers.STATUS_ABSENT
                        5 -> st == null
                        else -> true
                    }
                    matchQ && matchStatus
                }
            }
            val presentCount = scopedEmployees.count { dayMap[it.id]?.status == CompanyAttendanceHelpers.STATUS_PRESENT }
            val lateCount = scopedEmployees.count { dayMap[it.id]?.status == CompanyAttendanceHelpers.STATUS_LATE }
            val halfLeaveCount = scopedEmployees.count {
                val st = dayMap[it.id]?.status
                st == CompanyAttendanceHelpers.STATUS_HALF_DAY || st == CompanyAttendanceHelpers.STATUS_LEAVE
            }
            val absentCount = scopedEmployees.count { dayMap[it.id]?.status == CompanyAttendanceHelpers.STATUS_ABSENT }
            val unmarkedCount = (scopedEmployees.size - scopedEmployees.count { dayMap[it.id] != null }).coerceAtLeast(0)

            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Filter chips row
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PosChip("All (${scopedEmployees.size})", statusFilter == 0, { statusFilter = 0 }) }
                        item { PosChip("Present ($presentCount)", statusFilter == 1, { statusFilter = 1 }) }
                        item { PosChip("Late ($lateCount)", statusFilter == 2, { statusFilter = 2 }) }
                        item { PosChip("Half/Leave ($halfLeaveCount)", statusFilter == 3, { statusFilter = 3 }) }
                        item { PosChip("Absent ($absentCount)", statusFilter == 4, { statusFilter = 4 }) }
                        item { PosChip("Unmarked ($unmarkedCount)", statusFilter == 5, { statusFilter = 5 }) }
                    }
                }

                // Fast Bulk Action Row
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val markedIds = scopedEmployees.mapNotNull { if (dayMap[it.id] != null) it.id else null }.toSet()
                                onBulkMarkStatus(selectedDept, scopedEmployees, markedIds, dateKey, CompanyAttendanceHelpers.STATUS_PRESENT)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DoneAll, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("All Present", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val markedIds = scopedEmployees.mapNotNull { if (dayMap[it.id] != null) it.id else null }.toSet()
                                onBulkMarkStatus(selectedDept, scopedEmployees, markedIds, dateKey, CompanyAttendanceHelpers.STATUS_ABSENT)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Rest Absent", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseDanger, maxLines = 1)
                        }
                        FilledTonalIconButton(
                            onClick = {
                                val scopeLabel = selectedDept?.name ?: "All ${terms.itemPlural}"
                                val text = buildString {
                                    appendLine("🏢 ${shop.name} — Daily Attendance")
                                    appendLine("📅 Date: $dateKey | $scopeLabel")
                                    appendLine("────────────────────")
                                    appendLine("✅ Present: $presentCount")
                                    appendLine("⏰ Late: $lateCount")
                                    appendLine("🟡 Half-Day / Leave: $halfLeaveCount")
                                    appendLine("❌ Absent: $absentCount")
                                    if (unmarkedCount > 0) appendLine("⬜ Unmarked: $unmarkedCount")
                                    val absList = scopedEmployees.filter {
                                        val s = dayMap[it.id]?.status
                                        s == CompanyAttendanceHelpers.STATUS_ABSENT || s == CompanyAttendanceHelpers.STATUS_LEAVE
                                    }
                                    if (absList.isNotEmpty()) {
                                        appendLine()
                                        appendLine("Absent / Leave:")
                                        absList.forEach { e ->
                                            val st = CompanyAttendanceHelpers.statusShortLabel(dayMap[e.id]?.status.orEmpty())
                                            appendLine("• ${e.name} (${e.studentCode}) - $st")
                                        }
                                    }
                                }
                                shareCompanyText(context, text, "Share Daily Attendance", onNotify)
                            }
                        ) {
                            Icon(Icons.Default.Share, "Share Daily Summary", tint = BrandBlue)
                        }
                    }
                }

                if (filteredEmps.isEmpty()) {
                    item {
                        PosCard {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text("No matching ${terms.partyPlural.lowercase()} in this filter", color = InkSubtle)
                            }
                        }
                    }
                } else {
                    items(filteredEmps, key = { it.id }) { emp ->
                        val rec = dayMap[emp.id]
                        val meta = remember(rec?.note) { CompanyAttendanceHelpers.parseMeta(rec?.note) }
                        val empDept = remember(emp.enrolledClassIds, deptMap, selectedDept) {
                            selectedDept ?: TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                                .firstOrNull()?.let { deptMap[it] }
                        }

                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(emp.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            StatusBadge(emp.studentCode, BrandBlueDark, BrandBlueSoft)
                                        }
                                        val sub = listOf(emp.grade, empDept?.name).filterNotNull().filter { it.isNotBlank() }.joinToString(" • ")
                                        if (sub.isNotBlank()) {
                                            Text(sub, fontSize = 11.5.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (rec != null) {
                                        val (fg, bg) = companyStatusColors(rec.status)
                                        StatusBadge(CompanyAttendanceHelpers.statusShortLabel(rec.status), fg, bg)
                                    }
                                }

                                // 5-Button One-Tap Status Bar
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    AttendanceStatusPill("Present", rec?.status == CompanyAttendanceHelpers.STATUS_PRESENT, EmeraldPay, EmeraldBg, Modifier.weight(1f)) {
                                        val inTime = meta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_PRESENT, meta.copy(checkIn = inTime))
                                    }
                                    AttendanceStatusPill("Late", rec?.status == CompanyAttendanceHelpers.STATUS_LATE, AmberWarn, AmberBg, Modifier.weight(0.85f)) {
                                        val inTime = meta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_LATE, meta.copy(checkIn = inTime))
                                    }
                                    AttendanceStatusPill("Half", rec?.status == CompanyAttendanceHelpers.STATUS_HALF_DAY, Color(0xFF0369A1), Color(0xFFE0F2FE), Modifier.weight(0.82f)) {
                                        val inTime = meta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_HALF_DAY, meta.copy(checkIn = inTime))
                                    }
                                    AttendanceStatusPill("Leave", rec?.status == CompanyAttendanceHelpers.STATUS_LEAVE, Color(0xFF7C3AED), Color(0xFFF3E8FF), Modifier.weight(0.88f)) {
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_LEAVE, meta.copy(checkIn = "", checkOut = "", otHours = 0.0))
                                    }
                                    AttendanceStatusPill("Absent", rec?.status == CompanyAttendanceHelpers.STATUS_ABSENT, RoseDanger, RoseBg, Modifier.weight(0.95f)) {
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_ABSENT, meta.copy(checkIn = "", checkOut = "", otHours = 0.0))
                                    }
                                }

                                // Time / Clock-Out / OT Strip (only shown once marked!)
                                if (rec != null) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            if (meta.checkIn.isNotBlank()) {
                                                Text("In ${meta.checkIn}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = EmeraldPay)
                                            }
                                            if (meta.checkOut.isNotBlank()) {
                                                Text("Out ${meta.checkOut}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
                                            }
                                            if (meta.otHours > 0.0) {
                                                StatusBadge("OT ${CompanyAttendanceHelpers.formatHours(meta.otHours)}h", Color(0xFF7C3AED), Color(0xFFF3E8FF))
                                            }
                                            if (meta.remark.isNotBlank()) {
                                                Text(meta.remark, fontSize = 11.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if ((rec.status == CompanyAttendanceHelpers.STATUS_PRESENT || rec.status == CompanyAttendanceHelpers.STATUS_LATE || rec.status == CompanyAttendanceHelpers.STATUS_HALF_DAY) && meta.checkOut.isBlank()) {
                                                TextButton(
                                                    onClick = {
                                                        val nowTime = CompanyAttendanceHelpers.formatClockHHmm()
                                                        onMarkAttendance(empDept, emp, dateKey, rec.status, meta.copy(checkOut = nowTime))
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Icon(Icons.Default.Logout, null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(3.dp))
                                                    Text("Out", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            TextButton(
                                                onClick = { editTimeTarget = emp to rec },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Icon(Icons.Default.Schedule, null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text("Time / OT", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ================= MONTHLY SHEET & EXCEL EXPORT =================
            val monthAtt = remember(attendance, monthKey) { attendance.filter { it.dateKey.startsWith(monthKey) } }
            val byEmpMonth = remember(monthAtt) { monthAtt.groupBy { it.studentId } }
            val filteredMonthEmps = remember(scopedEmployees, search) {
                val q = search.trim()
                if (q.isEmpty()) scopedEmployees
                else scopedEmployees.filter {
                    it.name.contains(q, true) || it.studentCode.contains(q, true) || it.grade.contains(q, true)
                }
            }
            val scopedIds = remember(scopedEmployees) { scopedEmployees.map { it.id }.toSet() }
            val scopedMonthAtt = remember(monthAtt, scopedIds) { monthAtt.filter { it.studentId in scopedIds } }
            val overallMonth = remember(scopedMonthAtt) {
                CompanyAttendanceHelpers.summarizeRecords(scopedMonthAtt.map { it.status to it.note })
            }

            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Overall Monthly Summary + Export Buttons
                item {
                    PosCard(borderColor = BrandBlue.copy(alpha = 0.35f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${TuitionHelpers.formatMonthLabel(monthKey)} Overview", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                StatusBadge("${overallMonth.attendancePercent}% Avg", BrandBlueDark, BrandBlueSoft)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MiniMetric("Present", overallMonth.presentDays.toString(), EmeraldPay)
                                MiniMetric("Late", overallMonth.lateDays.toString(), AmberWarn)
                                MiniMetric("Half", overallMonth.halfDays.toString(), Color(0xFF0369A1))
                                MiniMetric("Leave", overallMonth.leaveDays.toString(), Color(0xFF7C3AED))
                                MiniMetric("Absent", overallMonth.absentDays.toString(), RoseDanger)
                                MiniMetric("OT", "${CompanyAttendanceHelpers.formatHours(overallMonth.totalOtHours)}h", BrandBlueDark)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        ReceiptAndReportExporter.exportCompanyMonthlyAttendanceXlsx(
                                            context = context,
                                            companyName = shop.name,
                                            monthKey = monthKey,
                                            departments = departments,
                                            employees = scopedEmployees,
                                            attendance = scopedMonthAtt
                                        ).onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1.25f)
                                ) {
                                    Icon(Icons.Default.TableChart, null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Export Excel (.xlsx)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val report = buildString {
                                            appendLine("🏢 ${shop.name} — ${TuitionHelpers.formatMonthLabel(monthKey)} Attendance")
                                            appendLine("Team: ${selectedDept?.name ?: "All ${terms.itemPlural}"} (${scopedEmployees.size})")
                                            appendLine("Avg Attendance: ${overallMonth.attendancePercent}% | Total OT: ${CompanyAttendanceHelpers.formatHours(overallMonth.totalOtHours)} hrs")
                                            appendLine("────────────────────")
                                            scopedEmployees.forEach { e ->
                                                val s = CompanyAttendanceHelpers.summarizeRecords(byEmpMonth[e.id].orEmpty().map { it.status to it.note })
                                                appendLine("• ${e.name} (${e.studentCode}): Payable ${CompanyAttendanceHelpers.formatDays(s.payableDays)}d | P:${s.presentDays} L:${s.lateDays} H:${s.halfDays} Lv:${s.leaveDays} A:${s.absentDays}${if (s.totalOtHours > 0) " | OT:${CompanyAttendanceHelpers.formatHours(s.totalOtHours)}h" else ""}")
                                            }
                                        }
                                        shareCompanyText(context, report, "Share Monthly Attendance Report", onNotify)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }

                items(filteredMonthEmps, key = { it.id }) { emp ->
                    val recs = byEmpMonth[emp.id].orEmpty()
                    val sum = remember(recs) { CompanyAttendanceHelpers.summarizeRecords(recs.map { it.status to it.note }) }
                    val empDeptName = remember(emp.enrolledClassIds, deptMap) {
                        TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).mapNotNull { deptMap[it]?.name }.joinToString(", ")
                    }
                    PosCard(onClick = { historyEmployee = emp }) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(emp.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                        StatusBadge(emp.studentCode, BrandBlueDark, BrandBlueSoft)
                                    }
                                    val sub = listOf(emp.grade, empDeptName).filter { it.isNotBlank() }.joinToString(" • ")
                                    if (sub.isNotBlank()) Text(sub, fontSize = 11.5.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                StatusBadge(
                                    "${sum.attendancePercent}%",
                                    if (sum.attendancePercent >= 80) EmeraldPay else if (sum.attendancePercent >= 60) AmberWarn else RoseDanger,
                                    if (sum.attendancePercent >= 80) EmeraldBg else if (sum.attendancePercent >= 60) AmberBg else RoseBg
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MiniMetric("Payable", "${CompanyAttendanceHelpers.formatDays(sum.payableDays)}d", BrandBlueDark)
                                MiniMetric("P", sum.presentDays.toString(), EmeraldPay)
                                MiniMetric("L", sum.lateDays.toString(), AmberWarn)
                                MiniMetric("½", sum.halfDays.toString(), Color(0xFF0369A1))
                                MiniMetric("Lv", sum.leaveDays.toString(), Color(0xFF7C3AED))
                                MiniMetric("A", sum.absentDays.toString(), RoseDanger)
                                MiniMetric("OT", "${CompanyAttendanceHelpers.formatHours(sum.totalOtHours)}h", Color(0xFF7C3AED))
                            }
                        }
                    }
                }
            }
        }
    }

    // Time / OT / Remark Editor Dialog
    editTimeTarget?.let { (emp, rec) ->
        val existingMeta = remember(rec?.note) { CompanyAttendanceHelpers.parseMeta(rec?.note) }
        var status by remember(rec?.status) { mutableStateOf(rec?.status ?: CompanyAttendanceHelpers.STATUS_PRESENT) }
        var checkIn by remember(rec?.id) { mutableStateOf(existingMeta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }) }
        var checkOut by remember(rec?.id) { mutableStateOf(existingMeta.checkOut) }
        var otText by remember(rec?.id) { mutableStateOf(if (existingMeta.otHours > 0) CompanyAttendanceHelpers.formatHours(existingMeta.otHours) else "") }
        var remark by remember(rec?.id) { mutableStateOf(existingMeta.remark) }
        val empDept = selectedDept ?: TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).firstOrNull()?.let { deptMap[it] }

        AlertDialog(
            onDismissRequest = { editTimeTarget = null },
            title = {
                Column {
                    Text(emp.name, fontWeight = FontWeight.ExtraBold)
                    Text("$dateKey • ${emp.studentCode}", fontSize = 12.sp, color = InkSubtle)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = checkIn,
                            onValueChange = { checkIn = it },
                            label = { Text("Check-In") },
                            placeholder = { Text("08:30") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = checkOut,
                            onValueChange = { checkOut = it },
                            label = { Text("Check-Out") },
                            placeholder = { Text("17:00") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = { checkIn = CompanyAttendanceHelpers.formatClockHHmm() }, label = { Text("In = Now") })
                        AssistChip(onClick = { checkOut = CompanyAttendanceHelpers.formatClockHHmm() }, label = { Text("Out = Now") })
                    }
                    OutlinedTextField(
                        value = otText,
                        onValueChange = { otText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("OT Hours (අතිකාල පැය)") },
                        placeholder = { Text("e.g. 1.5") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("0", "0.5", "1", "1.5", "2", "3").forEach { preset ->
                            FilterChip(
                                selected = otText == preset,
                                onClick = { otText = if (preset == "0") "" else preset },
                                label = { Text("${preset}h", fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = remark,
                        onValueChange = { remark = it },
                        label = { Text("Remark / Leave Reason") },
                        placeholder = { Text("e.g. Medical leave / Field visit") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val otVal = otText.toDoubleOrNull()?.coerceIn(0.0, 24.0) ?: 0.0
                    onMarkAttendance(
                        empDept,
                        emp,
                        dateKey,
                        status,
                        CompanyAttendanceMeta(checkIn = checkIn.trim(), checkOut = checkOut.trim(), otHours = otVal, remark = remark.trim())
                    )
                    editTimeTarget = null
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { editTimeTarget = null }) { Text("Cancel") } }
        )
    }

    // Per-Employee Day-by-Day Monthly History Modal
    historyEmployee?.let { emp ->
        val empMonthRecords = remember(attendance, emp.id, monthKey) {
            attendance.filter { it.studentId == emp.id && it.dateKey.startsWith(monthKey) }.sortedByDescending { it.dateKey }
        }
        val empSum = remember(empMonthRecords) {
            CompanyAttendanceHelpers.summarizeRecords(empMonthRecords.map { it.status to it.note })
        }
        AlertDialog(
            onDismissRequest = { historyEmployee = null },
            title = {
                Column {
                    Text("${emp.name} (${emp.studentCode})", fontWeight = FontWeight.ExtraBold)
                    Text("${TuitionHelpers.formatMonthLabel(monthKey)} • Payable ${CompanyAttendanceHelpers.formatDays(empSum.payableDays)}d • OT ${CompanyAttendanceHelpers.formatHours(empSum.totalOtHours)}h", fontSize = 12.sp, color = InkSubtle)
                }
            },
            text = {
                if (empMonthRecords.isEmpty()) {
                    Text("No attendance marked for this month yet.", color = InkSubtle)
                } else {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        empMonthRecords.forEach { rec ->
                            val meta = CompanyAttendanceHelpers.parseMeta(rec.note)
                            val (fg, bg) = companyStatusColors(rec.status)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(rec.dateKey, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        val detail = listOfNotNull(
                                            meta.checkIn.takeIf { it.isNotBlank() }?.let { "In $it" },
                                            meta.checkOut.takeIf { it.isNotBlank() }?.let { "Out $it" },
                                            if (meta.otHours > 0) "OT ${CompanyAttendanceHelpers.formatHours(meta.otHours)}h" else null,
                                            meta.remark.takeIf { it.isNotBlank() }
                                        ).joinToString(" • ")
                                        if (detail.isNotBlank()) Text(detail, fontSize = 11.sp, color = InkSubtle)
                                    }
                                    StatusBadge(CompanyAttendanceHelpers.statusShortLabel(rec.status), fg, bg)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { historyEmployee = null }) { Text("Close") } }
        )
    }
}

private fun companyStatusColors(status: String): Pair<Color, Color> = when (status.uppercase()) {
    CompanyAttendanceHelpers.STATUS_PRESENT -> EmeraldPay to EmeraldBg
    CompanyAttendanceHelpers.STATUS_LATE -> AmberWarn to AmberBg
    CompanyAttendanceHelpers.STATUS_HALF_DAY -> Color(0xFF0369A1) to Color(0xFFE0F2FE)
    CompanyAttendanceHelpers.STATUS_LEAVE -> Color(0xFF7C3AED) to Color(0xFFF3E8FF)
    CompanyAttendanceHelpers.STATUS_ABSENT -> RoseDanger to RoseBg
    else -> InkSubtle to Color(0xFFF1F5F9)
}

@Composable
private fun AttendanceStatusPill(
    label: String,
    selected: Boolean,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) fg else bg.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (selected) fg else fg.copy(alpha = 0.25f)),
        modifier = modifier.height(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 3.dp)) {
            Text(
                label,
                color = if (selected) Color.White else fg,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniMetric(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = color)
        Text(label, fontSize = 10.sp, color = InkSubtle)
    }
}

// =========================================================================================
// 3. DEPARTMENTS / SHIFTS / SITES SCREEN
// =========================================================================================

@Composable
fun CompanyDepartmentsScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    onSaveDepartment: (TuitionClassEntity) -> Unit,
    onDeleteDepartment: (String) -> Unit,
    onQuickSeedDepartments: () -> Unit,
    onOpenDeptAttendance: (String) -> Unit
) {
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val todayMap = remember(attendance, todayKey) { attendance.filter { it.dateKey == todayKey }.associateBy { it.studentId } }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionClassEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionClassEntity?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text("${terms.itemPlural} (අංශ / Shifts)", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                    Text("${departments.size} active • Tap any ${terms.itemSingular.lowercase()} for daily roll-call", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (departments.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyBox(Icons.Default.Apartment, "No ${terms.itemPlural} yet", "Create your company ${terms.itemPlural.lowercase()} or shifts (e.g. ${profile.defaultCategories.take(3).joinToString(", ")}).")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onQuickSeedDepartments) {
                            Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Auto-Add Defaults")
                        }
                        OutlinedButton(onClick = { editing = null; showEditor = true }) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Custom")
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(departments, key = { it.id }) { dept ->
                        val members = remember(employees, dept.id) {
                            employees.filter { dept.id in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
                        }
                        val todayOnDuty = remember(members, todayMap) {
                            members.count {
                                val st = todayMap[it.id]?.status
                                st == CompanyAttendanceHelpers.STATUS_PRESENT || st == CompanyAttendanceHelpers.STATUS_LATE
                            }
                        }
                        PosCard(onClick = { onOpenDeptAttendance(dept.id) }) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(dept.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                                        val sub = listOf(
                                            dept.schedule.takeIf { it.isNotBlank() },
                                            dept.teacherName.takeIf { it.isNotBlank() }?.let { "Lead: $it" }
                                        ).filterNotNull().joinToString(" • ")
                                        if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = InkSubtle)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { editing = dept; showEditor = true }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.Edit, "Edit", tint = BrandBlue, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deleteTarget = dept }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${members.size} ${terms.partyPlural}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = InkSubtle)
                                    StatusBadge("Today: $todayOnDuty/${members.size} Present", EmeraldPay, EmeraldBg)
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { editing = null; showEditor = true },
            containerColor = BrandBlue,
            contentColor = Color.White,
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Add ${terms.itemSingular}", fontWeight = FontWeight.Bold) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showEditor) {
        val base = editing
        var name by remember(base?.id) { mutableStateOf(base?.name.orEmpty()) }
        var shift by remember(base?.id) { mutableStateOf(base?.schedule?.ifBlank { BusinessProfileCatalog.COMPANY_SHIFTS.first() } ?: BusinessProfileCatalog.COMPANY_SHIFTS.first()) }
        var lead by remember(base?.id) { mutableStateOf(base?.teacherName.orEmpty()) }
        val deptPresets = remember(profile.defaultCategories) {
            profile.defaultCategories.map { PosDropdownOption(it, it) }
        }
        val shiftPresets = remember {
            BusinessProfileCatalog.COMPANY_SHIFTS.map { PosDropdownOption(it, it) }
        }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (base == null) "New ${terms.itemSingular}" else "Edit ${terms.itemSingular}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PosDropdownField(
                        label = "${terms.itemSingular} Name* (▼ තෝරන්න හෝ type කරන්න)",
                        selectedLabel = name.ifBlank { "Select or type ${terms.itemSingular.lowercase()}" },
                        options = deptPresets,
                        allowCustom = true,
                        onSelect = { name = it.value }
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("${terms.itemSingular} Name*") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PosDropdownField(
                        label = "Working Hours / Shift (▼)",
                        selectedLabel = shift.ifBlank { "Select shift hours" },
                        options = shiftPresets,
                        allowCustom = true,
                        onSelect = { shift = it.value }
                    )
                    OutlinedTextField(
                        value = lead,
                        onValueChange = { lead = it },
                        label = { Text("Supervisor / Head Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSaveDepartment(
                            (base ?: TuitionClassEntity(id = "dept_${UUID.randomUUID().toString().take(10)}", shopId = shop.id, name = "")).copy(
                                shopId = shop.id,
                                name = name.trim(),
                                subject = terms.itemSingular,
                                grade = "Active",
                                teacherName = lead.trim(),
                                schedule = shift.trim(),
                                monthlyFeeCents = 0L
                            )
                        )
                        showEditor = false
                    }
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { dept ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove ${dept.name}?") },
            text = { Text("Past attendance history is safely preserved.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = { onDeleteDepartment(dept.id); deleteTarget = null }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

// =========================================================================================
// 4. EMPLOYEES DIRECTORY + RAPID ADD + EXCEL IMPORT (ZERO BARCODE / ZERO QR STICKERS!)
// =========================================================================================

@Composable
fun CompanyEmployeesScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    onSaveEmployee: (TuitionStudentEntity) -> Unit,
    onSaveEmployeesBatch: (List<TuitionStudentEntity>) -> Unit,
    onImportEmployeesSpreadsheet: (ByteArray, String, String) -> Unit,
    onDeleteEmployee: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val terms = profile.terminology
    var search by remember { mutableStateOf("") }
    var deptFilterId by remember { mutableStateOf("") }
    var showRapidAdd by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionStudentEntity?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment.orEmpty()
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                bytes to fileName
            }.onSuccess { (bytes, fname) ->
                if (bytes.isEmpty()) onNotify("Selected file is empty")
                else {
                    showImportDialog = false
                    onImportEmployeesSpreadsheet(bytes, fname, deptFilterId)
                }
            }.onFailure {
                onNotify("Could not read file: ${it.localizedMessage ?: "Permission denied"}")
            }
        }
    }

    val deptMap = remember(departments) { departments.associateBy { it.id } }
    val filterOptions = remember(departments, terms) {
        listOf(PosDropdownOption("", "All ${terms.itemPlural}")) + departments.map { PosDropdownOption(it.id, it.name, it.schedule) }
    }
    val filtered = remember(employees, search, deptFilterId) {
        val q = search.trim()
        employees.filter { emp ->
            val matchQ = q.isEmpty() || emp.name.contains(q, true) || emp.studentCode.contains(q, true) ||
                emp.grade.contains(q, true) || emp.phone.contains(q, true) || emp.schoolName.contains(q, true)
            val matchD = deptFilterId.isBlank() || deptFilterId in TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
            matchQ && matchD
        }
    }

    if (showRapidAdd) {
        RapidEmployeeEntryScreen(
            shopId = shop.id,
            terms = terms,
            departments = departments,
            initialDeptId = deptFilterId,
            onSaveBatch = onSaveEmployeesBatch,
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
                            Text("${terms.partyPlural} (සේවකයින්)", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                            Text("${employees.size} active • Rapid Add & Excel Import", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        FilledTonalButton(
                            onClick = { showImportDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = BrandBlueSoft, contentColor = BrandBlueDark)
                        ) {
                            Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Excel / Import", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search name, Emp No, designation or phone") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (departments.isNotEmpty()) {
                        PosDropdownField(
                            label = "Filter by ${terms.itemSingular} (▼)",
                            selectedLabel = deptMap[deptFilterId]?.name ?: "All ${terms.itemPlural}",
                            options = filterOptions,
                            onSelect = { deptFilterId = it.value }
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
                    EmptyBox(Icons.Default.People, "No ${terms.partyPlural} yet", "Tap 'Rapid Add' to register employees back-to-back, or import your Excel/CSV list at once!")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showRapidAdd = true }) {
                            Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Rapid Add")
                        }
                        OutlinedButton(onClick = { showImportDialog = true }) {
                            Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Excel Import")
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { emp ->
                        val empDepts = TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).mapNotNull { deptMap[it]?.name }
                        PosCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(emp.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            StatusBadge(emp.studentCode, BrandBlueDark, BrandBlueSoft)
                                        }
                                        val metaLine = listOf(
                                            emp.grade.takeIf { it.isNotBlank() },
                                            empDepts.joinToString(", ").takeIf { it.isNotBlank() },
                                            emp.schoolName.takeIf { it.isNotBlank() }?.let { "NIC: $it" }
                                        ).filterNotNull().joinToString(" • ")
                                        if (metaLine.isNotBlank()) Text(metaLine, fontSize = 12.sp, color = InkSubtle)
                                        if (emp.phone.isNotBlank()) Text("📞 ${emp.phone}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row {
                                        if (emp.phone.isNotBlank()) {
                                            IconButton(onClick = { dialEmployeePhone(context, emp.phone, onNotify) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Phone, "Call", tint = EmeraldPay, modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(onClick = { openEmployeeWhatsApp(context, emp.phone, "Hello ${emp.name},", onNotify) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Chat, "WhatsApp", tint = Color(0xFF16A34A), modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        IconButton(onClick = { editing = emp; showEditor = true }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.Edit, "Edit", tint = BrandBlue, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deleteTarget = emp }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.DeleteOutline, "Remove", tint = RoseDanger, modifier = Modifier.size(18.dp))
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
            containerColor = EmeraldPay,
            contentColor = Color.White,
            icon = { Icon(Icons.Default.PersonAdd, null) },
            text = { Text("Add ${terms.partyPlural}", fontWeight = FontWeight.Bold) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    // Single Employee Edit Dialog
    if (showEditor && editing != null) {
        val base = editing!!
        var name by remember(base.id) { mutableStateOf(base.name) }
        var empCode by remember(base.id) { mutableStateOf(base.studentCode) }
        var designation by remember(base.id) { mutableStateOf(base.grade) }
        var phone by remember(base.id) { mutableStateOf(base.phone) }
        var nic by remember(base.id) { mutableStateOf(base.schoolName) }
        var emergName by remember(base.id) { mutableStateOf(base.parentName) }
        var emergPhone by remember(base.id) { mutableStateOf(base.parentPhone) }
        var notes by remember(base.id) { mutableStateOf(base.notes) }
        var selectedDepts by remember(base.id) { mutableStateOf(TuitionHelpers.parseEnrolledClassIds(base.enrolledClassIds)) }
        val roleOptions = remember { BusinessProfileCatalog.COMPANY_DESIGNATIONS.map { PosDropdownOption(it, it) } }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("Edit ${terms.partySingular}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = empCode, onValueChange = { empCode = it }, label = { Text("Emp No / EPF No") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = "Designation / Role (▼)",
                        selectedLabel = designation.ifBlank { "Select designation" },
                        options = roleOptions,
                        allowCustom = true,
                        onSelect = { designation = it.value }
                    )
                    if (departments.isNotEmpty()) {
                        Text(terms.itemPlural, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(departments, key = { it.id }) { d ->
                                val picked = d.id in selectedDepts
                                FilterChip(
                                    selected = picked,
                                    onClick = { selectedDepts = if (picked) selectedDepts - d.id else selectedDepts + d.id },
                                    label = { Text(d.name, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nic, onValueChange = { nic = it }, label = { Text("NIC Number (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = emergName, onValueChange = { emergName = it }, label = { Text("Emergency Contact Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = emergPhone, onValueChange = { emergPhone = it }, label = { Text("Emergency Contact Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSaveEmployee(
                            base.copy(
                                name = name.trim(),
                                studentCode = empCode.trim().uppercase(),
                                grade = designation.trim(),
                                phone = phone.trim(),
                                schoolName = nic.trim(),
                                parentName = emergName.trim(),
                                parentPhone = emergPhone.trim(),
                                notes = notes.trim(),
                                enrolledClassIds = TuitionHelpers.formatEnrolledClassIds(selectedDepts)
                            )
                        )
                        showEditor = false
                    }
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }

    // Excel Import / Export Dialog
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Bulk ${terms.partyPlural} — Excel / CSV", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "සේවකයින් 10ක් හෝ 500ක් එකපාර ඇඩ් කරන්න Excel (.xlsx) හෝ CSV ගොනුවක් Import කරන්න. නැති Departments ZELVO ඉබේම සාදයි!",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            importLauncher.launch(arrayOf(
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "text/csv",
                                "text/comma-separated-values",
                                "application/csv",
                                "*/*"
                            ))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Excel / CSV File", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            ReceiptAndReportExporter.downloadExcelEmployeeTemplate(
                                context = context,
                                departmentNames = departments.map { it.name }
                            ).onFailure { onNotify(it.localizedMessage ?: "Failed to create template") }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download Sample Excel Template")
                    }
                    if (employees.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                ReceiptAndReportExporter.exportEmployeesExcelXlsx(context, employees, departments)
                                    .onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export Current ${terms.partyPlural} (.xlsx)")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showImportDialog = false }) { Text("Close") } }
        )
    }

    deleteTarget?.let { emp ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove ${emp.name}?") },
            text = { Text("Past attendance records remain safe.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = { onDeleteEmployee(emp.id); deleteTarget = null }
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

// =========================================================================================
// RAPID CONTINUOUS EMPLOYEE ENTRY SCREEN (NO BARCODE SCANNER!)
// =========================================================================================

@Composable
private fun RapidEmployeeEntryScreen(
    shopId: String,
    terms: BusinessTerminology,
    departments: List<TuitionClassEntity>,
    initialDeptId: String,
    onSaveBatch: (List<TuitionStudentEntity>) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    var selectedDeptId by remember { mutableStateOf(initialDeptId.ifBlank { departments.firstOrNull()?.id.orEmpty() }) }
    var defaultRole by remember { mutableStateOf("Staff") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var empNo by remember { mutableStateOf("") }
    var nic by remember { mutableStateOf("") }
    val queued = remember { mutableStateListOf<TuitionStudentEntity>() }

    val deptOptions = remember(departments, terms) {
        listOf(PosDropdownOption("", "No ${terms.itemSingular}")) + departments.map { PosDropdownOption(it.id, it.name, it.schedule) }
    }
    val roleOptions = remember { BusinessProfileCatalog.COMPANY_DESIGNATIONS.map { PosDropdownOption(it, it) } }

    fun addToQueue() {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            onNotify("Enter ${terms.partySingular.lowercase()} name first")
            return
        }
        queued.add(
            0,
            TuitionStudentEntity(
                id = "emp_${UUID.randomUUID().toString().take(10)}",
                shopId = shopId,
                studentCode = empNo.trim().uppercase(),
                name = cleanName,
                grade = defaultRole.trim(),
                phone = phone.trim(),
                schoolName = nic.trim(),
                enrolledClassIds = selectedDeptId,
                feeConcessionPercent = 0.0
            )
        )
        name = ""
        phone = ""
        empNo = ""
        nic = ""
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Rapid Add ${terms.partyPlural}", onClose)
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                PosCard(borderColor = BrandBlue.copy(alpha = 0.35f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("Fast Continuous Entry (එක දිගට සේවකයින් ඇඩ් කරන්න)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = BrandBlueDark)
                        if (departments.isNotEmpty()) {
                            PosDropdownField(
                                label = "Default ${terms.itemSingular} (▼)",
                                selectedLabel = departments.firstOrNull { it.id == selectedDeptId }?.name ?: "Select ${terms.itemSingular}",
                                options = deptOptions,
                                onSelect = { selectedDeptId = it.value }
                            )
                        }
                        PosDropdownField(
                            label = "Designation / Role (▼)",
                            selectedLabel = defaultRole,
                            options = roleOptions,
                            allowCustom = true,
                            onSelect = { defaultRole = it.value }
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("${terms.partySingular} Full Name*") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = { Text("Phone (Optional)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = empNo,
                                onValueChange = { empNo = it },
                                label = { Text("Emp No (Auto)") },
                                placeholder = { Text("EMP1001") },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                        OutlinedTextField(
                            value = nic,
                            onValueChange = { nic = it },
                            label = { Text("NIC Number (Optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { addToQueue() },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add to List & Next", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            if (queued.isNotEmpty()) {
                item {
                    Text("Ready to Save (${queued.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
                itemsIndexed(queued, key = { _, e -> e.id }) { idx, item ->
                    PosCard {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Bold)
                                Text(
                                    listOf(item.studentCode.ifBlank { "Auto Emp No" }, item.grade, item.phone).filter { it.isNotBlank() }.joinToString(" • "),
                                    fontSize = 11.5.sp,
                                    color = InkSubtle
                                )
                            }
                            IconButton(onClick = { queued.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.Close, "Remove", tint = RoseDanger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(0.8f).height(48.dp)) {
                    Text("Cancel")
                }
                Button(
                    enabled = queued.isNotEmpty() || name.isNotBlank(),
                    onClick = {
                        if (name.isNotBlank()) addToQueue()
                        if (queued.isNotEmpty()) {
                            onSaveBatch(queued.toList().reversed())
                            onClose()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.4f).height(48.dp)
                ) {
                    Icon(Icons.Default.Check, null)
                    Spacer(Modifier.width(6.dp))
                    val total = queued.size + if (name.isNotBlank()) 1 else 0
                    Text("Save $total ${terms.partyPlural}", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
