package com.lankapos.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lankapos.app.hardware.BarcodeScannerDialog
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.i18n.stringsFor
import com.lankapos.app.ui.components.AppUpdateDialog
import com.lankapos.app.ui.screens.*
import com.lankapos.app.ui.theme.BrandBlue
import com.lankapos.app.ui.theme.BrandBlueTint
import com.lankapos.app.ui.theme.InkSubtle
import com.lankapos.app.ui.theme.LankaPosTheme
import com.lankapos.app.ui.viewmodel.AppUpdateUiState
import com.lankapos.app.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            val vm: MainViewModel = viewModel()
            val darkMode by vm.darkMode.collectAsStateWithLifecycle()
            val isLocked by vm.isLocked.collectAsStateWithLifecycle()
            val showLoginGate by vm.showLoginGate.collectAsStateWithLifecycle()
            LaunchedEffect(darkMode) {
                if (darkMode) enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
                else enableEdgeToEdge(SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT), SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT))
            }
            // Prevent screenshots and Recent Apps thumbnail leakage while PIN lock or login screen is active
            LaunchedEffect(isLocked, showLoginGate) {
                if (isLocked || showLoginGate) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            LankaPosTheme(darkTheme = darkMode) {
                ZelvoRoot(vm)
            }
        }
    }
}

@Composable
private fun ZelvoRoot(vm: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var appEntryCount by remember { mutableIntStateOf(1) }

    // Live online/offline presence tracking for ZELVO Owner Admin Panel
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    appEntryCount++
                    vm.onAppForeground()
                }
                Lifecycle.Event.ON_RESUME -> vm.onAppResume()
                Lifecycle.Event.ON_STOP -> vm.onAppBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val language by vm.language.collectAsStateWithLifecycle()
    val darkMode by vm.darkMode.collectAsStateWithLifecycle()
    val shop by vm.activeShop.collectAsStateWithLifecycle()
    val businessProfile by vm.businessProfile.collectAsStateWithLifecycle()
    val allShops by vm.allShops.collectAsStateWithLifecycle()
    val tuitionClasses by vm.tuitionClasses.collectAsStateWithLifecycle()
    val tuitionStudents by vm.tuitionStudents.collectAsStateWithLifecycle()
    val tuitionAttendance by vm.tuitionAttendance.collectAsStateWithLifecycle()
    val tuitionFeePayments by vm.tuitionFeePayments.collectAsStateWithLifecycle()
    val summary by vm.dashboardSummary.collectAsStateWithLifecycle()
    val productStats by vm.productStats.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val customers by vm.customers.collectAsStateWithLifecycle()
    val suppliers by vm.suppliers.collectAsStateWithLifecycle()
    val ledger by vm.ledgerEntries.collectAsStateWithLifecycle()
    val sales by vm.sales.collectAsStateWithLifecycle()
    val saleItems by vm.saleItems.collectAsStateWithLifecycle()
    val heldBills by vm.heldBills.collectAsStateWithLifecycle()
    val purchases by vm.purchases.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val movements by vm.movements.collectAsStateWithLifecycle()
    val branches by vm.branches.collectAsStateWithLifecycle()
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val staff by vm.staff.collectAsStateWithLifecycle()
    val auditLogs by vm.auditLogs.collectAsStateWithLifecycle()
    val openSession by vm.openSession.collectAsStateWithLifecycle()
    val sessions by vm.drawerSessions.collectAsStateWithLifecycle()
    val drawerEntries by vm.drawerEntries.collectAsStateWithLifecycle()
    val cart by vm.cart.collectAsStateWithLifecycle()
    val gridMode by vm.posGridMode.collectAsStateWithLifecycle()
    val printerWorkMode by vm.printerWorkMode.collectAsStateWithLifecycle()
    val barcodeLabelConfig by vm.barcodeLabelConfig.collectAsStateWithLifecycle()
    val checkingOut by vm.isCheckingOut.collectAsStateWithLifecycle()
    val isLocked by vm.isLocked.collectAsStateWithLifecycle()
    val lockEnabled by vm.lockEnabled.collectAsStateWithLifecycle()
    val ownerPinHash by vm.ownerPinHash.collectAsStateWithLifecycle()
    val activeCashier by vm.activeCashierName.collectAsStateWithLifecycle()
    val currentUser by vm.currentUser.collectAsStateWithLifecycle()
    val isSuperAdmin by vm.isSuperAdmin.collectAsStateWithLifecycle()
    val myRepProfile by vm.myRepProfile.collectAsStateWithLifecycle()
    val myReferredShops by vm.myReferredShops.collectAsStateWithLifecycle()
    val repPortalLoading by vm.repPortalLoading.collectAsStateWithLifecycle()
    val repPortalError by vm.repPortalError.collectAsStateWithLifecycle()
    val pendingRepCode by vm.pendingRepCode.collectAsStateWithLifecycle()
    val activeRepCode = if (myRepProfile?.active == true) myRepProfile?.repCode.orEmpty() else ""
    val shopAccess by vm.shopAccessState.collectAsStateWithLifecycle()
    val globalConfig by vm.globalAppConfig.collectAsStateWithLifecycle()
    val authSkippedOffline by vm.authSkippedOffline.collectAsStateWithLifecycle()
    val showLoginGate by vm.showLoginGate.collectAsStateWithLifecycle()
    val syncState by vm.syncState.collectAsStateWithLifecycle()
    val pendingSync by vm.pendingSyncCount.collectAsStateWithLifecycle()
    val lastSyncMs by vm.lastSyncMs.collectAsStateWithLifecycle()
    val unknownBarcode by vm.unknownBarcode.collectAsStateWithLifecycle()
    val lastScanFeedback by vm.lastScanFeedback.collectAsStateWithLifecycle()
    val appUpdateState by vm.appUpdateState.collectAsStateWithLifecycle()
    val lastAutoBackupMs by vm.lastAutoBackupMs.collectAsStateWithLifecycle()
    val lastAutoBackupSummary by vm.lastAutoBackupSummary.collectAsStateWithLifecycle()
    val customShifts by vm.customShifts.collectAsStateWithLifecycle()
    val customDepartments by vm.customDepartments.collectAsStateWithLifecycle()
    val customDesignations by vm.customDesignations.collectAsStateWithLifecycle()
    val faceProfiles by vm.faceProfiles.collectAsStateWithLifecycle()
    val attendanceAutoRules by vm.attendanceAutoRules.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableIntStateOf(0) } // 0=Dashboard, 1=POS/Attendance, 2=Inventory/Classes, 3=Customers/Students, 4=More
    var posScanMode by remember { mutableStateOf(true) }
    var tuitionSubTab by remember { mutableIntStateOf(0) } // 0=Attendance, 1=Fees
    var tuitionFocusClassId by remember { mutableStateOf("") }
    var companySubTab by remember { mutableIntStateOf(0) } // 0=Daily Roll-Call, 1=Monthly Sheet
    var companyFocusDeptId by remember { mutableStateOf("") }
    var moreRoute by remember { mutableStateOf(MoreRoute.HUB) }
    var drawerInitialTab by remember { mutableIntStateOf(0) }
    var showScanner by remember { mutableStateOf(false) }
    var scanTarget by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var prefillBarcode by remember { mutableStateOf<String?>(null) }
    var startupLockDone by remember { mutableStateOf(false) }

    LaunchedEffect(lockEnabled, ownerPinHash) {
        if (!startupLockDone && lockEnabled && ownerPinHash.isNotBlank()) {
            startupLockDone = true
            vm.lockNow()
        }
    }
    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    LaunchedEffect(currentUser?.uid) {
        tab = 0
        moreRoute = MoreRoute.HUB
    }

    if (authSkippedOffline == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BrandBlue) }
        return
    }

    CompositionLocalProvider(LocalAppStrings provides stringsFor(language)) {
        val s = LocalAppStrings.current

        val shouldShowWelcome = showLoginGate || (vm.isFirebaseConfigured && currentUser == null && authSkippedOffline == false)
        if (shouldShowWelcome) {
            if (showLoginGate && authSkippedOffline == true) {
                BackHandler { vm.closeLoginGate() }
            }
            WelcomeLoginScreen(
                isFirebaseConfigured = vm.isFirebaseConfigured,
                language = language,
                canClose = (authSkippedOffline == true),
                pendingRepCode = pendingRepCode,
                onPendingRepCodeChange = vm::setPendingRepCode,
                onLanguage = vm::setLanguage,
                onSignedIn = vm::onAuthSignedIn,
                onContinueOffline = {
                    if (authSkippedOffline == true) vm.closeLoginGate() else vm.skipAuthOffline()
                },
                onNotify = vm::notify
            )
            return@CompositionLocalProvider
        }

        val curShop = shop
        if (curShop == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BrandBlue) }
            return@CompositionLocalProvider
        }

        // Real-time Admin Enforcement Gate (NEVER blocks the Owner Super Admin account!)
        if (!isSuperAdmin && currentUser != null) {
            val blockMode = when {
                globalConfig.maintenanceMode -> "MAINTENANCE"
                shopAccess.status == "SUSPENDED" -> "SUSPENDED"
                shopAccess.status == "PENDING" -> "PENDING"
                shopAccess.isExpired() -> "EXPIRED"
                else -> null
            }
            if (blockMode != null) {
                AccountAccessGateScreen(
                    mode = blockMode,
                    email = currentUser?.email.orEmpty(),
                    reason = if (blockMode == "MAINTENANCE") globalConfig.maintenanceMessage else shopAccess.suspendedReason,
                    expiresAt = shopAccess.expiresAt,
                    supportPhone = globalConfig.ownerSupportPhone,
                    supportEmail = globalConfig.ownerSupportEmail,
                    onRefreshStatus = vm::refreshMyAccessStatus,
                    onSignOut = { vm.signOut(context, openWelcomeAfter = true) }
                )
                return@CompositionLocalProvider
            }
        }

        if (isLocked) {
            val pinFailCount by vm.pinFailCount.collectAsStateWithLifecycle()
            val pinLockoutUntilMs by vm.pinLockoutUntilMs.collectAsStateWithLifecycle()
            val hasPin = ownerPinHash.isNotBlank() || staff.any { it.active && it.pinHash.isNotBlank() }
            LockScreenOverlay(
                shopName = curShop.name,
                activeCashier = activeCashier,
                hasAnyPin = hasPin,
                pinFailCount = pinFailCount,
                pinLockoutUntilMs = pinLockoutUntilMs,
                onUnlockPin = vm::unlockWithPin,
                onContinueUnconfigured = vm::unlockIfNoPin
            )
            return@CompositionLocalProvider
        }

        if (tab == 4 && moreRoute != MoreRoute.HUB) {
            BackHandler { moreRoute = MoreRoute.HUB }
        } else if (!businessProfile.isTuitionMode && !businessProfile.isCompanyAttendanceMode && !businessProfile.isManufacturingErpMode && tab == 1 && !posScanMode) {
            BackHandler { posScanMode = true }
        } else if (tab != 0) {
            BackHandler { tab = 0 }
        }

        fun navigateMore(route: MoreRoute) {
            if (route == MoreRoute.ADMIN_PANEL && !isSuperAdmin) {
                vm.notify("Owner access required")
                return
            }
            if (route == MoreRoute.REP_PORTAL && activeRepCode.isBlank()) {
                vm.notify("Active Sales Rep account required")
                return
            }
            if (route == MoreRoute.REPORTS && !vm.canViewReports) {
                vm.notify("Your staff role cannot access Financial Reports")
                return
            }
            if ((route == MoreRoute.SETTINGS || route == MoreRoute.STAFF || route == MoreRoute.BUSINESSES) && !vm.canManageSettings) {
                vm.notify("Your staff role cannot change Business/App Settings")
                return
            }
            if (route == MoreRoute.DRAWER) drawerInitialTab = 0
            tab = 4
            moreRoute = route
        }

        val terms = businessProfile.terminology
        val navItems = when {
            businessProfile.isManufacturingErpMode -> listOf(
                Triple(s.navDashboard, Icons.Filled.Home, Icons.Outlined.Home),
                Triple("Jobs", Icons.AutoMirrored.Filled.Assignment, Icons.AutoMirrored.Outlined.Assignment),
                Triple("Stock", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
                Triple("Reports", Icons.Filled.BarChart, Icons.Outlined.BarChart),
                Triple(s.navMore, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
            )
            businessProfile.isCompanyAttendanceMode -> listOf(
                Triple(s.navDashboard, Icons.Filled.Home, Icons.Outlined.Home),
                Triple(s.translateTerm(terms.navPrimary), Icons.Filled.FactCheck, Icons.Outlined.FactCheck),
                Triple(s.translateTerm(terms.navCatalog), Icons.Filled.Apartment, Icons.Outlined.Apartment),
                Triple(s.translateTerm(terms.navPeople), Icons.Filled.People, Icons.Outlined.People),
                Triple(s.navMore, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
            )
            businessProfile.isTuitionMode -> listOf(
                Triple(s.navDashboard, Icons.Filled.Home, Icons.Outlined.Home),
                Triple(s.translateTerm(terms.navPrimary), Icons.Filled.FactCheck, Icons.Outlined.FactCheck),
                Triple(s.translateTerm(terms.navCatalog), Icons.Filled.School, Icons.Outlined.School),
                Triple(s.translateTerm(terms.navPeople), Icons.Filled.People, Icons.Outlined.People),
                Triple(s.navMore, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
            )
            else -> {
                val tab1Label = if (businessProfile.mode == com.lankapos.app.core.BusinessWorkspaceMode.RETAIL) s.navPos else s.translateTerm(terms.navPrimary)
                val tab2Label = if (terms.navCatalog == "Inventory") s.navInventory else s.translateTerm(terms.navCatalog)
                val tab3Label = if (terms.navPeople == "Customers") s.navCustomers else s.translateTerm(terms.navPeople)
                listOf(
                    Triple(s.navDashboard, Icons.Filled.Home, Icons.Outlined.Home),
                    Triple(tab1Label, Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale),
                    Triple(tab2Label, Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
                    Triple(tab3Label, Icons.Filled.People, Icons.Outlined.People),
                    Triple(s.navMore, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
                )
            }
        }

        // Live 30-day activation countdown & Day-28+ non-blocking heads-up notification state
        val activationInfo = remember(currentUser?.uid, shopAccess, isSuperAdmin, appEntryCount) {
            if (currentUser == null) null
            else com.lankapos.app.core.ActivationCountdown.evaluate(
                status = shopAccess.status,
                plan = shopAccess.plan,
                expiresAt = shopAccess.expiresAt,
                createdAt = shopAccess.createdAt,
                isSuperAdmin = isSuperAdmin
            )
        }
        val activationChipLabel = activationInfo?.compactBadgeLabel().orEmpty()
        val activationChipWarn = activationInfo?.isDay28Warning == true || activationInfo?.isExpired == true
        var showDay28Banner by remember { mutableStateOf(false) }
        LaunchedEffect(appEntryCount, currentUser?.uid, activationInfo?.isDay28Warning) {
            if (activationInfo?.isDay28Warning == true) {
                showDay28Banner = true
                kotlinx.coroutines.delay(5500L)
                showDay28Banner = false
            } else {
                showDay28Banner = false
            }
        }

        Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            bottomBar = {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                        navItems.forEachIndexed { i, (label, filled, outlined) ->
                            NavigationBarItem(
                                selected = tab == i,
                                alwaysShowLabel = true,
                                onClick = { tab = i; if (i == 4) moreRoute = MoreRoute.HUB },
                                icon = { Icon(if (tab == i) filled else outlined, label) },
                                label = { Text(label, maxLines = 1, softWrap = false) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = BrandBlue,
                                    selectedTextColor = BrandBlue,
                                    unselectedIconColor = InkSubtle,
                                    unselectedTextColor = InkSubtle,
                                    indicatorColor = BrandBlueTint
                                )
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                if (businessProfile.isManufacturingErpMode && tab in 0..3) {
                    val erpSettings by vm.erpSettings.collectAsStateWithLifecycle()
                    val erpMenus by vm.erpMenus.collectAsStateWithLifecycle()
                    val erpModules by vm.erpModules.collectAsStateWithLifecycle()
                    val erpAuditLogs by vm.erpAuditLogs.collectAsStateWithLifecycle()
                    val erpSetupRecords by vm.erpSetupRecords.collectAsStateWithLifecycle()
                    val erpInventoryItems by vm.erpInventoryItems.collectAsStateWithLifecycle()
                    val erpStockTxns by vm.erpStockTxns.collectAsStateWithLifecycle()
                    val erpJobOrders by vm.erpJobOrders.collectAsStateWithLifecycle()
                    val erpJobLines by vm.erpJobLines.collectAsStateWithLifecycle()
                    val erpOpsCallbacks = remember(vm) {
                        ErpOpsCallbacks(
                            onSaveSetupRecord = vm::saveErpSetupRecord,
                            onDeleteSetupRecord = vm::deleteErpSetupRecord,
                            onSaveInventoryItem = vm::saveErpInventoryItem,
                            onRecordStockTxn = vm::recordErpStockTxn,
                            onSaveJobOrder = vm::saveErpJobOrder,
                            onSaveJobCosts = vm::saveErpJobCosts,
                            onRecordJobLine = vm::recordErpJobLine,
                            onApproveOrRejectLine = vm::approveOrRejectErpLine,
                            onUpdateWorkflowSettings = vm::updateErpWorkflowSettings
                        )
                    }
                    LaunchedEffect(curShop.id, currentUser?.uid) {
                        vm.ensureErpInitializedForActiveShop()
                    }
                    ManufacturingErpRootScreen(
                        shop = curShop,
                        section = tab,
                        settings = erpSettings,
                        menus = erpMenus,
                        modules = erpModules,
                        auditLogs = erpAuditLogs,
                        setupRecords = erpSetupRecords,
                        inventoryItems = erpInventoryItems,
                        stockTxns = erpStockTxns,
                        jobOrders = erpJobOrders,
                        jobLines = erpJobLines,
                        opsCallbacks = erpOpsCallbacks,
                        onSwitchSection = { tab = it },
                        onSaveMenu = vm::saveErpMenu,
                        onReorderMenus = vm::reorderErpMenus,
                        onToggleMenuActive = vm::toggleErpMenuActive,
                        onArchiveMenu = vm::archiveErpMenu,
                        onRestoreMenu = vm::restoreErpMenu,
                        onDeleteMenuPermanent = vm::deleteErpMenuPermanent,
                        onClearSampleMenus = vm::clearErpSampleMenus,
                        onAddOptionalSampleMenu = vm::addErpOptionalSampleMenu,
                        onToggleModule = vm::toggleErpModule,
                        onOpenBusinessProfiles = { navigateMore(MoreRoute.BUSINESSES) }
                    )
                } else when (tab) {
                    0 -> when {
                        businessProfile.isCompanyAttendanceMode -> CompanyAttendanceDashboardScreen(
                            shop = curShop,
                            profile = businessProfile,
                            departments = tuitionClasses,
                            employees = tuitionStudents,
                            attendance = tuitionAttendance,
                            activeUserLabel = activeCashier,
                            currentUser = currentUser,
                            isSuperAdmin = isSuperAdmin,
                            activeRepCode = activeRepCode,
                            globalBanner = globalConfig.globalBanner,
                            adminNotice = shopAccess.adminNotice,
                            availableUpdate = (appUpdateState as? AppUpdateUiState.Available)?.info,
                            syncState = syncState,
                            pendingSyncCount = pendingSync,
                            onOpenDailyAttendance = { deptId ->
                                companyFocusDeptId = deptId
                                companySubTab = 0
                                tab = 1
                            },
                            onOpenMonthlyReport = {
                                companySubTab = 1
                                tab = 1
                            },
                            onOpenDepartments = { tab = 2 },
                            onOpenEmployees = { tab = 3 },
                            onQuickSeedDepartments = vm::seedDefaultCompanyDepartments,
                            onOpenBusinessProfiles = { navigateMore(MoreRoute.BUSINESSES) },
                            onOpenLock = vm::lockNow,
                            onOpenSignIn = vm::openLoginGate,
                            onOpenAdminPanel = { navigateMore(MoreRoute.ADMIN_PANEL) },
                            onOpenRepPortal = { navigateMore(MoreRoute.REP_PORTAL) },
                            onOpenUpdate = vm::openUpdateDialog,
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            onNotify = vm::notify,
                            activationLabel = activationChipLabel,
                            activationWarning = activationChipWarn
                        )
                        businessProfile.isTuitionMode -> TuitionDashboardScreen(
                            shop = curShop,
                            profile = businessProfile,
                            summary = summary,
                            classes = tuitionClasses,
                            students = tuitionStudents,
                            attendance = tuitionAttendance,
                            feePayments = tuitionFeePayments,
                            openSession = openSession,
                            activeCashier = activeCashier,
                            currentUser = currentUser,
                            isSuperAdmin = isSuperAdmin,
                            activeRepCode = activeRepCode,
                            globalBanner = globalConfig.globalBanner,
                            adminNotice = shopAccess.adminNotice,
                            availableUpdate = (appUpdateState as? AppUpdateUiState.Available)?.info,
                            syncState = syncState,
                            pendingSyncCount = pendingSync,
                            onOpenAttendance = { tuitionSubTab = 0; tab = 1 },
                            onOpenFees = { tuitionSubTab = 1; tab = 1 },
                            onOpenClasses = { tab = 2 },
                            onOpenStudents = { tab = 3 },
                            onOpenBills = { navigateMore(MoreRoute.BILLS) },
                            onOpenDrawer = { drawerInitialTab = 0; tab = 4; moreRoute = MoreRoute.DRAWER },
                            onOpenExpenses = { drawerInitialTab = 1; tab = 4; moreRoute = MoreRoute.DRAWER },
                            onOpenReports = { navigateMore(MoreRoute.REPORTS) },
                            onOpenBusinessProfiles = { navigateMore(MoreRoute.BUSINESSES) },
                            onOpenLock = vm::lockNow,
                            onOpenSignIn = vm::openLoginGate,
                            onOpenAdminPanel = { navigateMore(MoreRoute.ADMIN_PANEL) },
                            onOpenRepPortal = { navigateMore(MoreRoute.REP_PORTAL) },
                            onOpenUpdate = vm::openUpdateDialog,
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            activationLabel = activationChipLabel,
                            activationWarning = activationChipWarn
                        )
                        else -> DashboardScreen(
                            shop = curShop,
                            businessProfile = businessProfile,
                            summary = summary,
                            openSession = openSession,
                            activeCashier = activeCashier,
                            currentUser = currentUser,
                            isSuperAdmin = isSuperAdmin,
                            activeRepCode = activeRepCode,
                            globalBanner = globalConfig.globalBanner,
                            adminNotice = shopAccess.adminNotice,
                            availableUpdate = (appUpdateState as? AppUpdateUiState.Available)?.info,
                            syncState = syncState,
                            pendingSyncCount = pendingSync,
                            lastSyncMs = lastSyncMs,
                            onStartBilling = { tab = 1 },
                            onOpenScanner = { posScanMode = true; tab = 1 },
                            onOpenInventory = { tab = 2 },
                            onOpenCustomers = { tab = 3 },
                            onOpenSuppliers = { navigateMore(MoreRoute.SUPPLIERS) },
                            onOpenBills = { navigateMore(MoreRoute.BILLS) },
                            onOpenDrawer = { drawerInitialTab = 0; tab = 4; moreRoute = MoreRoute.DRAWER },
                            onOpenExpenses = { drawerInitialTab = 1; tab = 4; moreRoute = MoreRoute.DRAWER },
                            onOpenReports = { navigateMore(MoreRoute.REPORTS) },
                            onOpenBusinessProfiles = { navigateMore(MoreRoute.BUSINESSES) },
                            onOpenLock = vm::lockNow,
                            onOpenSignIn = vm::openLoginGate,
                            onOpenSync = { navigateMore(MoreRoute.CLOUD) },
                            onOpenAdminPanel = { navigateMore(MoreRoute.ADMIN_PANEL) },
                            onOpenRepPortal = { navigateMore(MoreRoute.REP_PORTAL) },
                            onOpenUpdate = vm::openUpdateDialog,
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            activationLabel = activationChipLabel,
                            activationWarning = activationChipWarn
                        )
                    }
                    1 -> when {
                        businessProfile.isCompanyAttendanceMode -> CompanyDailyAttendanceScreen(
                            shop = curShop,
                            profile = businessProfile,
                            departments = tuitionClasses,
                            employees = tuitionStudents,
                            attendance = tuitionAttendance,
                            customShifts = customShifts,
                            faceProfiles = faceProfiles,
                            autoRules = attendanceAutoRules,
                            initialSubTab = companySubTab,
                            initialDeptId = companyFocusDeptId,
                            onOpenDepartments = { tab = 2 },
                            onOpenEmployees = { tab = 3 },
                            onAddCustomShift = vm::addCustomShift,
                            onRemoveCustomShift = vm::removeCustomShift,
                            onSaveAutoRules = vm::saveAttendanceAutoRules,
                            onAutoPunch = vm::autoPunchEmployee,
                            onAutoCheckout = vm::autoCheckoutAttendanceRecord,
                            onMarkAttendance = vm::markCompanyAttendance,
                            onBulkMarkStatus = vm::bulkMarkCompanyAttendance,
                            onMarkByQrOrFace = vm::markAttendanceByQrOrFace,
                            onImportAttendanceSpreadsheet = vm::importCompanyAttendanceSpreadsheet,
                            onNotify = vm::notify
                        )
                        businessProfile.isTuitionMode -> TuitionAttendanceAndFeesScreen(
                            shop = curShop,
                            profile = businessProfile,
                            classes = tuitionClasses,
                            students = tuitionStudents,
                            attendance = tuitionAttendance,
                            feePayments = tuitionFeePayments,
                            initialSubTab = tuitionSubTab,
                            initialClassId = tuitionFocusClassId,
                            onOpenClasses = { tab = 2 },
                            onOpenStudents = { tab = 3 },
                            onMarkAttendance = { cls, st, dt, status -> vm.markTuitionAttendance(cls, st, dt, status) },
                            onMarkRemainingAbsent = vm::markRemainingStudentsAbsent,
                            onScanStudentCode = vm::scanStudentForAttendance,
                            onCollectFee = vm::collectTuitionFee,
                            onOpenScannerDialog = { cb -> scanTarget = cb; showScanner = true },
                            onNotify = vm::notify
                        )
                        else -> {
                            val posProducts by vm.posProducts.collectAsStateWithLifecycle()
                            val pinnedProds by vm.pinnedProducts.collectAsStateWithLifecycle()
                            val posTotal by vm.posTotalMatches.collectAsStateWithLifecycle()
                            val posSearch by vm.posSearch.collectAsStateWithLifecycle()
                            val posCat by vm.posCategory.collectAsStateWithLifecycle()
                            PosScreen(
                                shop = curShop,
                                products = posProducts,
                                pinnedProducts = pinnedProds,
                                totalMatches = posTotal,
                                totalCatalogCount = productStats.totalCount,
                                search = posSearch,
                                selectedCat = posCat,
                                categories = categories,
                                customers = customers,
                                heldBills = heldBills,
                                cart = cart,
                                isGridMode = gridMode,
                                scanMode = posScanMode,
                                lastScanFeedback = lastScanFeedback,
                                isCheckingOut = checkingOut,
                                canApplyDiscount = vm.canApplyDiscount,
                                printerWorkMode = printerWorkMode,
                                onTogglePrinterMode = {
                                    val next = vm.togglePrinterWorkMode(curShop)
                                    vm.notify(
                                        if (next == com.lankapos.app.hardware.PrinterWorkMode.LABEL_TSPL)
                                            "Switched → Label Mode (TSPL • GAP 0 Bill) ✓"
                                        else
                                            "Switched → Receipt Mode (ESC/POS) ✓"
                                    )
                                },
                                onSetScanMode = { posScanMode = it },
                                onSearchChange = vm::setPosSearch,
                                onCategoryChange = vm::setPosCategory,
                                onLoadMore = vm::loadMorePosProducts,
                                onFindByBarcode = vm::findProductByBarcodeAsync,
                                onToggleGrid = vm::togglePosGridMode,
                                onToggleFavorite = vm::toggleProductFavorite,
                                onBarcodeScannedLive = { code -> vm.handleBarcodeScan(code, showUnknownDialog = false) },
                                onBarcodeEntered = { code -> vm.handleBarcodeScan(code, showUnknownDialog = true) },
                                onAddUnknownBarcode = { code ->
                                    vm.clearLastScanFeedback()
                                    prefillBarcode = code
                                    tab = 2
                                },
                                onAddProduct = { p, q -> vm.addProductToCart(p, q) },
                                onSetProductLine = vm::setProductInCart,
                                onAddManualItem = vm::addManualItem,
                                onUpdateQty = vm::updateCartQty,
                                onUpdateLine = vm::updateCartLine,
                                onSetCustomer = vm::setCartCustomer,
                                onToggleWholesale = vm::toggleWholesale,
                                onSetBillDiscount = vm::setBillDiscount,
                                onHoldBill = vm::holdCurrentBill,
                                onResumeBill = vm::resumeHeldBill,
                                onDeleteHeldBill = vm::deleteHeldBill,
                                onClearCart = { vm.clearCart(); vm.clearLastScanFeedback() },
                                onCompleteSale = vm::completeSale,
                                onNotify = vm::notify
                            )
                        }
                    }
                    2 -> when {
                        businessProfile.isCompanyAttendanceMode -> CompanyDepartmentsScreen(
                            shop = curShop,
                            profile = businessProfile,
                            departments = tuitionClasses,
                            employees = tuitionStudents,
                            attendance = tuitionAttendance,
                            customShifts = customShifts,
                            customDepartments = customDepartments,
                            onAddCustomShift = vm::addCustomShift,
                            onRemoveCustomShift = vm::removeCustomShift,
                            onAddCustomDepartment = vm::addCustomDepartment,
                            onRemoveCustomDepartment = vm::removeCustomDepartment,
                            onSaveDepartment = vm::saveCompanyDepartment,
                            onDeleteDepartment = vm::archiveCompanyDepartment,
                            onQuickSeedDepartments = vm::seedDefaultCompanyDepartments,
                            onOpenDeptAttendance = { deptId ->
                                companyFocusDeptId = deptId
                                companySubTab = 0
                                tab = 1
                            }
                        )
                        businessProfile.isTuitionMode -> TuitionClassesScreen(
                            shop = curShop,
                            profile = businessProfile,
                            classes = tuitionClasses,
                            students = tuitionStudents,
                            attendance = tuitionAttendance,
                            feePayments = tuitionFeePayments,
                            onSaveClass = vm::saveTuitionClass,
                            onDeleteClass = vm::archiveTuitionClass,
                            onOpenClassAttendance = { cid ->
                                tuitionFocusClassId = cid
                                tuitionSubTab = 0
                                tab = 1
                            },
                            onOpenClassFees = { cid ->
                                tuitionFocusClassId = cid
                                tuitionSubTab = 1
                                tab = 1
                            }
                        )
                        else -> {
                            val invProducts by vm.inventoryProducts.collectAsStateWithLifecycle()
                            val invTotal by vm.inventoryTotalMatches.collectAsStateWithLifecycle()
                            val invSearch by vm.invSearch.collectAsStateWithLifecycle()
                            val invTab by vm.invTab.collectAsStateWithLifecycle()
                            InventoryScreen(
                                shop = curShop,
                                businessProfile = businessProfile,
                                products = invProducts,
                                totalMatches = invTotal,
                                stats = productStats,
                                search = invSearch,
                                tab = invTab,
                                categories = categories,
                                suppliers = suppliers,
                                movements = movements,
                                prefillBarcode = prefillBarcode,
                                barcodeLabelConfig = barcodeLabelConfig,
                                onSaveBarcodeLabelConfig = vm::saveBarcodeLabelConfig,
                                onConsumePrefill = { prefillBarcode = null },
                                onSearchChange = vm::setInvSearch,
                                onTabChange = vm::setInvTab,
                                onLoadMore = vm::loadMoreInventoryProducts,
                                onFindByBarcode = vm::findProductByBarcodeAsync,
                                onExportAllProducts = vm::getAllProductsForExport,
                                onOpenScannerForBarcode = { cb -> scanTarget = cb; showScanner = true },
                                onSaveProduct = vm::saveProduct,
                                onSaveProductsBatch = vm::saveProductsBatch,
                                onDeleteProduct = vm::deleteProduct,
                                onAdjustStock = vm::adjustStock,
                                onImportCsv = vm::importCsv,
                                onImportSpreadsheet = vm::importSpreadsheetBytes,
                                onToggleFavorite = vm::toggleProductFavorite,
                                onOpenBarcodeStudio = { navigateMore(MoreRoute.BARCODE_PRINT) },
                                onNotify = vm::notify
                            )
                        }
                    }
                    3 -> when {
                        businessProfile.isCompanyAttendanceMode -> CompanyEmployeesScreen(
                            shop = curShop,
                            profile = businessProfile,
                            departments = tuitionClasses,
                            employees = tuitionStudents,
                            customDesignations = customDesignations,
                            faceProfiles = faceProfiles,
                            onAddCustomDesignation = vm::addCustomDesignation,
                            onRemoveCustomDesignation = vm::removeCustomDesignation,
                            onEnrollFaceId = vm::enrollEmployeeFaceId,
                            onRemoveFaceId = vm::removeEmployeeFaceId,
                            onPrintQrThermal = vm::printEmployeeQrCardsThermal,
                            onSaveEmployee = vm::saveCompanyEmployee,
                            onSaveEmployeesBatch = vm::saveCompanyEmployeesBatch,
                            onImportEmployeesSpreadsheet = vm::importCompanyEmployeesSpreadsheet,
                            onDeleteEmployee = vm::archiveCompanyEmployee,
                            onNotify = vm::notify
                        )
                        businessProfile.isTuitionMode -> TuitionStudentsScreen(
                            shop = curShop,
                            profile = businessProfile,
                            classes = tuitionClasses,
                            students = tuitionStudents,
                            feePayments = tuitionFeePayments,
                            barcodeLabelConfig = barcodeLabelConfig,
                            onSaveStudent = vm::saveTuitionStudent,
                            onSaveStudentsBatch = vm::saveTuitionStudentsBatch,
                            onImportStudentsSpreadsheet = vm::importTuitionStudentsSpreadsheet,
                            onDeleteStudent = vm::archiveTuitionStudent,
                            onOpenScannerForId = { cb -> scanTarget = cb; showScanner = true },
                            onOpenStudentFees = { cid ->
                                tuitionFocusClassId = cid
                                tuitionSubTab = 1
                                tab = 1
                            },
                            onNotify = vm::notify
                        )
                        else -> CustomersScreen(
                            shop = curShop,
                            businessProfile = businessProfile,
                            customers = customers,
                            ledger = ledger,
                            sales = sales,
                            onSave = vm::saveCustomer,
                            onDelete = vm::deleteCustomer,
                            onPayDebt = vm::payCustomerDebt,
                            onNotify = vm::notify
                        )
                    }
                    4 -> when (moreRoute) {
                        MoreRoute.HUB -> MoreHubScreen(
                            shopName = curShop.name,
                            businessProfile = businessProfile,
                            activeCashier = activeCashier,
                            currentUser = currentUser,
                            activeRepProfile = myRepProfile,
                            referredShopCount = myReferredShops.size,
                            openShiftActive = openSession != null,
                            pendingSyncCount = pendingSync,
                            onNavigate = { navigateMore(it) },
                            onOpenSignIn = vm::openLoginGate,
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            onLockNow = vm::lockNow
                        )
                        MoreRoute.ADMIN_PANEL -> {
                            val registeredShops by vm.allRegisteredShops.collectAsStateWithLifecycle()
                            val salesReps by vm.allSalesReps.collectAsStateWithLifecycle()
                            val adminBusy by vm.adminLoading.collectAsStateWithLifecycle()
                            val adminErr by vm.adminError.collectAsStateWithLifecycle()
                            OwnerAdminPanelScreen(
                                currentUser = currentUser,
                                shops = registeredShops,
                                reps = salesReps,
                                globalConfig = globalConfig,
                                isLoading = adminBusy,
                                errorMessage = adminErr,
                                onStartWatch = vm::startAdminWatch,
                                onStopWatch = vm::stopAdminWatch,
                                onRefreshShops = vm::refreshAdminShopsNow,
                                onQuickSetStatus = vm::adminQuickSetShopStatus,
                                onRenew30Days = vm::adminRenewShop30Days,
                                onUpdateShop = vm::adminUpdateShop,
                                onDeleteShop = vm::adminDeleteShop,
                                onSaveRep = vm::adminSaveSalesRep,
                                onToggleRepActive = vm::adminToggleSalesRepActive,
                                onDeleteRep = vm::adminDeleteSalesRep,
                                onSaveGlobalConfig = vm::adminSaveGlobalConfig,
                                onBack = { moreRoute = MoreRoute.HUB }
                            )
                        }
                        MoreRoute.REP_PORTAL -> RepPortalScreen(
                            repProfile = myRepProfile,
                            referredShops = myReferredShops,
                            isLoading = repPortalLoading,
                            errorMessage = repPortalError,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onNotify = vm::notify
                        )
                        MoreRoute.BILLS -> BillsAndReturnsScreen(
                            shop = curShop, sales = sales, allItems = saleItems, canRefund = vm.canRefundCancel,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onReturnOrExchange = { sl, q, r, ex ->
                                vm.returnOrExchange(sl, q, r, ex) { moreRoute = MoreRoute.HUB; tab = 1 }
                            },
                            onCancelSale = vm::cancelSale,
                            onNotify = vm::notify
                        )
                        MoreRoute.SUPPLIERS -> {
                            val pickerProds by vm.pickerProducts.collectAsStateWithLifecycle()
                            val poItems by vm.purchaseItems.collectAsStateWithLifecycle()
                            SuppliersAndPurchasesScreen(
                                shop = curShop,
                                suppliers = suppliers,
                                purchases = purchases,
                                purchaseItems = poItems,
                                products = pickerProds,
                                onBack = { moreRoute = MoreRoute.HUB },
                                onSaveSupplier = vm::saveSupplier,
                                onDeleteSupplier = vm::deleteSupplier,
                                onPaySupplier = vm::paySupplierDebt,
                                onPayPurchase = vm::payPurchaseOrder,
                                onCreatePurchase = vm::createPurchase,
                                onReceivePo = vm::receivePo,
                                onReturnOrCancelPo = vm::returnOrCancelPurchase,
                                onNotify = vm::notify
                            )
                        }
                        MoreRoute.DRAWER -> ExpensesAndDrawerScreen(
                            shop = curShop, expenses = expenses, openSession = openSession,
                            sessions = sessions, entries = drawerEntries, initialTab = drawerInitialTab,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onAddExpense = vm::addExpense, onDeleteExpense = vm::deleteExpense,
                            onOpenSession = vm::openDrawerSession, onCashMove = vm::drawerCashMove,
                            onCloseSession = vm::closeDrawerSession
                        )
                        MoreRoute.REPORTS -> {
                            val pickerProds by vm.pickerProducts.collectAsStateWithLifecycle()
                            ReportsScreen(
                                shop = curShop,
                                products = pickerProds,
                                batches = batches,
                                sales = sales,
                                saleItems = saleItems,
                                expenses = expenses,
                                customers = customers,
                                suppliers = suppliers,
                                sessions = sessions,
                                drawerEntries = drawerEntries,
                                staff = staff,
                                onBack = { moreRoute = MoreRoute.HUB },
                                onNotify = vm::notify
                            )
                        }
                        MoreRoute.BRANCHES -> {
                            val pickerProds by vm.pickerProducts.collectAsStateWithLifecycle()
                            BranchesScreen(curShop, branches, pickerProds, transfers, { moreRoute = MoreRoute.HUB }, vm::selectBranch, vm::saveBranch, vm::deleteBranch, vm::transferStock)
                        }
                        MoreRoute.BATCHES -> {
                            val pickerProds by vm.pickerProducts.collectAsStateWithLifecycle()
                            BatchesScreen(curShop, pickerProds, batches, { moreRoute = MoreRoute.HUB }, vm::saveBatch, vm::deleteBatch)
                        }
                        MoreRoute.RECEIPT_DESIGN -> ReceiptCustomizerScreen(curShop, vm::updateShop, { moreRoute = MoreRoute.HUB }, vm::notify)
                        MoreRoute.BARCODE_PRINT -> {
                            val bcProds by vm.barcodeProducts.collectAsStateWithLifecycle()
                            val bcTotal by vm.barcodeTotalMatches.collectAsStateWithLifecycle()
                            val bcSearch by vm.barcodeSearch.collectAsStateWithLifecycle()
                            val bcCat by vm.barcodeCategory.collectAsStateWithLifecycle()
                            BarcodePrintScreen(
                                shop = curShop,
                                products = bcProds,
                                totalMatches = bcTotal,
                                categories = categories,
                                selectedCategory = bcCat,
                                search = bcSearch,
                                printerWorkMode = printerWorkMode,
                                savedConfig = barcodeLabelConfig,
                                onSaveConfig = vm::saveBarcodeLabelConfig,
                                onTogglePrinterMode = {
                                    val next = vm.togglePrinterWorkMode(curShop)
                                    vm.notify(
                                        if (next == com.lankapos.app.hardware.PrinterWorkMode.LABEL_TSPL)
                                            "Switched → Label Mode (TSPL Stickers) ✓"
                                        else
                                            "Switched → Receipt Mode (ESC/POS Roll) ✓"
                                    )
                                },
                                onCategoryChange = vm::setBarcodeCategory,
                                onSearchChange = vm::setBarcodeSearch,
                                onLoadMore = vm::loadMoreBarcodeProducts,
                                onSaveProduct = vm::saveProduct,
                                onGenerateMissingInCategory = vm::generateMissingBarcodesForCategory,
                                onFindByBarcode = vm::findProductByBarcodeAsync,
                                onOpenScannerForBarcode = { cb -> scanTarget = cb; showScanner = true },
                                onOpenPrinterSetup = { moreRoute = MoreRoute.PRINTER },
                                onBack = { moreRoute = MoreRoute.HUB },
                                onNotify = vm::notify
                            )
                        }
                        MoreRoute.PRINTER -> PrinterSetupScreen(
                            shop = curShop,
                            printerWorkMode = printerWorkMode,
                            barcodeLabelConfig = barcodeLabelConfig,
                            onSetPrinterWorkMode = vm::setPrinterWorkMode,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onOpenReceiptDesigner = { moreRoute = MoreRoute.RECEIPT_DESIGN },
                            onOpenBarcodeStudio = { moreRoute = MoreRoute.BARCODE_PRINT },
                            onSaveShop = vm::updateShop,
                            onNotify = vm::notify
                        )
                        MoreRoute.STAFF -> StaffAndRolesScreen(curShop, staff, auditLogs, { moreRoute = MoreRoute.HUB }, vm::saveStaff, vm::deleteStaff)
                        MoreRoute.BUSINESSES -> {
                            val recoverableShops by vm.recoverableDeviceShops.collectAsStateWithLifecycle()
                            BusinessProfilesScreen(
                                shops = allShops,
                                activeShopId = curShop.id,
                                recoverableDeviceShops = recoverableShops,
                                onReclaimShop = vm::reclaimShopToMyAccount,
                                onSelect = vm::switchShop,
                                onCreate = vm::createNewShop,
                                onUpdateBusinessType = vm::updateShopBusinessType,
                                onDeleteShop = { vm.deleteShop(it.id) },
                                onBack = { moreRoute = MoreRoute.HUB }
                            )
                        }
                        MoreRoute.CLOUD -> CloudSyncScreen(
                            isFirebaseConfigured = vm.isFirebaseConfigured,
                            currentUser = currentUser,
                            autoSyncEnabled = curShop.autoSyncEnabled,
                            syncState = syncState,
                            pendingCount = pendingSync,
                            lastSyncMs = lastSyncMs,
                            linkedRepCode = shopAccess.repCode,
                            linkedRepName = shopAccess.repName,
                            pendingRepCode = pendingRepCode,
                            onPendingRepCodeChange = vm::setPendingRepCode,
                            onLookupRepCode = vm::lookupRepCodeAsync,
                            onAttachRepCode = vm::attachRepCodeNow,
                            onToggleAutoSync = { vm.updateShop(curShop.copy(autoSyncEnabled = it)) },
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignedIn = vm::onAuthSignedIn,
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            onBack = { moreRoute = MoreRoute.HUB },
                            onNotify = vm::notify
                        )
                        MoreRoute.SETTINGS -> {
                            val appDb = (context.applicationContext as LankaPosApp).database
                            AppSettingsScreen(
                                shop = curShop,
                                db = appDb,
                                language = language,
                                darkMode = darkMode,
                                lockEnabled = lockEnabled,
                                hasOwnerPin = ownerPinHash.isNotBlank(),
                                isCheckingUpdates = appUpdateState is AppUpdateUiState.Checking,
                                lastAutoBackupMs = lastAutoBackupMs,
                                lastAutoBackupSummary = lastAutoBackupSummary,
                                onLanguage = vm::setLanguage,
                                onDarkMode = vm::setDarkMode,
                                onLockEnabled = vm::setLockEnabled,
                                onSetOwnerPin = vm::setOwnerPin,
                                onSaveShop = vm::updateShop,
                                onRestoreJsonBackup = vm::importJsonBackup,
                                onCheckForUpdates = { vm.checkForAppUpdate(manual = true) },
                                onOpenReceiptDesigner = { moreRoute = MoreRoute.RECEIPT_DESIGN },
                                onBack = { moreRoute = MoreRoute.HUB },
                                onNotify = vm::notify
                            )
                        }
                        MoreRoute.STATUS -> SystemStatusScreen(curShop, vm.isFirebaseConfigured, currentUser?.email.orEmpty(), lastSyncMs, pendingSync, productStats.totalCount, sales.size, customers.size) { moreRoute = MoreRoute.HUB }
                    }
                }
            }
        }

            // Non-blocking top heads-up notification shown after Day 28 on app entry (auto-dismisses in 5.5s)
            com.lankapos.app.ui.components.ActivationReminderNotificationBanner(
                visible = showDay28Banner && activationInfo != null,
                title = s.activationReminderTitle,
                badgeLabel = activationChipLabel,
                body = s.activationReminderBody,
                onDismiss = { showDay28Banner = false },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }

        if (showScanner) {
            BarcodeScannerDialog(
                continuousMode = (tab == 1),
                onBarcodeDetected = { code -> scanTarget?.invoke(code) },
                onDismiss = { showScanner = false }
            )
        }

        unknownBarcode?.let { code ->
            AlertDialog(
                onDismissRequest = vm::clearUnknownBarcode,
                title = { Text("Barcode Not Found") },
                text = { Text("Barcode '$code' is not in your inventory yet. Create a new product with it now?") },
                confirmButton = {
                    Button(onClick = {
                        vm.clearUnknownBarcode()
                        prefillBarcode = code
                        tab = 2
                    }) { Text("Add Product") }
                },
                dismissButton = { TextButton(onClick = vm::clearUnknownBarcode) { Text("Cancel") } }
            )
        }

        AppUpdateDialog(
            state = appUpdateState,
            onStartUpdate = vm::startSafeAppUpdate,
            onInstallVerifiedApk = vm::installVerifiedApk,
            onDismissOptional = vm::dismissOptionalUpdate,
            onDismissError = vm::dismissUpdateError
        )
    }
}
