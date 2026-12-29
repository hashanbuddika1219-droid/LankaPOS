package com.lankapos.app.ui.screens

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lankapos.app.R
import com.lankapos.app.core.*
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.BarcodeScannerDialog
import com.lankapos.app.hardware.FaceIdCameraModal
import com.lankapos.app.hardware.FaceIdCameraMode
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.Calendar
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

private fun openDateKeyPicker(
    context: android.content.Context,
    initialDateKey: String,
    onPicked: (String) -> Unit
) {
    val parts = initialDateKey.split("-")
    val cal = Calendar.getInstance()
    val y = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
    val m = ((parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1).coerceIn(0, 11)
    val d = (parts.getOrNull(2)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)).coerceIn(1, 31)
    DatePickerDialog(context, { _, py, pm, pd ->
        onPicked("%04d-%02d-%02d".format(py, pm + 1, pd))
    }, y, m, d).show()
}

// =========================================================================================
// 1. COMPANY ATTENDANCE DASHBOARD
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
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val monthKey = remember { TuitionHelpers.currentMonthKey() }
    val monthLabel = remember(monthKey) { TuitionHelpers.formatMonthLabel(monthKey) }
    var showAccountMenu by remember { mutableStateOf(false) }
    var askSignOut by remember { mutableStateOf(false) }

    val todayRecs = remember(attendance, todayKey) { attendance.filter { it.dateKey == todayKey } }
    val todayByEmp = remember(todayRecs) { todayRecs.groupBy { it.studentId } }
    val todayPresent = remember(todayByEmp) {
        todayByEmp.values.count { list -> list.any { it.status == CompanyAttendanceHelpers.STATUS_PRESENT } }
    }
    val todayLate = remember(todayByEmp) {
        todayByEmp.values.count { list ->
            list.none { it.status == CompanyAttendanceHelpers.STATUS_PRESENT } &&
                list.any { it.status == CompanyAttendanceHelpers.STATUS_LATE }
        }
    }
    val todayHalfOrLeave = remember(todayByEmp) {
        todayByEmp.values.count { list ->
            list.none { it.status == CompanyAttendanceHelpers.STATUS_PRESENT || it.status == CompanyAttendanceHelpers.STATUS_LATE } &&
                list.any { it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY || it.status == CompanyAttendanceHelpers.STATUS_LEAVE }
        }
    }
    val todayAbsent = remember(todayByEmp) {
        todayByEmp.values.count { list -> list.all { it.status == CompanyAttendanceHelpers.STATUS_ABSENT } }
    }
    val todayOnDuty = todayPresent + todayLate
    val todayShifts = remember(todayRecs) {
        todayRecs.count {
            it.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                it.status == CompanyAttendanceHelpers.STATUS_LATE ||
                it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
        }
    }
    val todayUnmarked = (employees.size - todayByEmp.size).coerceAtLeast(0)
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
                        contentDescription = "BILLQIVA",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))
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
                                color = NeutralPillBg,
                                border = BorderStroke(1.dp, NeutralBorder)
                            ) {
                                Text(
                                    "${profile.iconEmoji} ${profile.displayName}",
                                    color = InkDark,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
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
                        Surface(onClick = onOpenAdminPanel, shape = RoundedCornerShape(10.dp), color = Color(0xFF0F172A)) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.AdminPanelSettings, s.admin, tint = Color(0xFF4ADE80), modifier = Modifier.size(16.dp))
                                Text(s.admin, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    if (activeRepCode.isNotBlank()) {
                        Surface(onClick = onOpenRepPortal, shape = RoundedCornerShape(10.dp), color = Color(0xFF064E3B)) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Badge, "Sales Rep", tint = Color(0xFFA7F3D0), modifier = Modifier.size(15.dp))
                                Text("#$activeRepCode", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    IconButton(onClick = onOpenLock, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Lock, s.lock, tint = InkSubtle, modifier = Modifier.size(19.dp))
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
                                    text = { Text(if (pendingSyncCount > 0) "${s.syncCloud} ($pendingSyncCount)" else s.syncCloud) },
                                    leadingIcon = { Icon(Icons.Default.CloudSync, null, tint = EmeraldPay) },
                                    onClick = { showAccountMenu = false; onSyncNow() }
                                )
                                DropdownMenuItem(
                                    text = { Text(s.signOut, color = RoseDanger, fontWeight = FontWeight.Bold) },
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
                                Text(s.signIn, color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                            Text("BILLQIVA v${availableUpdate.versionName} ${s.updateAvailable}", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = Color(0xFF065F46))
                            Text(s.updateSafeDataNotice, fontSize = 11.sp, color = Color(0xFF047857))
                        }
                        StatusBadge(s.updateNow, Color.White, EmeraldPay)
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

        // Hero Card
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
                                    "${s.today} • $todayKey",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Text(
                                "${departments.size} ${s.translateTerm(terms.itemPlural)} • ${employees.size} ${s.translateTerm(terms.partyPlural)}",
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
                                    "${s.onDutyToday} • $todayShifts ${s.shiftsWorked}",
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
                            CompanyHeroStat(s.present, todayPresent.toString())
                            CompanyHeroStat(s.late, todayLate.toString())
                            CompanyHeroStat("${s.halfDay}/${s.leave}", todayHalfOrLeave.toString())
                            CompanyHeroStat(s.absent, todayAbsent.toString())
                            CompanyHeroStat(s.unmarked, todayUnmarked.toString())
                        }
                    }
                }
            }
        }

        // Primary Actions
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onOpenDailyAttendance("") },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.15f).height(54.dp)
                ) {
                    Icon(Icons.Default.FactCheck, null)
                    Spacer(Modifier.width(7.dp))
                    Text(s.translateTerm(terms.primaryActionLabel), fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onOpenMonthlyReport,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(54.dp)
                ) {
                    Icon(Icons.Default.Assessment, null)
                    Spacer(Modifier.width(6.dp))
                    Text(s.monthlySheet, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Quick Setup Guide if empty
        if (departments.isEmpty() || employees.isEmpty()) {
            item {
                PosCard(borderColor = BrandBlue.copy(alpha = 0.35f)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "${profile.iconEmoji} ${profile.displayName} — Quick Setup",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = BrandBlueDark
                        )
                        Text(
                            "1) Set up your ${s.translateTerm(terms.itemPlural)} & shifts.\n2) Add ${s.translateTerm(terms.partyPlural)} via Rapid Add or Excel Import.\n3) Mark daily attendance with 1-Tap, QR Code, or on-device Face ID and export Excel reports.",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (departments.isEmpty()) {
                                Button(onClick = onQuickSeedDepartments, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Auto-Add ${s.translateTerm(terms.itemPlural)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else {
                                OutlinedButton(onClick = onOpenDepartments, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${s.add} ${s.translateTerm(terms.itemSingular)}")
                                }
                            }
                            Button(
                                onClick = onOpenEmployees,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${s.add} ${s.translateTerm(terms.partyPlural)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // Monthly Summary Cards
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosCard(onClick = onOpenMonthlyReport, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$monthLabel ${s.attendance}", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text("${monthSummary.attendancePercent}%", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = BrandBlue)
                        Text("${s.shiftsWorked}: ${monthSummary.totalShiftsWorked} • ${s.payableDays}: ${CompanyAttendanceHelpers.formatDays(monthSummary.payableDays)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                    }
                }
                PosCard(onClick = onOpenMonthlyReport, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$monthLabel ${s.overtimeHours}", style = MaterialTheme.typography.labelMedium, color = InkSubtle, fontWeight = FontWeight.Bold)
                        Text("${CompanyAttendanceHelpers.formatHours(monthSummary.totalOtHours)} hrs", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = EmeraldPay)
                        Text("${s.leave}: ${monthSummary.leaveDays} • ${s.absent}: ${monthSummary.absentDays}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                    }
                }
            }
        }

        // Utility Tiles
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompanyShortcutTile(Icons.Default.Apartment, s.translateTerm(terms.itemPlural), Modifier.weight(1f), onOpenDepartments)
                CompanyShortcutTile(Icons.Default.People, s.translateTerm(terms.partyPlural), Modifier.weight(1f), onOpenEmployees)
                CompanyShortcutTile(Icons.Default.TableChart, s.exportExcel, Modifier.weight(1f)) {
                    if (employees.isEmpty()) {
                        onNotify("Add ${s.translateTerm(terms.partyPlural)} first to export Excel sheet")
                    } else {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.exportCompanyMonthlyAttendanceXlsx(
                                    context = context,
                                    companyName = shop.name,
                                    monthKey = monthKey,
                                    departments = departments,
                                    employees = employees,
                                    attendance = attendance
                                )
                            }
                            res.onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                        }
                    }
                }
            }
        }

        // Department Breakdown
        if (departments.isNotEmpty()) {
            item {
                Text(
                    "${s.today} — ${s.translateTerm(terms.itemPlural)}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(departments, key = { it.id }) { dept ->
                val deptEmps = remember(employees, dept.id) {
                    employees.filter { dept.id in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
                }
                val shiftCheckedInToday = remember(todayRecs, dept.id) {
                    todayRecs.filter {
                        it.classId == dept.id && (
                            it.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                                it.status == CompanyAttendanceHelpers.STATUS_LATE ||
                                it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                            )
                    }.map { it.studentId }.distinct().size
                }
                val deptOnDuty = remember(deptEmps, todayByEmp, shiftCheckedInToday) {
                    if (deptEmps.isNotEmpty()) {
                        deptEmps.count { emp ->
                            todayByEmp[emp.id].orEmpty().any {
                                it.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                                    it.status == CompanyAttendanceHelpers.STATUS_LATE ||
                                    it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                            }
                        }
                    } else shiftCheckedInToday
                }
                val isRotatingShift = deptEmps.isEmpty()
                val denominator = if (isRotatingShift) employees.size.coerceAtLeast(1) else deptEmps.size.coerceAtLeast(1)
                val pct = (deptOnDuty.toFloat() / denominator.toFloat()).coerceIn(0f, 1f)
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
                            when {
                                isRotatingShift && deptOnDuty > 0 ->
                                    StatusBadge("$deptOnDuty Checked In", EmeraldPay, EmeraldBg)
                                isRotatingShift ->
                                    NeutralBadge("Rotating • 0")
                                deptOnDuty == deptEmps.size ->
                                    StatusBadge("$deptOnDuty / ${deptEmps.size}", EmeraldPay, EmeraldBg)
                                else ->
                                    NeutralBadge("$deptOnDuty / ${deptEmps.size}")
                            }
                        }
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                            color = if (deptOnDuty > 0 && (isRotatingShift || pct >= 0.8f)) EmeraldPay else BrandBlue,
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
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
// 2. DAILY ROLL-CALL (MULTI-SHIFT + QR + FACE ID) & UPGRADED MONTHLY SHEET
// =========================================================================================

@Composable
fun CompanyDailyAttendanceScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    customShifts: List<String>,
    faceProfiles: List<FaceProfileRecord>,
    autoRules: AttendanceAutoRules = AttendanceAutoRules(),
    initialSubTab: Int = 0,
    initialDeptId: String = "",
    onOpenDepartments: () -> Unit,
    onOpenEmployees: () -> Unit,
    onAddCustomShift: (String) -> Unit,
    onRemoveCustomShift: (String) -> Unit,
    onSaveAutoRules: (AttendanceAutoRules) -> Unit = {},
    onAutoPunch: (TuitionStudentEntity, String, String) -> Unit = { _, _, _ -> },
    onAutoCheckout: (TuitionStudentEntity, TuitionAttendanceEntity) -> Unit = { _, _ -> },
    onMarkAttendance: (TuitionClassEntity?, TuitionStudentEntity, String, String, CompanyAttendanceMeta) -> Unit,
    onBulkMarkStatus: (TuitionClassEntity?, List<TuitionStudentEntity>, Set<String>, String, String) -> Unit,
    onMarkByQrOrFace: (String, String, String, String, (String, Boolean) -> Unit) -> Unit,
    onImportAttendanceSpreadsheet: (ByteArray, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val terms = profile.terminology
    var subTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
    var selectedDeptId by remember(initialDeptId) { mutableStateOf(initialDeptId) }
    var dateKey by remember { mutableStateOf(TuitionHelpers.todayDateKey()) }
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) }

    // Custom Date Range state for Monthly Sheet (0=This Month, 1=Last Month, 2=Last 7 Days, 3=Custom Range)
    var rangeMode by remember { mutableIntStateOf(0) }
    var monthKey by remember { mutableStateOf(TuitionHelpers.currentMonthKey()) }
    var customFromDate by remember { mutableStateOf(CompanyAttendanceHelpers.monthStartDateKey(TuitionHelpers.currentMonthKey())) }
    var customToDate by remember { mutableStateOf(TuitionHelpers.todayDateKey()) }

    val (activeFromDate, activeToDate, activePeriodLabel) = remember(rangeMode, monthKey, customFromDate, customToDate) {
        val today = TuitionHelpers.todayDateKey()
        when (rangeMode) {
            1 -> {
                val prev = TuitionHelpers.shiftMonthKey(TuitionHelpers.currentMonthKey(), -1)
                Triple(CompanyAttendanceHelpers.monthStartDateKey(prev), CompanyAttendanceHelpers.monthEndDateKey(prev), TuitionHelpers.formatMonthLabel(prev))
            }
            2 -> {
                val start7 = CompanyAttendanceHelpers.shiftDateKey(today, -6)
                Triple(start7, today, "$start7 to $today")
            }
            3 -> {
                val lo = minOf(customFromDate, customToDate)
                val hi = maxOf(customFromDate, customToDate)
                Triple(lo, hi, "$lo to $hi")
            }
            else -> Triple(
                CompanyAttendanceHelpers.monthStartDateKey(monthKey),
                CompanyAttendanceHelpers.monthEndDateKey(monthKey),
                TuitionHelpers.formatMonthLabel(monthKey)
            )
        }
    }

    var editTimeTarget by remember { mutableStateOf<Triple<TuitionStudentEntity, TuitionAttendanceEntity?, Int>?>(null) }
    var historyEmployee by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showFaceIdScanner by remember { mutableStateOf(false) }
    var showAutoRulesDialog by remember { mutableStateOf(false) }
    var liveScanBanner by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var showAddShiftDialog by remember { mutableStateOf(false) }
    var pendingShiftAssignCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val companyDeptShiftLabels = remember(departments) {
        departments.mapNotNull { d ->
            when {
                d.name.isNotBlank() && d.schedule.isNotBlank() ->
                    if (d.schedule.startsWith(d.name, ignoreCase = true)) d.schedule else "${d.name} (${d.schedule})"
                d.schedule.isNotBlank() -> d.schedule
                else -> null
            }
        }
    }
    val allShiftOptions = remember(companyDeptShiftLabels, customShifts) {
        (companyDeptShiftLabels + customShifts + BusinessProfileCatalog.COMPANY_SHIFTS)
            .distinctBy { it.lowercase() }
            .map { PosDropdownOption(it, it) }
    }
    val customShiftSet = remember(customShifts) { customShifts.toSet() }
    val allCandidateShifts = remember(departments, customShifts) {
        AttendanceAutoCalculator.buildCandidateShifts(departments, customShifts)
    }
    val liveNowClock = remember(attendance.size, dateKey, subTab) { CompanyAttendanceHelpers.formatClockHHmm() }
    val liveDetectedShift = remember(allCandidateShifts, autoRules, liveNowClock) {
        val nowMin = AttendanceAutoCalculator.parseClockToMinutes(liveNowClock)
        if (nowMin != null) AttendanceAutoCalculator.detectBestShift(nowMin, allCandidateShifts, autoRules) else null
    }

    val attendanceImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                        } ?: "attendance.xlsx"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        bytes to name
                    }.getOrNull()
                }
                if (loaded != null && loaded.first.isNotEmpty()) {
                    onImportAttendanceSpreadsheet(loaded.first, loaded.second)
                } else {
                    onNotify("Could not read selected file")
                }
            }
        }
    }

    val deptMap = remember(departments) { departments.associateBy { it.id } }
    val selectedDept = remember(departments, selectedDeptId) { departments.firstOrNull { it.id == selectedDeptId } }
    val deptOptions = remember(departments, terms, s) {
        listOf(PosDropdownOption("", "${s.all} ${s.translateTerm(terms.itemPlural)}")) +
            departments.map { d -> PosDropdownOption(d.id, d.name, d.schedule.ifBlank { d.teacherName }) }
    }

    // If a rotating shift has 0 statically assigned employees, keep all employees visible so HR can punch anyone into that shift!
    val scopedEmployees = remember(employees, selectedDeptId) {
        if (selectedDeptId.isBlank()) employees
        else {
            val enrolled = employees.filter { selectedDeptId in TuitionHelpers.parseEnrolledClassIds(it.enrolledClassIds) }
            if (enrolled.isNotEmpty()) enrolled else employees
        }
    }

    val dayByEmp = remember(attendance, dateKey) {
        attendance
            .filter { it.dateKey == dateKey }
            .groupBy { it.studentId }
            .mapValues { (_, recs) -> recs.sortedBy { CompanyAttendanceHelpers.parseMeta(it.note).shiftNo } }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (subTab == 0) s.dailyAttendance else s.monthlySheet,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PosChip(s.daily, subTab == 0, { subTab = 0 })
                        PosChip(s.monthly, subTab == 1, { subTab = 1 })
                    }
                }

                if (departments.isNotEmpty()) {
                    PosDropdownField(
                        label = s.translateTerm(terms.itemSingular),
                        selectedLabel = selectedDept?.name ?: "${s.all} ${s.translateTerm(terms.itemPlural)}",
                        options = deptOptions,
                        onSelect = { selectedDeptId = it.value }
                    )
                }

                if (subTab == 0) {
                    Surface(
                        color = NeutralPillBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, NeutralBorder),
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
                            TextButton(onClick = { openDateKeyPicker(context, dateKey) { dateKey = it } }) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(15.dp), tint = BrandBlue)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (dateKey == TuitionHelpers.todayDateKey()) "${s.today} ($dateKey)" else dateKey,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    color = InkDark
                                )
                            }
                            IconButton(onClick = { dateKey = CompanyAttendanceHelpers.shiftDateKey(dateKey, 1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.ChevronRight, "Next Day")
                            }
                        }
                    }
                } else {
                    // Quick Range Selector + Custom Range From/To
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PosChip(s.thisMonth, rangeMode == 0, { rangeMode = 0; monthKey = TuitionHelpers.currentMonthKey() }) }
                        item { PosChip(s.lastMonth, rangeMode == 1, { rangeMode = 1 }) }
                        item { PosChip(s.last7Days, rangeMode == 2, { rangeMode = 2 }) }
                        item { PosChip(s.customRange, rangeMode == 3, { rangeMode = 3 }) }
                    }
                    if (rangeMode == 0) {
                        Surface(
                            color = NeutralPillBg,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeutralBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { monthKey = TuitionHelpers.shiftMonthKey(monthKey, -1) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.ChevronLeft, "Previous Month")
                                }
                                Text(TuitionHelpers.formatMonthLabel(monthKey), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                IconButton(onClick = { monthKey = TuitionHelpers.shiftMonthKey(monthKey, 1) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.ChevronRight, "Next Month")
                                }
                            }
                        }
                    } else if (rangeMode == 3) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { openDateKeyPicker(context, customFromDate) { customFromDate = it } },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.DateRange, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${s.fromDate}: $customFromDate", fontSize = 11.5.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { openDateKeyPicker(context, customToDate) { customToDate = it } },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.DateRange, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${s.toDate}: $customToDate", fontSize = 11.5.sp, maxLines = 1)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("${s.search} ${s.translateTerm(terms.partySingular)}...") },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                    trailingIcon = {
                        if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, s.clear) }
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
                EmptyBox(Icons.Default.People, "No ${s.translateTerm(terms.partyPlural)} yet", "Add employees first to mark attendance and generate reports.")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (departments.isEmpty()) {
                        OutlinedButton(onClick = onOpenDepartments) { Text("${s.add} ${s.translateTerm(terms.itemPlural)}") }
                    }
                    Button(onClick = onOpenEmployees) {
                        Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("${s.add} ${s.translateTerm(terms.partyPlural)}")
                    }
                }
            }
            return
        }

        if (subTab == 0) {
            // ================= DAILY ROLL-CALL =================
            val filteredEmps = remember(scopedEmployees, search, statusFilter, dayByEmp) {
                val q = search.trim()
                scopedEmployees.filter { emp ->
                    val matchQ = q.isEmpty() || emp.name.contains(q, true) || emp.studentCode.contains(q, true) ||
                        emp.grade.contains(q, true) || emp.phone.contains(q, true)
                    val recs = dayByEmp[emp.id].orEmpty()
                    val latestStatus = recs.lastOrNull()?.status
                    val matchStatus = when (statusFilter) {
                        1 -> recs.any { it.status == CompanyAttendanceHelpers.STATUS_PRESENT }
                        2 -> recs.any { it.status == CompanyAttendanceHelpers.STATUS_LATE }
                        3 -> recs.any { it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY || it.status == CompanyAttendanceHelpers.STATUS_LEAVE }
                        4 -> recs.isNotEmpty() && recs.all { it.status == CompanyAttendanceHelpers.STATUS_ABSENT }
                        5 -> recs.isEmpty()
                        else -> true
                    }
                    matchQ && matchStatus && (latestStatus != null || statusFilter == 0 || statusFilter == 5)
                }
            }
            val presentCount = scopedEmployees.count { dayByEmp[it.id].orEmpty().any { r -> r.status == CompanyAttendanceHelpers.STATUS_PRESENT } }
            val lateCount = scopedEmployees.count { dayByEmp[it.id].orEmpty().any { r -> r.status == CompanyAttendanceHelpers.STATUS_LATE } }
            val halfLeaveCount = scopedEmployees.count {
                dayByEmp[it.id].orEmpty().any { r -> r.status == CompanyAttendanceHelpers.STATUS_HALF_DAY || r.status == CompanyAttendanceHelpers.STATUS_LEAVE }
            }
            val absentCount = scopedEmployees.count {
                val l = dayByEmp[it.id].orEmpty()
                l.isNotEmpty() && l.all { r -> r.status == CompanyAttendanceHelpers.STATUS_ABSENT }
            }
            val unmarkedCount = scopedEmployees.count { dayByEmp[it.id].isNullOrEmpty() }

            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Live Auto-Shift & Rules Status Banner
                item {
                    Surface(
                        color = BrandBlueSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.AutoMode, null, tint = BrandBlueDark, modifier = Modifier.size(18.dp))
                                Column {
                                    Text(
                                        liveDetectedShift?.displayLabel?.let { "Auto Shift: $it" } ?: "Auto Attendance Active",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 12.sp,
                                        color = BrandBlueDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "Grace ${autoRules.graceMinutes}m • Half-Day >${autoRules.halfDayLateMinutes}m • OT >${autoRules.otGraceMinutes}m",
                                        fontSize = 10.5.sp,
                                        color = InkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                onClick = { showAutoRulesDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.Tune, null, tint = BrandBlueDark, modifier = Modifier.size(14.dp))
                                    Text("Rules", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlueDark)
                                }
                            }
                        }
                    }
                }

                // QR Scan & AI Face ID Quick Bar
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { liveScanBanner = null; showQrScanner = true },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.scanQrAttendance, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                        }
                        Button(
                            onClick = { liveScanBanner = null; showFaceIdScanner = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A), contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Icon(Icons.Default.Face, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${s.faceIdAttendance} (${faceProfiles.size})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                        }
                    }
                }

                // Filter chips row
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PosChip("${s.all} (${scopedEmployees.size})", statusFilter == 0, { statusFilter = 0 }) }
                        item { PosChip("${s.present} ($presentCount)", statusFilter == 1, { statusFilter = 1 }) }
                        item { PosChip("${s.late} ($lateCount)", statusFilter == 2, { statusFilter = 2 }) }
                        item { PosChip("${s.halfDay}/${s.leave} ($halfLeaveCount)", statusFilter == 3, { statusFilter = 3 }) }
                        item { PosChip("${s.absent} ($absentCount)", statusFilter == 4, { statusFilter = 4 }) }
                        item { PosChip("${s.unmarked} ($unmarkedCount)", statusFilter == 5, { statusFilter = 5 }) }
                    }
                }

                // Bulk Action Row
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val markedIds = scopedEmployees.mapNotNull { if (!dayByEmp[it.id].isNullOrEmpty()) it.id else null }.toSet()
                                onBulkMarkStatus(selectedDept, scopedEmployees, markedIds, dateKey, CompanyAttendanceHelpers.STATUS_PRESENT)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.DoneAll, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(s.allPresent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val markedIds = scopedEmployees.mapNotNull { if (!dayByEmp[it.id].isNullOrEmpty()) it.id else null }.toSet()
                                onBulkMarkStatus(selectedDept, scopedEmployees, markedIds, dateKey, CompanyAttendanceHelpers.STATUS_ABSENT)
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(s.restAbsent, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseDanger, maxLines = 1)
                        }
                        OutlinedIconButton(
                            onClick = {
                                val scopeLabel = selectedDept?.name ?: "${s.all} ${s.translateTerm(terms.itemPlural)}"
                                val text = buildString {
                                    appendLine("${shop.name} — ${s.dailyAttendance}")
                                    appendLine("Date: $dateKey | $scopeLabel")
                                    appendLine("--------------------")
                                    appendLine("Present: $presentCount | Late: $lateCount | Half/Leave: $halfLeaveCount | Absent: $absentCount")
                                    if (unmarkedCount > 0) appendLine("Unmarked: $unmarkedCount")
                                }
                                shareCompanyText(context, text, s.share, onNotify)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, NeutralBorder)
                        ) {
                            Icon(Icons.Default.Share, s.share, tint = InkDark)
                        }
                    }
                }

                if (filteredEmps.isEmpty()) {
                    item {
                        PosCard {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text("No matching records in this filter", color = InkSubtle)
                            }
                        }
                    }
                } else {
                    items(filteredEmps, key = { it.id }) { emp ->
                        val empRecs = dayByEmp[emp.id].orEmpty()
                        val primaryRec = empRecs.firstOrNull()
                        val primaryMeta = remember(primaryRec?.note) { CompanyAttendanceHelpers.parseMeta(primaryRec?.note) }
                        val lastRec = empRecs.lastOrNull()
                        val lastMeta = remember(lastRec?.note) { CompanyAttendanceHelpers.parseMeta(lastRec?.note) }
                        val hasOpenShift = lastRec != null && lastMeta.checkOut.isBlank() && (
                            lastRec.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                                lastRec.status == CompanyAttendanceHelpers.STATUS_LATE ||
                                lastRec.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                            )
                        val empDept = remember(emp.enrolledClassIds, deptMap, selectedDept) {
                            selectedDept ?: TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).firstOrNull()?.let { deptMap[it] }
                        }

                        // Helper to resolve best shift even on manual Present/Late/Half tap!
                        fun buildManualShiftMeta(inTime: String): Pair<TuitionClassEntity?, CompanyAttendanceMeta> {
                            val explicit = selectedDept?.let { d ->
                                AttendanceAutoCalculator.parseShiftSchedule(d.schedule, deptId = d.id, shiftName = d.name)
                            } ?: primaryMeta.shiftLabel.takeIf { it.isNotBlank() }?.let { lbl ->
                                AttendanceAutoCalculator.parseShiftSchedule(lbl)
                            }
                            val eval = AttendanceAutoCalculator.evaluate(
                                checkInHHmm = inTime,
                                checkOutHHmm = primaryMeta.checkOut,
                                explicitShift = explicit,
                                candidateShifts = allCandidateShifts,
                                rules = autoRules
                            )
                            val matchedDept = eval.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] } ?: empDept
                            val label = primaryMeta.shiftLabel.ifBlank {
                                eval.matchedShift?.displayLabel
                                    ?: matchedDept?.let { d -> if (d.schedule.isNotBlank()) "${d.name} (${d.schedule})" else d.name }
                                    ?: ""
                            }
                            return matchedDept to primaryMeta.copy(
                                checkIn = inTime,
                                shiftNo = 1,
                                shiftLabel = label,
                                lateMinutes = eval.lateMinutes,
                                workedMinutes = eval.workedMinutes,
                                earlyOutMinutes = eval.earlyOutMinutes,
                                otHours = if (primaryMeta.checkOut.isNotBlank()) eval.otHours else primaryMeta.otHours
                            )
                        }

                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(emp.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            NeutralBadge(emp.studentCode)
                                            if (empRecs.size > 1) {
                                                StatusBadge("${empRecs.size} ${s.shiftsWorked}", BrandBlueDark, BrandBlueSoft)
                                            }
                                        }
                                        val sub = listOf(emp.grade, empDept?.name).filterNotNull().filter { it.isNotBlank() }.joinToString(" • ")
                                        if (sub.isNotBlank()) {
                                            Text(sub, fontSize = 11.5.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            onClick = { onAutoPunch(emp, dateKey, selectedDept?.schedule.orEmpty()) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (hasOpenShift) Color(0xFF0F172A) else BrandBlueSoft,
                                            border = BorderStroke(1.dp, if (hasOpenShift) Color(0xFF0F172A) else BrandBlue.copy(alpha = 0.4f))
                                        ) {
                                            Row(
                                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    if (hasOpenShift) Icons.Default.Logout else Icons.Default.Bolt,
                                                    null,
                                                    tint = if (hasOpenShift) Color.White else BrandBlueDark,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    if (hasOpenShift) "Auto Out" else "Auto In",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (hasOpenShift) Color.White else BrandBlueDark
                                                )
                                            }
                                        }
                                        if (primaryRec != null) {
                                            val (fg, bg) = companyStatusColors(primaryRec.status)
                                            StatusBadge(CompanyAttendanceHelpers.statusShortLabel(primaryRec.status), fg, bg)
                                        }
                                    }
                                }

                                // 5-Button One-Tap Status Bar (Shift 1) — neutral when unselected, accent ONLY when selected!
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    AttendanceStatusPill(s.present, primaryRec?.status == CompanyAttendanceHelpers.STATUS_PRESENT, EmeraldPay, Modifier.weight(1f)) {
                                        val inTime = primaryMeta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        val (deptHit, metaHit) = buildManualShiftMeta(inTime)
                                        onMarkAttendance(deptHit, emp, dateKey, CompanyAttendanceHelpers.STATUS_PRESENT, metaHit)
                                    }
                                    AttendanceStatusPill(s.late, primaryRec?.status == CompanyAttendanceHelpers.STATUS_LATE, AmberWarn, Modifier.weight(0.85f)) {
                                        val inTime = primaryMeta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        val (deptHit, metaHit) = buildManualShiftMeta(inTime)
                                        onMarkAttendance(deptHit, emp, dateKey, CompanyAttendanceHelpers.STATUS_LATE, metaHit)
                                    }
                                    AttendanceStatusPill(s.halfDay, primaryRec?.status == CompanyAttendanceHelpers.STATUS_HALF_DAY, Color(0xFF0369A1), Modifier.weight(0.84f)) {
                                        val inTime = primaryMeta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }
                                        val (deptHit, metaHit) = buildManualShiftMeta(inTime)
                                        onMarkAttendance(deptHit, emp, dateKey, CompanyAttendanceHelpers.STATUS_HALF_DAY, metaHit)
                                    }
                                    AttendanceStatusPill(s.leave, primaryRec?.status == CompanyAttendanceHelpers.STATUS_LEAVE, Color(0xFF7C3AED), Modifier.weight(0.86f)) {
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_LEAVE, primaryMeta.copy(checkIn = "", checkOut = "", otHours = 0.0, lateMinutes = 0, workedMinutes = 0, earlyOutMinutes = 0, shiftNo = 1))
                                    }
                                    AttendanceStatusPill(s.absent, primaryRec?.status == CompanyAttendanceHelpers.STATUS_ABSENT, RoseDanger, Modifier.weight(0.95f)) {
                                        onMarkAttendance(empDept, emp, dateKey, CompanyAttendanceHelpers.STATUS_ABSENT, primaryMeta.copy(checkIn = "", checkOut = "", otHours = 0.0, lateMinutes = 0, workedMinutes = 0, earlyOutMinutes = 0, shiftNo = 1))
                                    }
                                }

                                // Shifts Strip (supports multiple shifts on the same day + auto-calculated Late/Worked/OT!)
                                if (empRecs.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        empRecs.forEach { rec ->
                                            val meta = CompanyAttendanceHelpers.parseMeta(rec.note)
                                            Surface(
                                                shape = RoundedCornerShape(9.dp),
                                                color = NeutralPillBg,
                                                border = BorderStroke(0.8.dp, NeutralBorder),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        val shiftTitle = when {
                                                            meta.shiftLabel.isNotBlank() && empRecs.size > 1 -> "#${meta.shiftNo} • ${meta.shiftLabel}"
                                                            meta.shiftLabel.isNotBlank() -> meta.shiftLabel
                                                            else -> "Shift #${meta.shiftNo}"
                                                        }
                                                        Text(shiftTitle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = InkDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        val details = listOfNotNull(
                                                            meta.checkIn.takeIf { it.isNotBlank() }?.let { "In $it" },
                                                            meta.checkOut.takeIf { it.isNotBlank() }?.let { "Out $it" },
                                                            if (meta.workedMinutes > 0) "Worked ${AttendanceAutoCalculator.formatDuration(meta.workedMinutes)}" else null,
                                                            if (meta.lateMinutes > 0) "Late ${AttendanceAutoCalculator.formatDuration(meta.lateMinutes)}" else null,
                                                            if (meta.otHours > 0.0) "OT ${CompanyAttendanceHelpers.formatHours(meta.otHours)}h" else null,
                                                            if (meta.earlyOutMinutes > 0) "Early Out ${AttendanceAutoCalculator.formatDuration(meta.earlyOutMinutes)}" else null,
                                                            meta.remark.takeIf { it.isNotBlank() }
                                                        ).joinToString(" • ")
                                                        if (details.isNotBlank()) {
                                                            Text(
                                                                details,
                                                                fontSize = 11.sp,
                                                                color = if (meta.lateMinutes > 0) AmberWarn else InkSubtle,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        if ((rec.status == CompanyAttendanceHelpers.STATUS_PRESENT || rec.status == CompanyAttendanceHelpers.STATUS_LATE || rec.status == CompanyAttendanceHelpers.STATUS_HALF_DAY) && meta.checkOut.isBlank()) {
                                                            TextButton(
                                                                onClick = { onAutoCheckout(emp, rec) },
                                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                                modifier = Modifier.height(26.dp)
                                                            ) {
                                                                Text("Out", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EmeraldPay)
                                                            }
                                                        }
                                                        TextButton(
                                                            onClick = { editTimeTarget = Triple(emp, rec, meta.shiftNo) },
                                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                            modifier = Modifier.height(26.dp)
                                                        ) {
                                                            Text(s.edit, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(
                                                onClick = {
                                                    val nextNo = ((empRecs.maxOfOrNull { CompanyAttendanceHelpers.parseMeta(it.note).shiftNo } ?: 1) + 1).coerceAtMost(9)
                                                    editTimeTarget = Triple(emp, null, nextNo)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text(s.addShift.removePrefix("+").trim(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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
            // ================= UPGRADED MONTHLY / RANGE SHEET =================
            val rangeAtt = remember(attendance, activeFromDate, activeToDate) {
                attendance.filter { CompanyAttendanceHelpers.isDateInRange(it.dateKey, activeFromDate, activeToDate) }
            }
            val byEmpRange = remember(rangeAtt) { rangeAtt.groupBy { it.studentId } }
            val filteredMonthEmps = remember(scopedEmployees, search) {
                val q = search.trim()
                if (q.isEmpty()) scopedEmployees
                else scopedEmployees.filter {
                    it.name.contains(q, true) || it.studentCode.contains(q, true) || it.grade.contains(q, true)
                }
            }
            val scopedIds = remember(scopedEmployees) { scopedEmployees.map { it.id }.toSet() }
            val scopedRangeAtt = remember(rangeAtt, scopedIds) { rangeAtt.filter { it.studentId in scopedIds } }
            val overallSummary = remember(scopedRangeAtt) {
                CompanyAttendanceHelpers.summarizeRecords(scopedRangeAtt.map { it.status to it.note })
            }

            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Range Summary + Bulk Excel + Template + Import
                item {
                    PosCard(borderColor = BrandBlue.copy(alpha = 0.3f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(activePeriodLabel, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${overallSummary.totalShiftsWorked} ${s.shiftsWorked} • ${scopedEmployees.size} ${s.translateTerm(terms.partyPlural)}", fontSize = 11.5.sp, color = InkSubtle)
                                }
                                StatusBadge("${overallSummary.attendancePercent}%", BrandBlueDark, BrandBlueSoft)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MiniMetric(s.shiftsWorked, overallSummary.totalShiftsWorked.toString(), BrandBlue)
                                MiniMetric(s.present, overallSummary.presentDays.toString(), EmeraldPay)
                                MiniMetric(s.late, overallSummary.lateDays.toString(), AmberWarn)
                                MiniMetric(s.halfDay, overallSummary.halfDays.toString(), Color(0xFF0369A1))
                                MiniMetric(s.leave, overallSummary.leaveDays.toString(), Color(0xFF7C3AED))
                                MiniMetric(s.absent, overallSummary.absentDays.toString(), RoseDanger)
                                MiniMetric("OT", "${CompanyAttendanceHelpers.formatHours(overallSummary.totalOtHours)}h", InkDark)
                            }

                            // Primary Bulk Excel + Share Row
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) {
                                                ReceiptAndReportExporter.exportCompanyAttendanceRangeXlsx(
                                                    context = context,
                                                    companyName = shop.name,
                                                    fromDateKey = activeFromDate,
                                                    toDateKey = activeToDate,
                                                    periodLabel = activePeriodLabel,
                                                    departments = departments,
                                                    employees = scopedEmployees,
                                                    attendance = scopedRangeAtt
                                                )
                                            }
                                            res.onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(s.bulkExcel, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val report = buildString {
                                            appendLine("${shop.name} — $activePeriodLabel")
                                            appendLine("${s.shiftsWorked}: ${overallSummary.totalShiftsWorked} | Avg: ${overallSummary.attendancePercent}% | OT: ${CompanyAttendanceHelpers.formatHours(overallSummary.totalOtHours)}h")
                                            appendLine("--------------------")
                                            scopedEmployees.forEach { e ->
                                                val sm = CompanyAttendanceHelpers.summarizeRecords(byEmpRange[e.id].orEmpty().map { it.status to it.note })
                                                appendLine("• ${e.name} (${e.studentCode}): ${sm.totalShiftsWorked} shifts | Payable ${CompanyAttendanceHelpers.formatDays(sm.payableDays)}d | OT ${CompanyAttendanceHelpers.formatHours(sm.totalOtHours)}h")
                                            }
                                        }
                                        shareCompanyText(context, report, s.share, onNotify)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(0.9f)
                                ) {
                                    Icon(Icons.Default.Share, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.share, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }

                            // Pre-Filled Sample Attendance Template + Bulk Import Row
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) {
                                                ReceiptAndReportExporter.downloadPreFilledAttendanceTemplate(
                                                    context = context,
                                                    companyName = shop.name,
                                                    dateKey = dateKey,
                                                    employees = scopedEmployees,
                                                    departments = departments
                                                )
                                            }
                                            res.onFailure { onNotify(it.localizedMessage ?: "Failed to create template") }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Download, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.downloadPreFilledTemplate, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        attendanceImportLauncher.launch(arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "*/*"
                                        ))
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.importAttendanceExcel, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Employee Cards with Individual Excel Download
                items(filteredMonthEmps, key = { it.id }) { emp ->
                    val recs = byEmpRange[emp.id].orEmpty()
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
                                        NeutralBadge(emp.studentCode)
                                    }
                                    val sub = listOf(emp.grade, empDeptName).filter { it.isNotBlank() }.joinToString(" • ")
                                    if (sub.isNotBlank()) Text(sub, fontSize = 11.5.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedIconButton(
                                        onClick = {
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    ReceiptAndReportExporter.exportSingleEmployeeAttendanceXlsx(
                                                        context = context,
                                                        companyName = shop.name,
                                                        employee = emp,
                                                        departments = departments,
                                                        attendance = attendance,
                                                        fromDateKey = activeFromDate,
                                                        toDateKey = activeToDate,
                                                        periodLabel = activePeriodLabel
                                                    )
                                                }
                                                res.onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, NeutralBorder),
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.Download, s.individualExcel, tint = EmeraldPay, modifier = Modifier.size(16.dp))
                                    }
                                    StatusBadge(
                                        "${sum.attendancePercent}%",
                                        if (sum.attendancePercent >= 80) EmeraldPay else if (sum.attendancePercent >= 60) AmberWarn else RoseDanger,
                                        if (sum.attendancePercent >= 80) EmeraldBg else if (sum.attendancePercent >= 60) AmberBg else RoseBg
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MiniMetric(s.shiftsWorked, sum.totalShiftsWorked.toString(), BrandBlue)
                                MiniMetric(s.payableDays, "${CompanyAttendanceHelpers.formatDays(sum.payableDays)}d", BrandBlueDark)
                                MiniMetric("P", sum.presentDays.toString(), EmeraldPay)
                                MiniMetric("L", sum.lateDays.toString(), AmberWarn)
                                MiniMetric("½", sum.halfDays.toString(), Color(0xFF0369A1))
                                MiniMetric("Lv", sum.leaveDays.toString(), Color(0xFF7C3AED))
                                MiniMetric("A", sum.absentDays.toString(), RoseDanger)
                                MiniMetric("OT", "${CompanyAttendanceHelpers.formatHours(sum.totalOtHours)}h", InkDark)
                            }
                            if (sum.totalWorkedMinutes > 0 || sum.totalLateMinutes > 0) {
                                val extraMeta = listOfNotNull(
                                    if (sum.totalWorkedMinutes > 0) "Worked: ${AttendanceAutoCalculator.formatDuration(sum.totalWorkedMinutes)}" else null,
                                    if (sum.totalLateMinutes > 0) "Total Late: ${AttendanceAutoCalculator.formatDuration(sum.totalLateMinutes)}" else null
                                ).joinToString(" • ")
                                Text(extraMeta, fontSize = 11.sp, color = if (sum.totalLateMinutes > 0) AmberWarn else InkSubtle, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }

    // QR Code Attendance Scanner Dialog
    if (showQrScanner) {
        BarcodeScannerDialog(
            continuousMode = true,
            onBarcodeDetected = { raw ->
                onMarkByQrOrFace(raw, "QR", dateKey, selectedDept?.schedule.orEmpty()) { msg, _ ->
                    onNotify(msg)
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }

    // AI Face ID Attendance Modal
    if (showFaceIdScanner) {
        Dialog(
            onDismissRequest = { showFaceIdScanner = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            FaceIdCameraModal(
                mode = FaceIdCameraMode.RECOGNIZE,
                enrolledProfiles = faceProfiles,
                statusMessage = liveScanBanner?.first.orEmpty(),
                statusIsError = liveScanBanner?.second ?: false,
                onRecognized = { match ->
                    onMarkByQrOrFace(match.employeeId, "Face ID", dateKey, selectedDept?.schedule.orEmpty()) { msg, isErr ->
                        liveScanBanner = msg to isErr
                        onNotify(msg)
                    }
                },
                onDismiss = { showFaceIdScanner = false }
            )
        }
    }

    // Auto-Attendance Rules Configuration Dialog
    if (showAutoRulesDialog) {
        AttendanceAutoRulesDialog(
            current = autoRules,
            onSave = { updated ->
                onSaveAutoRules(updated)
                showAutoRulesDialog = false
            },
            onDismiss = { showAutoRulesDialog = false }
        )
    }

    // Time / Shift / OT / Remark Editor Dialog (with Live Auto-Calculate!)
    editTimeTarget?.let { (emp, rec, shiftNo) ->
        val empDept = selectedDept ?: TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).firstOrNull()?.let { deptMap[it] }
        val existingMeta = remember(rec?.id, shiftNo) {
            rec?.let { CompanyAttendanceHelpers.parseMeta(it.note) }
                ?: CompanyAttendanceMeta(shiftNo = shiftNo, shiftLabel = liveDetectedShift?.displayLabel ?: empDept?.schedule.orEmpty())
        }
        var autoCalcEnabled by remember(rec?.id, shiftNo) { mutableStateOf(rec == null || existingMeta.autoCalculated) }
        var status by remember(rec?.id, shiftNo) { mutableStateOf(rec?.status ?: CompanyAttendanceHelpers.STATUS_PRESENT) }
        var shiftLabel by remember(rec?.id, shiftNo) {
            mutableStateOf(existingMeta.shiftLabel.ifBlank { liveDetectedShift?.displayLabel ?: empDept?.schedule.orEmpty() })
        }
        var checkIn by remember(rec?.id, shiftNo) { mutableStateOf(existingMeta.checkIn.ifBlank { CompanyAttendanceHelpers.formatClockHHmm() }) }
        var checkOut by remember(rec?.id, shiftNo) { mutableStateOf(existingMeta.checkOut) }
        var otText by remember(rec?.id, shiftNo) { mutableStateOf(if (existingMeta.otHours > 0) CompanyAttendanceHelpers.formatHours(existingMeta.otHours) else "") }
        var remark by remember(rec?.id, shiftNo) { mutableStateOf(existingMeta.remark) }

        val liveEval = remember(checkIn, checkOut, shiftLabel, allCandidateShifts, autoRules, departments) {
            val matchedDept = departments.firstOrNull { d ->
                val full = if (d.schedule.startsWith(d.name, ignoreCase = true)) d.schedule else "${d.name} (${d.schedule})"
                shiftLabel.equals(full, ignoreCase = true) ||
                    shiftLabel.equals(d.schedule, ignoreCase = true) ||
                    shiftLabel.equals(d.name, ignoreCase = true)
            }
            val explicit = shiftLabel.takeIf { it.isNotBlank() }?.let { lbl ->
                AttendanceAutoCalculator.parseShiftSchedule(
                    schedule = matchedDept?.schedule ?: lbl,
                    deptId = matchedDept?.id.orEmpty(),
                    shiftName = matchedDept?.name.orEmpty()
                )
            }
            AttendanceAutoCalculator.evaluate(
                checkInHHmm = checkIn,
                checkOutHHmm = checkOut,
                explicitShift = explicit,
                candidateShifts = allCandidateShifts,
                rules = autoRules
            )
        }

        LaunchedEffect(autoCalcEnabled, liveEval) {
            if (autoCalcEnabled) {
                status = liveEval.status
                if (shiftLabel.isBlank() && liveEval.matchedShift != null) {
                    shiftLabel = liveEval.matchedShift.displayLabel
                }
                if (checkOut.isNotBlank()) {
                    otText = if (liveEval.otHours > 0.0) CompanyAttendanceHelpers.formatHours(liveEval.otHours) else ""
                }
            }
        }

        AlertDialog(
            onDismissRequest = { editTimeTarget = null },
            title = {
                Column {
                    Text("${emp.name} — Shift #$shiftNo", fontWeight = FontWeight.ExtraBold)
                    Text("$dateKey • ${emp.studentCode}", fontSize = 12.sp, color = InkSubtle)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Auto-Calculate Toggle + Live Preview Banner
                    Surface(
                        color = if (autoCalcEnabled) BrandBlueSoft else NeutralPillBg,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (autoCalcEnabled) BrandBlue.copy(alpha = 0.3f) else NeutralBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Auto-Calculate Shift, Status & OT", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = InkDark)
                                    Text(
                                        if (autoCalcEnabled) "${CompanyAttendanceHelpers.statusShortLabel(liveEval.status)} • ${liveEval.summaryReason}"
                                        else "Manual status & OT override active",
                                        fontSize = 11.sp,
                                        color = if (autoCalcEnabled) BrandBlueDark else InkSubtle
                                    )
                                }
                                Switch(
                                    checked = autoCalcEnabled,
                                    onCheckedChange = { autoCalcEnabled = it }
                                )
                            }
                        }
                    }

                    // Status Selector Pills (reflects live auto-calculated status; tap any chip to override manually)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AttendanceStatusPill(s.present, status == CompanyAttendanceHelpers.STATUS_PRESENT, EmeraldPay, Modifier.weight(1f)) {
                            autoCalcEnabled = false; status = CompanyAttendanceHelpers.STATUS_PRESENT
                        }
                        AttendanceStatusPill(s.late, status == CompanyAttendanceHelpers.STATUS_LATE, AmberWarn, Modifier.weight(0.85f)) {
                            autoCalcEnabled = false; status = CompanyAttendanceHelpers.STATUS_LATE
                        }
                        AttendanceStatusPill(s.halfDay, status == CompanyAttendanceHelpers.STATUS_HALF_DAY, Color(0xFF0369A1), Modifier.weight(0.84f)) {
                            autoCalcEnabled = false; status = CompanyAttendanceHelpers.STATUS_HALF_DAY
                        }
                        AttendanceStatusPill(s.leave, status == CompanyAttendanceHelpers.STATUS_LEAVE, Color(0xFF7C3AED), Modifier.weight(0.85f)) {
                            autoCalcEnabled = false; status = CompanyAttendanceHelpers.STATUS_LEAVE
                        }
                        AttendanceStatusPill(s.absent, status == CompanyAttendanceHelpers.STATUS_ABSENT, RoseDanger, Modifier.weight(0.95f)) {
                            autoCalcEnabled = false; status = CompanyAttendanceHelpers.STATUS_ABSENT
                        }
                    }

                    PosDropdownField(
                        label = s.workingHoursShift,
                        selectedLabel = shiftLabel.ifBlank { s.workingHoursShift },
                        options = allShiftOptions,
                        allowCustom = true,
                        customValues = customShiftSet,
                        onAddCustomOption = { v -> onAddCustomShift(v); shiftLabel = v },
                        onDeleteCustomOption = { v -> onRemoveCustomShift(v) },
                        onOpenAddCustomDialog = {
                            pendingShiftAssignCallback = { newShift -> shiftLabel = newShift }
                            showAddShiftDialog = true
                        },
                        onSelect = { shiftLabel = it.value }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = checkIn,
                            onValueChange = { checkIn = it },
                            label = { Text(s.checkIn) },
                            placeholder = { Text("08:30") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = checkOut,
                            onValueChange = { checkOut = it },
                            label = { Text(s.checkOut) },
                            placeholder = { Text("17:00") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = { checkIn = CompanyAttendanceHelpers.formatClockHHmm() }, label = { Text("In = Now") })
                        AssistChip(onClick = { checkOut = CompanyAttendanceHelpers.formatClockHHmm() }, label = { Text("Out = Now") })
                        AssistChip(
                            onClick = {
                                val nowMin = AttendanceAutoCalculator.parseClockToMinutes(checkIn)
                                val det = if (nowMin != null) AttendanceAutoCalculator.detectBestShift(nowMin, allCandidateShifts, autoRules) else null
                                if (det != null) shiftLabel = det.displayLabel
                                autoCalcEnabled = true
                            },
                            label = { Text("Auto Shift") }
                        )
                    }
                    OutlinedTextField(
                        value = otText,
                        onValueChange = {
                            autoCalcEnabled = false
                            otText = it.filter { ch -> ch.isDigit() || ch == '.' }
                        },
                        label = { Text(s.overtimeHours) },
                        placeholder = { Text("e.g. 1.5") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("0", "0.5", "1", "1.5", "2", "3").forEach { preset ->
                            PosChip("${preset}h", otText == preset, {
                                autoCalcEnabled = false
                                otText = if (preset == "0") "" else preset
                            })
                        }
                    }
                    OutlinedTextField(
                        value = remark,
                        onValueChange = { remark = it },
                        label = { Text(s.remarks) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val otVal = otText.toDoubleOrNull()?.coerceIn(0.0, 24.0) ?: 0.0
                    val resolvedDept = liveEval.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] } ?: empDept
                    val finalShiftLabel = shiftLabel.trim().ifBlank { liveEval.matchedShift?.displayLabel.orEmpty() }
                    val isWorking = status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                        status == CompanyAttendanceHelpers.STATUS_LATE ||
                        status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                    onMarkAttendance(
                        resolvedDept,
                        emp,
                        dateKey,
                        status,
                        CompanyAttendanceMeta(
                            checkIn = if (isWorking) checkIn.trim() else "",
                            checkOut = if (isWorking) checkOut.trim() else "",
                            otHours = if (isWorking) otVal else 0.0,
                            remark = remark.trim(),
                            shiftNo = shiftNo,
                            shiftLabel = finalShiftLabel,
                            lateMinutes = if (isWorking) liveEval.lateMinutes else 0,
                            workedMinutes = if (isWorking) liveEval.workedMinutes else 0,
                            earlyOutMinutes = if (isWorking) liveEval.earlyOutMinutes else 0,
                            autoCalculated = autoCalcEnabled
                        )
                    )
                    editTimeTarget = null
                }) { Text(s.save, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { editTimeTarget = null }) { Text(s.cancel) } }
        )
    }

    // Custom Shift Creator Dialog (Shift Name + Start Time + End Time)
    if (showAddShiftDialog) {
        AddCustomShiftDialog(
            onSave = { formatted ->
                onAddCustomShift(formatted)
                pendingShiftAssignCallback?.invoke(formatted)
                pendingShiftAssignCallback = null
                showAddShiftDialog = false
            },
            onDismiss = {
                pendingShiftAssignCallback = null
                showAddShiftDialog = false
            }
        )
    }

    // Per-Employee History Modal (with Individual Excel button)
    historyEmployee?.let { emp ->
        val empRecords = remember(attendance, emp.id, activeFromDate, activeToDate) {
            attendance
                .filter { it.studentId == emp.id && CompanyAttendanceHelpers.isDateInRange(it.dateKey, activeFromDate, activeToDate) }
                .sortedWith(compareByDescending<TuitionAttendanceEntity> { it.dateKey }.thenBy { CompanyAttendanceHelpers.parseMeta(it.note).shiftNo })
        }
        val empSum = remember(empRecords) {
            CompanyAttendanceHelpers.summarizeRecords(empRecords.map { it.status to it.note })
        }
        AlertDialog(
            onDismissRequest = { historyEmployee = null },
            title = {
                Column {
                    Text("${emp.name} (${emp.studentCode})", fontWeight = FontWeight.ExtraBold)
                    val headerSub = listOfNotNull(
                        activePeriodLabel,
                        "${empSum.totalShiftsWorked} ${s.shiftsWorked}",
                        if (empSum.totalWorkedMinutes > 0) "Worked ${AttendanceAutoCalculator.formatDuration(empSum.totalWorkedMinutes)}" else null,
                        if (empSum.totalLateMinutes > 0) "Late ${AttendanceAutoCalculator.formatDuration(empSum.totalLateMinutes)}" else null,
                        "OT ${CompanyAttendanceHelpers.formatHours(empSum.totalOtHours)}h"
                    ).joinToString(" • ")
                    Text(headerSub, fontSize = 11.5.sp, color = InkSubtle)
                }
            },
            text = {
                if (empRecords.isEmpty()) {
                    Text("No attendance records in this date range.", color = InkSubtle)
                } else {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        empRecords.forEach { rec ->
                            val meta = CompanyAttendanceHelpers.parseMeta(rec.note)
                            val (fg, bg) = companyStatusColors(rec.status)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = NeutralPillBg,
                                border = BorderStroke(0.8.dp, NeutralBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${rec.dateKey} • ${meta.shiftLabel.ifBlank { "Shift #${meta.shiftNo}" }}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        val detail = listOfNotNull(
                                            meta.checkIn.takeIf { it.isNotBlank() }?.let { "In $it" },
                                            meta.checkOut.takeIf { it.isNotBlank() }?.let { "Out $it" },
                                            if (meta.workedMinutes > 0) "Worked ${AttendanceAutoCalculator.formatDuration(meta.workedMinutes)}" else null,
                                            if (meta.lateMinutes > 0) "Late ${AttendanceAutoCalculator.formatDuration(meta.lateMinutes)}" else null,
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
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                ReceiptAndReportExporter.exportSingleEmployeeAttendanceXlsx(
                                    context = context,
                                    companyName = shop.name,
                                    employee = emp,
                                    departments = departments,
                                    attendance = attendance,
                                    fromDateKey = activeFromDate,
                                    toDateKey = activeToDate,
                                    periodLabel = activePeriodLabel
                                )
                            }
                            res.onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.individualExcel, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { historyEmployee = null }) { Text(s.close) } }
        )
    }
}

@Composable
private fun AttendanceAutoRulesDialog(
    current: AttendanceAutoRules,
    onSave: (AttendanceAutoRules) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalAppStrings.current
    var graceText by remember(current) { mutableStateOf(current.graceMinutes.toString()) }
    var halfDayLateText by remember(current) { mutableStateOf(current.halfDayLateMinutes.toString()) }
    var minFullPctText by remember(current) { mutableStateOf(current.minFullDayWorkPercent.toString()) }
    var otGraceText by remember(current) { mutableStateOf(current.otGraceMinutes.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.AutoMode, null, tint = BrandBlue)
                Text("Auto Attendance Rules", fontWeight = FontWeight.ExtraBold)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Shifts, Present, Late, Half-Day, Worked Hours & Overtime are calculated automatically using these thresholds.",
                    fontSize = 12.sp,
                    color = InkSubtle
                )
                OutlinedTextField(
                    value = graceText,
                    onValueChange = { graceText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Late Grace Period (minutes)") },
                    supportingText = { Text("Within this many minutes after shift start = Present (default 15m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = halfDayLateText,
                    onValueChange = { halfDayLateText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Late → Auto Half-Day (minutes)") },
                    supportingText = { Text("Arriving this late marks Half-Day automatically (default 120m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = minFullPctText,
                    onValueChange = { minFullPctText = it.filter(Char::isDigit).take(2) },
                    label = { Text("Min Work % for Full Day") },
                    supportingText = { Text("Checking out under this % of shift duration = Half-Day (default 60%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = otGraceText,
                    onValueChange = { otGraceText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Overtime (OT) Threshold (minutes)") },
                    supportingText = { Text("Extra work past full shift before OT starts counting (default 15m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        val def = AttendanceAutoRules()
                        graceText = def.graceMinutes.toString()
                        halfDayLateText = def.halfDayLateMinutes.toString()
                        minFullPctText = def.minFullDayWorkPercent.toString()
                        otGraceText = def.otGraceMinutes.toString()
                    }
                ) {
                    Text("Reset to Default Rules")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val g = (graceText.toIntOrNull() ?: 15).coerceIn(0, 120)
                    val h = (halfDayLateText.toIntOrNull() ?: 120).coerceIn(g + 15, 360)
                    val pct = (minFullPctText.toIntOrNull() ?: 60).coerceIn(30, 90)
                    val ot = (otGraceText.toIntOrNull() ?: 15).coerceIn(5, 120)
                    onSave(
                        current.copy(
                            graceMinutes = g,
                            halfDayLateMinutes = h,
                            minFullDayWorkPercent = pct,
                            otGraceMinutes = ot
                        )
                    )
                }
            ) { Text(s.save, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } }
    )
}

private fun companyStatusColors(status: String): Pair<Color, Color> = when (status.uppercase()) {
    CompanyAttendanceHelpers.STATUS_PRESENT -> EmeraldPay to EmeraldBg
    CompanyAttendanceHelpers.STATUS_LATE -> AmberWarn to AmberBg
    CompanyAttendanceHelpers.STATUS_HALF_DAY -> Color(0xFF0369A1) to Color(0xFFE0F2FE)
    CompanyAttendanceHelpers.STATUS_LEAVE -> Color(0xFF7C3AED) to Color(0xFFF3E8FF)
    CompanyAttendanceHelpers.STATUS_ABSENT -> RoseDanger to RoseBg
    else -> InkSubtle to NeutralPillBg
}

/** Clean neutral light-gray when unselected; vibrant accent ONLY when selected. */
@Composable
private fun AttendanceStatusPill(
    label: String,
    selected: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) activeColor else NeutralPillBg,
        border = BorderStroke(1.dp, if (selected) activeColor else NeutralBorder),
        modifier = modifier.height(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 3.dp)) {
            Text(
                label,
                color = if (selected) Color.White else InkMuted,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniMetric(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = color)
        Text(label, fontSize = 9.5.sp, color = InkSubtle, maxLines = 1)
    }
}

@Composable
private fun AddCustomShiftDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalAppStrings.current
    var shiftName by remember { mutableStateOf("") }
    var startTime by remember { mutableStateOf("08:30 AM") }
    var endTime by remember { mutableStateOf("05:00 PM") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.addCustomShiftTitle, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = shiftName,
                    onValueChange = { shiftName = it },
                    label = { Text(s.shiftNameLabel) },
                    placeholder = { Text("e.g. Night Shift / Split Shift") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startTime,
                        onValueChange = { startTime = it },
                        label = { Text(s.startTime) },
                        placeholder = { Text("08:30 AM") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTime,
                        onValueChange = { endTime = it },
                        label = { Text(s.endTime) },
                        placeholder = { Text("05:00 PM") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            val formatted = remember(shiftName, startTime, endTime) {
                val range = listOf(startTime.trim(), endTime.trim()).filter { it.isNotBlank() }.joinToString(" - ")
                when {
                    shiftName.isNotBlank() && range.isNotBlank() -> "${shiftName.trim()} ($range)"
                    range.isNotBlank() -> range
                    else -> shiftName.trim()
                }
            }
            Button(enabled = formatted.isNotBlank(), onClick = { onSave(formatted) }) {
                Text(s.save, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } }
    )
}

// =========================================================================================
// 3. DEPARTMENTS / SHIFTS / SITES SCREEN (WITH PERSISTENT CUSTOM OPTIONS)
// =========================================================================================

@Composable
fun CompanyDepartmentsScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    attendance: List<TuitionAttendanceEntity>,
    customShifts: List<String>,
    customDepartments: List<String>,
    onAddCustomShift: (String) -> Unit,
    onRemoveCustomShift: (String) -> Unit,
    onAddCustomDepartment: (String) -> Unit,
    onRemoveCustomDepartment: (String) -> Unit,
    onSaveDepartment: (TuitionClassEntity) -> Unit,
    onDeleteDepartment: (String) -> Unit,
    onQuickSeedDepartments: () -> Unit,
    onOpenDeptAttendance: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val terms = profile.terminology
    val todayKey = remember { TuitionHelpers.todayDateKey() }
    val todayRecs = remember(attendance, todayKey) { attendance.filter { it.dateKey == todayKey } }
    val todayByEmp = remember(todayRecs) { todayRecs.groupBy { it.studentId } }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionClassEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionClassEntity?>(null) }
    var showAddShiftDialog by remember { mutableStateOf(false) }
    var pendingShiftAssign by remember { mutableStateOf<((String) -> Unit)?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(s.translateTerm(terms.itemPlural), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                    Text("${departments.size} active", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (departments.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyBox(Icons.Default.Apartment, "No ${s.translateTerm(terms.itemPlural)} yet", "Create your company departments or shift groups.")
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
                            Text(s.addNew)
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
                        val shiftCheckedInToday = remember(todayRecs, dept.id) {
                            todayRecs.filter {
                                it.classId == dept.id && (
                                    it.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                                        it.status == CompanyAttendanceHelpers.STATUS_LATE ||
                                        it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                                    )
                            }.map { it.studentId }.distinct().size
                        }
                        val todayOnDuty = remember(members, todayByEmp, shiftCheckedInToday) {
                            if (members.isNotEmpty()) {
                                members.count { emp ->
                                    todayByEmp[emp.id].orEmpty().any {
                                        it.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                                            it.status == CompanyAttendanceHelpers.STATUS_LATE ||
                                            it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY
                                    }
                                }
                            } else shiftCheckedInToday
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
                                            Icon(Icons.Default.Edit, s.edit, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { deleteTarget = dept }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (members.isEmpty()) "Rotating Shift (Auto-Detected)" else "${members.size} ${s.translateTerm(terms.partyPlural)}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = InkSubtle
                                    )
                                    when {
                                        members.isEmpty() && todayOnDuty > 0 ->
                                            StatusBadge("${s.today}: $todayOnDuty Checked In", EmeraldPay, EmeraldBg)
                                        members.isEmpty() ->
                                            NeutralBadge("${s.today}: 0 Checked In")
                                        todayOnDuty == members.size ->
                                            StatusBadge("${s.today}: $todayOnDuty/${members.size}", EmeraldPay, EmeraldBg)
                                        else ->
                                            NeutralBadge("${s.today}: $todayOnDuty/${members.size}")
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
            containerColor = BrandBlue,
            contentColor = Color.White,
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("${s.add} ${s.translateTerm(terms.itemSingular)}", fontWeight = FontWeight.Bold) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showEditor) {
        val base = editing
        var name by remember(base?.id) { mutableStateOf(base?.name.orEmpty()) }
        var shift by remember(base?.id) { mutableStateOf(base?.schedule?.ifBlank { BusinessProfileCatalog.COMPANY_SHIFTS.first() } ?: BusinessProfileCatalog.COMPANY_SHIFTS.first()) }
        var lead by remember(base?.id) { mutableStateOf(base?.teacherName.orEmpty()) }

        val deptPresets = remember(profile.defaultCategories, customDepartments) {
            (customDepartments + profile.defaultCategories).distinctBy { it.lowercase() }.map { PosDropdownOption(it, it) }
        }
        val shiftPresets = remember(customShifts) {
            (customShifts + BusinessProfileCatalog.COMPANY_SHIFTS).distinctBy { it.lowercase() }.map { PosDropdownOption(it, it) }
        }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (base == null) "${s.add} ${s.translateTerm(terms.itemSingular)}" else "${s.edit} ${s.translateTerm(terms.itemSingular)}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PosDropdownField(
                        label = s.departmentName,
                        selectedLabel = name.ifBlank { s.departmentName },
                        options = deptPresets,
                        allowCustom = true,
                        customValues = customDepartments.toSet(),
                        onAddCustomOption = { v -> onAddCustomDepartment(v); name = v },
                        onDeleteCustomOption = { v -> onRemoveCustomDepartment(v) },
                        onSelect = { name = it.value }
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("${s.departmentName}*") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PosDropdownField(
                        label = s.workingHoursShift,
                        selectedLabel = shift.ifBlank { s.workingHoursShift },
                        options = shiftPresets,
                        allowCustom = true,
                        customValues = customShifts.toSet(),
                        onAddCustomOption = { v -> onAddCustomShift(v); shift = v },
                        onDeleteCustomOption = { v -> onRemoveCustomShift(v) },
                        onOpenAddCustomDialog = {
                            pendingShiftAssign = { newShift -> shift = newShift }
                            showAddShiftDialog = true
                        },
                        onSelect = { shift = it.value }
                    )
                    OutlinedTextField(
                        value = lead,
                        onValueChange = { lead = it },
                        label = { Text("${s.supervisorHead} (${s.optional})") },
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
                ) { Text(s.save, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text(s.cancel) } }
        )
    }

    if (showAddShiftDialog) {
        AddCustomShiftDialog(
            onSave = { formatted ->
                onAddCustomShift(formatted)
                pendingShiftAssign?.invoke(formatted)
                pendingShiftAssign = null
                showAddShiftDialog = false
            },
            onDismiss = {
                pendingShiftAssign = null
                showAddShiftDialog = false
            }
        )
    }

    deleteTarget?.let { dept ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("${s.delete} ${dept.name}?") },
            text = { Text("Past attendance history is safely preserved.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = { onDeleteDepartment(dept.id); deleteTarget = null }
                ) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) } }
        )
    }
}

// =========================================================================================
// 4. EMPLOYEES DIRECTORY + AUTO QR PRINT (INDIVIDUAL/SELECTED/ALL) + FACE ID ENROLLMENT
// =========================================================================================

@Composable
fun CompanyEmployeesScreen(
    shop: ShopEntity,
    profile: BusinessTypeProfile,
    departments: List<TuitionClassEntity>,
    employees: List<TuitionStudentEntity>,
    customDesignations: List<String>,
    faceProfiles: List<FaceProfileRecord>,
    onAddCustomDesignation: (String) -> Unit,
    onRemoveCustomDesignation: (String) -> Unit,
    onEnrollFaceId: (TuitionStudentEntity, List<FloatArray>) -> Unit,
    onRemoveFaceId: (String) -> Unit,
    onPrintQrThermal: (List<TuitionStudentEntity>, List<TuitionClassEntity>) -> Unit,
    onSaveEmployee: (TuitionStudentEntity) -> Unit,
    onSaveEmployeesBatch: (List<TuitionStudentEntity>) -> Unit,
    onImportEmployeesSpreadsheet: (ByteArray, String, String) -> Unit,
    onDeleteEmployee: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val terms = profile.terminology
    var search by remember { mutableStateOf("") }
    var deptFilterId by remember { mutableStateOf("") }
    var showRapidAdd by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TuitionStudentEntity?>(null) }

    // QR Print Selection & Modals
    var selectionMode by remember { mutableStateOf(false) }
    var selectedEmpIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var qrPreviewEmployee by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var faceEnrollEmployee by remember { mutableStateOf<TuitionStudentEntity?>(null) }
    var showPrintQrOptionsFor by remember { mutableStateOf<List<TuitionStudentEntity>?>(null) }

    val enrolledFaceIds = remember(faceProfiles) { faceProfiles.map { it.employeeId }.toSet() }
    val deptMap = remember(departments) { departments.associateBy { it.id } }
    val filterOptions = remember(departments, terms, s) {
        listOf(PosDropdownOption("", "${s.all} ${s.translateTerm(terms.itemPlural)}")) +
            departments.map { PosDropdownOption(it.id, it.name, it.schedule) }
    }
    val roleOptions = remember(customDesignations) {
        (customDesignations + BusinessProfileCatalog.COMPANY_DESIGNATIONS).distinctBy { it.lowercase() }.map { PosDropdownOption(it, it) }
    }

    val filtered = remember(employees, search, deptFilterId) {
        val q = search.trim()
        employees.filter { emp ->
            val matchDept = deptFilterId.isBlank() || deptFilterId in TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
            val matchQ = q.isEmpty() || emp.name.contains(q, true) || emp.studentCode.contains(q, true) ||
                emp.grade.contains(q, true) || emp.phone.contains(q, true) || emp.schoolName.contains(q, true)
            matchDept && matchQ
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                        } ?: "employees.xlsx"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                        bytes to name
                    }.getOrNull()
                }
                if (loaded != null && loaded.first.isNotEmpty()) {
                    onImportEmployeesSpreadsheet(loaded.first, loaded.second, deptFilterId)
                    showImportDialog = false
                } else {
                    onNotify("Could not read selected file")
                }
            }
        }
    }

    if (showRapidAdd) {
        RapidEmployeeEntryScreen(
            shopId = shop.id,
            terms = terms,
            departments = departments,
            customDesignations = customDesignations,
            initialDeptId = deptFilterId,
            onAddCustomDesignation = onAddCustomDesignation,
            onRemoveCustomDesignation = onRemoveCustomDesignation,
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
                            Text(s.translateTerm(terms.partyPlural), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                            Text("${employees.size} total • ${enrolledFaceIds.size} Face ID", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (employees.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        if (selectionMode) {
                                            selectionMode = false
                                            selectedEmpIds = emptySet()
                                        } else {
                                            showPrintQrOptionsFor = filtered
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.QrCode2, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (selectionMode) s.cancel else s.printQrCodes, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(s.importLabel, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Multi-select QR Print Action Bar
                    if (selectionMode) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BrandBlueSoft,
                            border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${selectedEmpIds.size} selected", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, color = BrandBlueDark)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = {
                                        selectedEmpIds = if (selectedEmpIds.size == filtered.size) emptySet() else filtered.map { it.id }.toSet()
                                    }) {
                                        Text(if (selectedEmpIds.size == filtered.size) s.clear else s.all, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        enabled = selectedEmpIds.isNotEmpty(),
                                        onClick = {
                                            val targets = employees.filter { it.id in selectedEmpIds }
                                            showPrintQrOptionsFor = targets
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text("${s.printSelectedQr} (${selectedEmpIds.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("${s.search} ${s.translateTerm(terms.partySingular)}...") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, s.clear) }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (departments.isNotEmpty()) {
                        PosDropdownField(
                            label = s.translateTerm(terms.itemSingular),
                            selectedLabel = deptMap[deptFilterId]?.name ?: "${s.all} ${s.translateTerm(terms.itemPlural)}",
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
                    EmptyBox(Icons.Default.People, "No ${s.translateTerm(terms.partyPlural)} yet", "Tap Rapid Add to register employees back-to-back, or import from Excel.")
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showRapidAdd = true }) {
                            Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(s.addNew)
                        }
                        OutlinedButton(onClick = { showImportDialog = true }) {
                            Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(s.importLabel)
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
                        val hasFaceId = emp.id in enrolledFaceIds
                        val isSelected = emp.id in selectedEmpIds

                        PosCard(
                            borderColor = if (isSelected) BrandBlue else null,
                            onClick = if (selectionMode) {
                                { selectedEmpIds = if (isSelected) selectedEmpIds - emp.id else selectedEmpIds + emp.id }
                            } else null
                        ) {
                            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    if (selectionMode) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                selectedEmpIds = if (checked) selectedEmpIds + emp.id else selectedEmpIds - emp.id
                                            }
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(emp.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            NeutralBadge(emp.studentCode)
                                            if (hasFaceId) {
                                                StatusBadge(s.faceIdEnrolled, EmeraldPay, EmeraldBg)
                                            }
                                        }
                                        val metaLine = listOf(
                                            emp.grade.takeIf { it.isNotBlank() },
                                            empDepts.joinToString(", ").takeIf { it.isNotBlank() },
                                            emp.schoolName.takeIf { it.isNotBlank() }?.let { "NIC: $it" }
                                        ).filterNotNull().joinToString(" • ")
                                        if (metaLine.isNotBlank()) Text(metaLine, fontSize = 12.sp, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (emp.phone.isNotBlank()) Text(emp.phone, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row {
                                        if (emp.phone.isNotBlank()) {
                                            IconButton(onClick = { dialEmployeePhone(context, emp.phone, onNotify) }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Default.Phone, "Call", tint = EmeraldPay, modifier = Modifier.size(17.dp))
                                            }
                                            IconButton(onClick = { openEmployeeWhatsApp(context, emp.phone, "Hello ${emp.name},", onNotify) }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Default.Chat, s.whatsapp, tint = Color(0xFF16A34A), modifier = Modifier.size(17.dp))
                                            }
                                        }
                                        IconButton(onClick = { editing = emp; showEditor = true }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Default.Edit, s.edit, tint = BrandBlue, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(onClick = { deleteTarget = emp }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                }

                                // Clean neutral quick actions: Auto QR Card + Face ID Enroll
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        onClick = { qrPreviewEmployee = emp },
                                        shape = RoundedCornerShape(9.dp),
                                        color = NeutralPillBg,
                                        border = BorderStroke(1.dp, NeutralBorder),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.QrCode2, null, tint = InkDark, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(s.employeeQrCode, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = InkDark)
                                        }
                                    }
                                    Surface(
                                        onClick = { faceEnrollEmployee = emp },
                                        shape = RoundedCornerShape(9.dp),
                                        color = if (hasFaceId) EmeraldBg else NeutralPillBg,
                                        border = BorderStroke(1.dp, if (hasFaceId) EmeraldPay.copy(alpha = 0.45f) else NeutralBorder),
                                        modifier = Modifier.weight(1f).height(34.dp)
                                    ) {
                                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Face, null, tint = if (hasFaceId) EmeraldPay else InkDark, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                if (hasFaceId) s.faceIdEnrolled else s.enrollFaceId,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (hasFaceId) EmeraldPay else InkDark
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

        ExtendedFloatingActionButton(
            onClick = { showRapidAdd = true },
            containerColor = EmeraldPay,
            contentColor = Color.White,
            icon = { Icon(Icons.Default.PersonAdd, null) },
            text = { Text("${s.add} ${s.translateTerm(terms.partyPlural)}", fontWeight = FontWeight.Bold) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    // Individual Employee QR Preview & Print Dialog
    qrPreviewEmployee?.let { emp ->
        val empDeptName = remember(emp.enrolledClassIds, deptMap) {
            TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).mapNotNull { deptMap[it]?.name }.joinToString(", ")
        }
        var cardBmp by remember(emp.id) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(emp.id) {
            cardBmp = withContext(Dispatchers.Default) {
                BarcodeUtils.generateEmployeeQrCardBitmap(
                    companyName = shop.name,
                    employeeName = emp.name,
                    empCode = emp.studentCode,
                    department = empDeptName,
                    designation = emp.grade,
                    widthPx = 384,
                    heightPx = 430
                )
            }
        }
        DisposableEffect(emp.id) {
            onDispose { cardBmp?.recycle() }
        }

        AlertDialog(
            onDismissRequest = { qrPreviewEmployee = null },
            title = { Text("${emp.name} — ${s.employeeQrCode}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    cardBmp?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = emp.studentCode,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(12.dp))
                        )
                    } ?: CircularProgressIndicator()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onPrintQrThermal(listOf(emp), departments) },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(s.printThermal, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        ReceiptAndReportExporter.exportEmployeeQrSheetPdf(context, shop, listOf(emp), departments)
                                    }
                                    res.onFailure { onNotify(it.localizedMessage ?: "PDF export failed") }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(s.printPdfSheet, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { qrPreviewEmployee = null }) { Text(s.close) } }
        )
    }

    // Batch QR Print Options Dialog (Select Employees / Print All via Thermal or A4 PDF)
    showPrintQrOptionsFor?.let { targets ->
        AlertDialog(
            onDismissRequest = { showPrintQrOptionsFor = null },
            title = { Text("${s.printQrCodes} (${targets.size})", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Print standard-sized Employee Attendance QR ID cards via thermal printer or A4 PDF sheet (9 cards per page).", fontSize = 12.5.sp, color = InkSubtle)
                    Button(
                        onClick = {
                            onPrintQrThermal(targets, departments)
                            showPrintQrOptionsFor = null
                            selectionMode = false
                            selectedEmpIds = emptySet()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Print, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${s.printThermal} (${targets.size})", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    ReceiptAndReportExporter.exportEmployeeQrSheetPdf(context, shop, targets, departments)
                                }
                                res.onFailure { onNotify(it.localizedMessage ?: "PDF export failed") }
                            }
                            showPrintQrOptionsFor = null
                            selectionMode = false
                            selectedEmpIds = emptySet()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${s.printPdfSheet} (${targets.size})", fontWeight = FontWeight.Bold)
                    }
                    if (!selectionMode && employees.size > 1) {
                        OutlinedButton(
                            onClick = {
                                showPrintQrOptionsFor = null
                                selectionMode = true
                                selectedEmpIds = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CheckBox, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.printSelectedQr, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPrintQrOptionsFor = null }) { Text(s.close) } }
        )
    }

    // Face ID Enrollment Modal
    faceEnrollEmployee?.let { emp ->
        Dialog(
            onDismissRequest = { faceEnrollEmployee = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            FaceIdCameraModal(
                mode = FaceIdCameraMode.ENROLL,
                targetEmployeeName = "${emp.name} (${emp.studentCode})",
                onEnrolled = { descriptors ->
                    onEnrollFaceId(emp, descriptors)
                    faceEnrollEmployee = null
                },
                onDismiss = { faceEnrollEmployee = null }
            )
        }
    }

    // Single Employee Edit Dialog (with custom persistent Designation dropdown!)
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
        val hasFace = base.id in enrolledFaceIds

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("${s.edit} ${s.translateTerm(terms.partySingular)}", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("${s.name}*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = empCode, onValueChange = { empCode = it }, label = { Text("Emp No / EPF No") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = s.designationRole,
                        selectedLabel = designation.ifBlank { s.designationRole },
                        options = roleOptions,
                        allowCustom = true,
                        customValues = customDesignations.toSet(),
                        onAddCustomOption = { v -> onAddCustomDesignation(v); designation = v },
                        onDeleteCustomOption = { v -> onRemoveCustomDesignation(v) },
                        onSelect = { designation = it.value }
                    )
                    if (departments.isNotEmpty()) {
                        Text(s.translateTerm(terms.itemPlural), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(departments, key = { it.id }) { d ->
                                val picked = d.id in selectedDepts
                                PosChip(d.name, picked, { selectedDepts = if (picked) selectedDepts - d.id else selectedDepts + d.id })
                            }
                        }
                    }
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(s.phone) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nic, onValueChange = { nic = it }, label = { Text("NIC (${s.optional})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = emergName, onValueChange = { emergName = it }, label = { Text("Emergency Contact") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = emergPhone, onValueChange = { emergPhone = it }, label = { Text("Emergency Phone") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text(s.notes) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (hasFace) {
                        OutlinedButton(
                            onClick = { onRemoveFaceId(base.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteOutline, null, tint = RoseDanger, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Clear Saved Face ID", color = RoseDanger)
                        }
                    }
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
                ) { Text(s.save, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text(s.cancel) } }
        )
    }

    // Excel Import / Export Dialog
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Bulk ${s.translateTerm(terms.partyPlural)} — Excel / CSV", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Import 10 or 500 employees at once using an Excel (.xlsx) or CSV file. Missing departments are created automatically.",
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
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    ReceiptAndReportExporter.downloadExcelEmployeeTemplate(
                                        context = context,
                                        departmentNames = departments.map { it.name }
                                    )
                                }
                                res.onFailure { onNotify(it.localizedMessage ?: "Failed to create template") }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download Sample Employee Template")
                    }
                    if (employees.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        ReceiptAndReportExporter.exportEmployeesExcelXlsx(context, employees, departments)
                                    }
                                    res.onFailure { onNotify(it.localizedMessage ?: "Export failed") }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${s.exportExcel} (${employees.size})")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showImportDialog = false }) { Text(s.close) } }
        )
    }

    deleteTarget?.let { emp ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("${s.delete} ${emp.name}?") },
            text = { Text("Past attendance records remain safe.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = { onDeleteEmployee(emp.id); deleteTarget = null }
                ) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) } }
        )
    }
}

// =========================================================================================
// RAPID CONTINUOUS EMPLOYEE ENTRY SCREEN
// =========================================================================================

@Composable
private fun RapidEmployeeEntryScreen(
    shopId: String,
    terms: BusinessTerminology,
    departments: List<TuitionClassEntity>,
    customDesignations: List<String>,
    initialDeptId: String,
    onAddCustomDesignation: (String) -> Unit,
    onRemoveCustomDesignation: (String) -> Unit,
    onSaveBatch: (List<TuitionStudentEntity>) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    val s = LocalAppStrings.current
    var selectedDeptId by remember { mutableStateOf(initialDeptId.ifBlank { departments.firstOrNull()?.id.orEmpty() }) }
    var defaultRole by remember { mutableStateOf("Staff") }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var empNo by remember { mutableStateOf("") }
    var nic by remember { mutableStateOf("") }
    val queued = remember { mutableStateListOf<TuitionStudentEntity>() }

    val deptOptions = remember(departments, terms, s) {
        listOf(PosDropdownOption("", "No ${s.translateTerm(terms.itemSingular)}")) + departments.map { PosDropdownOption(it.id, it.name, it.schedule) }
    }
    val roleOptions = remember(customDesignations) {
        (customDesignations + BusinessProfileCatalog.COMPANY_DESIGNATIONS).distinctBy { it.lowercase() }.map { PosDropdownOption(it, it) }
    }

    fun addToQueue() {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            onNotify("Enter name first")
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
        TopBarHeader("${s.add} ${s.translateTerm(terms.partyPlural)}", onClose)
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                PosCard(borderColor = BrandBlue.copy(alpha = 0.3f)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("Fast Continuous Entry", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = BrandBlueDark)
                        if (departments.isNotEmpty()) {
                            PosDropdownField(
                                label = s.translateTerm(terms.itemSingular),
                                selectedLabel = departments.firstOrNull { it.id == selectedDeptId }?.name ?: s.translateTerm(terms.itemSingular),
                                options = deptOptions,
                                onSelect = { selectedDeptId = it.value }
                            )
                        }
                        PosDropdownField(
                            label = s.designationRole,
                            selectedLabel = defaultRole,
                            options = roleOptions,
                            allowCustom = true,
                            customValues = customDesignations.toSet(),
                            onAddCustomOption = { v -> onAddCustomDesignation(v); defaultRole = v },
                            onDeleteCustomOption = { v -> onRemoveCustomDesignation(v) },
                            onSelect = { defaultRole = it.value }
                        )
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("${s.name}*") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = { Text("${s.phone} (${s.optional})") },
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
                            label = { Text("NIC (${s.optional})") },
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
                                Icon(Icons.Default.Close, s.delete, tint = RoseDanger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(0.8f).height(48.dp)) {
                    Text(s.cancel)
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
                    Text("${s.save} ($total)", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
