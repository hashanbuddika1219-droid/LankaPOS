package com.lankapos.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lankapos.app.hardware.BarcodeScannerDialog
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.i18n.stringsFor
import com.lankapos.app.ui.screens.*
import com.lankapos.app.ui.theme.BrandBlue
import com.lankapos.app.ui.theme.BrandBlueTint
import com.lankapos.app.ui.theme.InkSubtle
import com.lankapos.app.ui.theme.LankaPosTheme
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
            LaunchedEffect(darkMode) {
                if (darkMode) enableEdgeToEdge(SystemBarStyle.dark(AndroidColor.TRANSPARENT), SystemBarStyle.dark(AndroidColor.TRANSPARENT))
                else enableEdgeToEdge(SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT), SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT))
            }
            LankaPosTheme(darkTheme = darkMode) {
                LankaPosRoot(vm)
            }
        }
    }
}

@Composable
private fun LankaPosRoot(vm: MainViewModel) {
    val context = LocalContext.current
    val language by vm.language.collectAsStateWithLifecycle()
    val darkMode by vm.darkMode.collectAsStateWithLifecycle()
    val shop by vm.activeShop.collectAsStateWithLifecycle()
    val allShops by vm.allShops.collectAsStateWithLifecycle()
    val summary by vm.dashboardSummary.collectAsStateWithLifecycle()
    val products by vm.products.collectAsStateWithLifecycle()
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
    val checkingOut by vm.isCheckingOut.collectAsStateWithLifecycle()
    val isLocked by vm.isLocked.collectAsStateWithLifecycle()
    val lockEnabled by vm.lockEnabled.collectAsStateWithLifecycle()
    val ownerPinHash by vm.ownerPinHash.collectAsStateWithLifecycle()
    val activeCashier by vm.activeCashierName.collectAsStateWithLifecycle()
    val currentUser by vm.currentUser.collectAsStateWithLifecycle()
    val authSkippedOffline by vm.authSkippedOffline.collectAsStateWithLifecycle()
    val showLoginGate by vm.showLoginGate.collectAsStateWithLifecycle()
    val syncState by vm.syncState.collectAsStateWithLifecycle()
    val pendingSync by vm.pendingSyncCount.collectAsStateWithLifecycle()
    val lastSyncMs by vm.lastSyncMs.collectAsStateWithLifecycle()
    val unknownBarcode by vm.unknownBarcode.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableIntStateOf(0) } // 0=Dashboard, 1=POS, 2=Inventory, 3=Customers, 4=More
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

    val curShop = shop
    if (curShop == null || authSkippedOffline == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = BrandBlue) }
        return
    }

    CompositionLocalProvider(LocalAppStrings provides stringsFor(language)) {
        val s = LocalAppStrings.current
        if (isLocked) {
            val hasPin = ownerPinHash.isNotBlank() || staff.any { it.active && it.pinHash.isNotBlank() }
            LockScreenOverlay(curShop.name, activeCashier, hasPin, vm::unlockWithPin, vm::unlockIfNoPin)
            return@CompositionLocalProvider
        }

        val shouldShowWelcome = showLoginGate || (vm.isFirebaseConfigured && currentUser == null && authSkippedOffline == false)
        if (shouldShowWelcome) {
            if (showLoginGate && authSkippedOffline == true) {
                BackHandler { vm.closeLoginGate() }
            }
            WelcomeLoginScreen(
                isFirebaseConfigured = vm.isFirebaseConfigured,
                language = language,
                canClose = (authSkippedOffline == true),
                onLanguage = vm::setLanguage,
                onSignedIn = vm::onAuthSignedIn,
                onContinueOffline = {
                    if (authSkippedOffline == true) vm.closeLoginGate() else vm.skipAuthOffline()
                },
                onNotify = vm::notify
            )
            return@CompositionLocalProvider
        }

        if (tab == 4 && moreRoute != MoreRoute.HUB) {
            BackHandler { moreRoute = MoreRoute.HUB }
        } else if (tab != 0) {
            BackHandler { tab = 0 }
        }

        fun navigateMore(route: MoreRoute) {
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

        val navItems = listOf(
            Triple(s.navDashboard, Icons.Filled.Home, Icons.Outlined.Home),
            Triple(s.navPos, Icons.Filled.PointOfSale, Icons.Outlined.PointOfSale),
            Triple(s.navInventory, Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
            Triple(s.navCustomers, Icons.Filled.People, Icons.Outlined.People),
            Triple(s.navMore, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz)
        )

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
                when (tab) {
                    0 -> DashboardScreen(
                        shop = curShop, summary = summary, openSession = openSession,
                        activeCashier = activeCashier, currentUser = currentUser,
                        syncState = syncState, pendingSyncCount = pendingSync, lastSyncMs = lastSyncMs,
                        onStartBilling = { tab = 1 },
                        onOpenScanner = { tab = 1; scanTarget = vm::handleBarcodeScan; showScanner = true },
                        onOpenInventory = { tab = 2 },
                        onOpenCustomers = { tab = 3 },
                        onOpenSuppliers = { navigateMore(MoreRoute.SUPPLIERS) },
                        onOpenBills = { navigateMore(MoreRoute.BILLS) },
                        onOpenDrawer = { drawerInitialTab = 0; tab = 4; moreRoute = MoreRoute.DRAWER },
                        onOpenExpenses = { drawerInitialTab = 1; tab = 4; moreRoute = MoreRoute.DRAWER },
                        onOpenReports = { navigateMore(MoreRoute.REPORTS) },
                        onOpenLock = vm::lockNow,
                        onOpenSignIn = vm::openLoginGate,
                        onOpenSync = { navigateMore(MoreRoute.CLOUD) },
                        onSyncNow = { vm.syncCloudNow(silent = false) },
                        onSignOut = { vm.signOut(context, openWelcomeAfter = true) }
                    )
                    1 -> PosScreen(
                        shop = curShop, products = products, categories = categories, customers = customers,
                        heldBills = heldBills, cart = cart, isGridMode = gridMode, isCheckingOut = checkingOut,
                        canApplyDiscount = vm.canApplyDiscount,
                        onToggleGrid = vm::togglePosGridMode,
                        onOpenScanner = { scanTarget = vm::handleBarcodeScan; showScanner = true },
                        onBarcodeEntered = vm::handleBarcodeScan,
                        onAddProduct = { p, q -> vm.addProductToCart(p, q) },
                        onAddManualItem = vm::addManualItem,
                        onUpdateQty = vm::updateCartQty,
                        onUpdateLine = vm::updateCartLine,
                        onSetCustomer = vm::setCartCustomer,
                        onToggleWholesale = vm::toggleWholesale,
                        onSetBillDiscount = vm::setBillDiscount,
                        onHoldBill = vm::holdCurrentBill,
                        onResumeBill = vm::resumeHeldBill,
                        onDeleteHeldBill = vm::deleteHeldBill,
                        onClearCart = vm::clearCart,
                        onCompleteSale = vm::completeSale,
                        onNotify = vm::notify
                    )
                    2 -> InventoryScreen(
                        shop = curShop, products = products, categories = categories, suppliers = suppliers, movements = movements,
                        prefillBarcode = prefillBarcode, onConsumePrefill = { prefillBarcode = null },
                        onOpenScannerForBarcode = { cb -> scanTarget = cb; showScanner = true },
                        onSaveProduct = vm::saveProduct, onSaveProductsBatch = vm::saveProductsBatch,
                        onDeleteProduct = vm::deleteProduct,
                        onAdjustStock = vm::adjustStock, onImportCsv = vm::importCsv, onNotify = vm::notify
                    )
                    3 -> CustomersScreen(
                        shop = curShop, customers = customers, ledger = ledger, sales = sales,
                        onSave = vm::saveCustomer, onDelete = vm::deleteCustomer, onPayDebt = vm::payCustomerDebt,
                        onNotify = vm::notify
                    )
                    4 -> when (moreRoute) {
                        MoreRoute.HUB -> MoreHubScreen(
                            shopName = curShop.name,
                            activeCashier = activeCashier,
                            currentUser = currentUser,
                            openShiftActive = openSession != null,
                            pendingSyncCount = pendingSync,
                            onNavigate = { navigateMore(it) },
                            onOpenSignIn = vm::openLoginGate,
                            onSyncNow = { vm.syncCloudNow(silent = false) },
                            onSignOut = { vm.signOut(context, openWelcomeAfter = true) },
                            onLockNow = vm::lockNow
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
                        MoreRoute.SUPPLIERS -> SuppliersAndPurchasesScreen(
                            shop = curShop, suppliers = suppliers, purchases = purchases, products = products,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onSaveSupplier = vm::saveSupplier,
                            onDeleteSupplier = vm::deleteSupplier,
                            onPaySupplier = vm::paySupplierDebt,
                            onCreatePurchase = vm::createPurchase,
                            onReceivePo = vm::receivePo
                        )
                        MoreRoute.DRAWER -> ExpensesAndDrawerScreen(
                            shop = curShop, expenses = expenses, openSession = openSession,
                            sessions = sessions, entries = drawerEntries, initialTab = drawerInitialTab,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onAddExpense = vm::addExpense, onDeleteExpense = vm::deleteExpense,
                            onOpenSession = vm::openDrawerSession, onCashMove = vm::drawerCashMove,
                            onCloseSession = vm::closeDrawerSession
                        )
                        MoreRoute.REPORTS -> ReportsScreen(curShop, products, sales, expenses, customers, suppliers, { moreRoute = MoreRoute.HUB }, vm::notify)
                        MoreRoute.BRANCHES -> BranchesScreen(curShop, branches, products, transfers, { moreRoute = MoreRoute.HUB }, vm::selectBranch, vm::saveBranch, vm::deleteBranch, vm::transferStock)
                        MoreRoute.BATCHES -> BatchesScreen(curShop, products, batches, { moreRoute = MoreRoute.HUB }, vm::saveBatch, vm::deleteBatch)
                        MoreRoute.RECEIPT_DESIGN -> ReceiptCustomizerScreen(curShop, vm::updateShop, { moreRoute = MoreRoute.HUB }, vm::notify)
                        MoreRoute.PRINTER -> PrinterSetupScreen(
                            shop = curShop,
                            onBack = { moreRoute = MoreRoute.HUB },
                            onOpenReceiptDesigner = { moreRoute = MoreRoute.RECEIPT_DESIGN },
                            onSaveShop = vm::updateShop,
                            onNotify = vm::notify
                        )
                        MoreRoute.STAFF -> StaffAndRolesScreen(curShop, staff, auditLogs, { moreRoute = MoreRoute.HUB }, vm::saveStaff, vm::deleteStaff)
                        MoreRoute.BUSINESSES -> BusinessProfilesScreen(allShops, curShop.id, vm::switchShop, vm::createNewShop) { moreRoute = MoreRoute.HUB }
                        MoreRoute.CLOUD -> CloudSyncScreen(
                            isFirebaseConfigured = vm.isFirebaseConfigured,
                            currentUser = currentUser,
                            autoSyncEnabled = curShop.autoSyncEnabled,
                            syncState = syncState,
                            pendingCount = pendingSync,
                            lastSyncMs = lastSyncMs,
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
                                curShop, appDb, language, darkMode, lockEnabled, ownerPinHash.isNotBlank(),
                                vm::setLanguage, vm::setDarkMode, vm::setLockEnabled, vm::setOwnerPin,
                                vm::updateShop, vm::importJsonBackup,
                                { moreRoute = MoreRoute.RECEIPT_DESIGN }, { moreRoute = MoreRoute.HUB }, vm::notify
                            )
                        }
                        MoreRoute.STATUS -> SystemStatusScreen(curShop, vm.isFirebaseConfigured, currentUser?.email.orEmpty(), lastSyncMs, pendingSync, products.size, sales.size, customers.size) { moreRoute = MoreRoute.HUB }
                    }
                }
            }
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
    }
}
