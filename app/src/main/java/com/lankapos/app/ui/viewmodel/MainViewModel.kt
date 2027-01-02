package com.lankapos.app.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.lankapos.app.BuildConfig
import com.lankapos.app.LankaPosApp
import com.lankapos.app.core.AccountIsolation
import com.lankapos.app.core.AppUpdateInfo
import com.lankapos.app.core.AppUpdateManager
import com.lankapos.app.core.AppUpdateUtils
import com.lankapos.app.core.AttendanceAutoCalculator
import com.lankapos.app.core.AttendanceAutoRules
import com.lankapos.app.core.BusinessProfileCatalog
import com.lankapos.app.core.BusinessTypeProfile
import com.lankapos.app.core.CompanyAttendanceHelpers
import com.lankapos.app.core.CompanyAttendanceMeta
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.FaceIdCooldownGuard
import com.lankapos.app.core.FaceIdProfileStore
import com.lankapos.app.core.FaceProfileRecord
import com.lankapos.app.core.Money
import com.lankapos.app.core.PinCrypto
import com.lankapos.app.core.PinLockoutPolicy
import com.lankapos.app.core.TuitionHelpers
import com.lankapos.app.data.CartLine
import com.lankapos.app.data.ErpOpsRepository
import com.lankapos.app.data.ErpRepository
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.cloud.GlobalAppConfig
import com.lankapos.app.data.cloud.OwnerAdminConfig
import com.lankapos.app.data.cloud.RegisteredShopInfo
import com.lankapos.app.data.cloud.RepCodeLookupResult
import com.lankapos.app.data.cloud.SalesRepInfo
import com.lankapos.app.data.cloud.ShopAccessState
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.PrinterWorkMode
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class Available(
        val info: AppUpdateInfo,
        val showDialog: Boolean = true
    ) : AppUpdateUiState
    data class BackingUpData(
        val info: AppUpdateInfo,
        val stepLabel: String,
        val progressPercent: Int = 8
    ) : AppUpdateUiState
    data class Downloading(
        val info: AppUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val backupStatus: String
    ) : AppUpdateUiState
    data class NeedsInstallPermission(
        val info: AppUpdateInfo,
        val apkPath: String,
        val backupStatus: String
    ) : AppUpdateUiState
    data class ReadyToInstall(
        val info: AppUpdateInfo,
        val apkPath: String,
        val backupStatus: String
    ) : AppUpdateUiState
    data class Failed(
        val info: AppUpdateInfo?,
        val message: String
    ) : AppUpdateUiState
}

data class CloudUserInfo(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String?
) {
    val label: String get() = displayName.ifBlank { email.substringBefore("@").ifBlank { "Account" } }
    val initial: String get() = label.trim().take(1).uppercase().ifBlank { "U" }
    val isSuperAdmin: Boolean get() = OwnerAdminConfig.isSuperAdminEmail(email)
}

private fun FirebaseUser.toCloudUserInfo(): CloudUserInfo = CloudUserInfo(
    uid = uid,
    email = email.orEmpty(),
    displayName = displayName.orEmpty(),
    photoUrl = photoUrl?.toString()
)

data class TuitionAttendanceScanFeedback(
    val scannedCode: String,
    val found: Boolean,
    val student: TuitionStudentEntity? = null,
    val targetClass: TuitionClassEntity? = null,
    val feePaidForMonth: Boolean = false,
    val isFreeCard: Boolean = false,
    val netFeeCents: Long = 0L,
    val monthKey: String = "",
    val message: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class CartState(
    val lines: List<CartLine> = emptyList(),
    val selectedCustomer: CustomerEntity? = null,
    val wholesaleMode: Boolean = false,
    val billDiscountRaw: Double = 0.0,
    val billDiscountIsPercent: Boolean = false,
    val exchangeRefInvoice: String = "",
    val exchangeCreditCents: Long = 0L,
    val resumedHeldBillId: String? = null
) {
    val subtotalCents: Long get() = lines.sumOf { it.lineSubtotalCents }
    val itemDiscountCents: Long get() = lines.sumOf { it.discountCents }
    val afterItemDiscountCents: Long get() = (subtotalCents - itemDiscountCents).coerceAtLeast(0L)
    val billDiscountCents: Long get() = Money.discountCents(afterItemDiscountCents, billDiscountRaw, billDiscountIsPercent)
    val taxableBaseCents: Long get() = (afterItemDiscountCents - billDiscountCents).coerceAtLeast(0L)
    val totalCostCents: Long get() = lines.sumOf { it.lineCostCents }
    val itemCount: Int get() = lines.size

    fun taxCents(shop: ShopEntity?): Long =
        if (shop == null) 0L else Money.taxCents(taxableBaseCents, shop.taxRate, shop.taxEnabled)

    fun grandTotalCents(shop: ShopEntity?): Long =
        (taxableBaseCents + taxCents(shop) - exchangeCreditCents).coerceAtLeast(0L)

    fun profitCents(): Long = Money.profitCents(taxableBaseCents, totalCostCents)
}

data class LastScanFeedback(
    val barcode: String,
    val productId: String? = null,
    val productName: String? = null,
    val unitPriceCents: Long = 0L,
    val qtyInCart: Double = 0.0,
    val found: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class DashboardSummary(
    val todaySalesCents: Long = 0L,
    val todayProfitCents: Long = 0L,
    val todayExpensesCents: Long = 0L,
    val todayBills: Int = 0,
    val cashSalesCents: Long = 0L,
    val cardSalesCents: Long = 0L,
    val bankSalesCents: Long = 0L,
    val creditSalesCents: Long = 0L,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val expiringCount: Int = 0,
    val expiredCount: Int = 0,
    val customerDueCents: Long = 0L,
    val supplierDueCents: Long = 0L,
    val stockValueCents: Long = 0L,
    val productCount: Int = 0,
    val weeklySalesCents: List<Pair<String, Long>> = emptyList()
)

private data class PosQueryParams(val shopId: String, val category: String, val q: String, val limit: Int)
private data class InvQueryParams(val shopId: String, val q: String, val tab: Int, val limit: Int)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LankaPosApp
    private val repo = app.repository
    private val db = app.database
    private val prefs = app.preferences
    private val sync = app.syncEngine
    private val registry = app.registryManager
    private val erpRepo = ErpRepository(app, db)
    private val erpOpsRepo = ErpOpsRepository(app, db)

    private val checkoutGuard = AtomicBoolean(false)
    private var autoSyncJob: Job? = null
    private var presenceJob: Job? = null
    private var isInForeground: Boolean = true
    private var lastBackgroundedAtMs: Long = 0L

    private val _isCheckingOut = MutableStateFlow(false)
    val isCheckingOut = _isCheckingOut.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    private val _unknownBarcode = MutableStateFlow<String?>(null)
    val unknownBarcode = _unknownBarcode.asStateFlow()

    private val _lastScanFeedback = MutableStateFlow<LastScanFeedback?>(null)
    val lastScanFeedback = _lastScanFeedback.asStateFlow()

    private val _activeStaff = MutableStateFlow<StaffEntity?>(null)
    val activeStaff = _activeStaff.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked = _isLocked.asStateFlow()

    private val _cart = MutableStateFlow(CartState())
    val cart = _cart.asStateFlow()

    private val firebaseAuth: FirebaseAuth? = FirebaseBootstrap.authOrNull(app)
    private val _currentUser = MutableStateFlow(firebaseAuth?.currentUser?.toCloudUserInfo())
    val currentUser: StateFlow<CloudUserInfo?> = _currentUser.asStateFlow()

    private val _showLoginGate = MutableStateFlow(false)
    val showLoginGate: StateFlow<Boolean> = _showLoginGate.asStateFlow()

    private val authListener = FirebaseAuth.AuthStateListener { fa ->
        val info = fa.currentUser?.toCloudUserInfo()
        _currentUser.value = info
        if (info != null) {
            startUserRegistryPresence(info)
        } else {
            presenceJob?.cancel()
            registry.stopWatchingUser()
            registry.stopWatchingAllShopsForAdmin()
        }
    }

    val isSuperAdmin: StateFlow<Boolean> = currentUser
        .map { it?.isSuperAdmin == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _currentUser.value?.isSuperAdmin == true)

    val globalAppConfig: StateFlow<GlobalAppConfig> = registry.globalConfig
    val allRegisteredShops: StateFlow<List<RegisteredShopInfo>> = registry.allShops
    val allSalesReps: StateFlow<List<SalesRepInfo>> = registry.allReps
    val myRepProfile: StateFlow<SalesRepInfo?> = registry.myRepProfile
    val myReferredShops: StateFlow<List<RegisteredShopInfo>> = registry.myReferredShops
    val repPortalLoading: StateFlow<Boolean> = registry.repPortalLoading
    val repPortalError: StateFlow<String?> = registry.repPortalError
    val adminLoading: StateFlow<Boolean> = registry.adminLoading
    val adminError: StateFlow<String?> = registry.adminError

    // Combines live Firestore access doc + locally cached access prefs (so turning off internet can't bypass suspension!)
    val shopAccessState: StateFlow<ShopAccessState> = combine(
        currentUser,
        registry.myAccess,
        prefs.cachedAccessFlow
    ) { user, cloud, cached ->
        if (user == null || user.isSuperAdmin) {
            ShopAccessState(status = "ACTIVE", cloudSyncAllowed = true, syncedFromCloud = true)
        } else if (cloud.syncedFromCloud) {
            cloud
        } else if (cached.uid == user.uid) {
            ShopAccessState(
                status = cached.status,
                expiresAt = cached.expiresAt.takeIf { it > 0L },
                createdAt = cached.createdAt,
                suspendedReason = cached.suspendedReason,
                adminNotice = cached.adminNotice,
                cloudSyncAllowed = cached.cloudSyncAllowed,
                syncedFromCloud = false
            )
        } else {
            ShopAccessState(status = "ACTIVE", cloudSyncAllowed = true, syncedFromCloud = false)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShopAccessState())

    val pendingRepCode: StateFlow<String> = prefs.pendingRepCodeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val customShifts: StateFlow<List<String>> = prefs.customShiftsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val customDepartments: StateFlow<List<String>> = prefs.customDepartmentsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val customDesignations: StateFlow<List<String>> = prefs.customDesignationsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val attendanceAutoRules: StateFlow<AttendanceAutoRules> = prefs.attendanceAutoRulesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AttendanceAutoRules())
    val language = prefs.languageFlow.stateIn(viewModelScope, SharingStarted.Eagerly, AppLanguage.ENGLISH)
    val darkMode = prefs.darkModeFlow.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val posGridMode = prefs.posGridModeFlow.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val printerWorkMode: StateFlow<PrinterWorkMode> = prefs.printerWorkModeFlow
        .map { PrinterWorkMode.fromCode(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, PrinterWorkMode.AUTO)
    val barcodeLabelConfig: StateFlow<com.lankapos.app.core.BarcodeLabelConfig> = prefs.barcodeLabelConfigFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.lankapos.app.core.BarcodeLabelConfig())
    val lockEnabled = prefs.lockEnabledFlow.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val ownerPinHash = prefs.ownerPinHashFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val ownerPinSalt = prefs.ownerPinSaltFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val pinFailCount = prefs.pinFailCountFlow.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val pinLockoutUntilMs = prefs.pinLockoutUntilMsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val lastSyncMs = prefs.lastSyncMsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val authSkippedOffline: StateFlow<Boolean?> = prefs.authSkippedOfflineFlow
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val syncState: StateFlow<CloudSyncState> = sync.state
    val activeShopId = prefs.activeShopIdFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "default_shop")
    val pendingSyncCount: StateFlow<Int> = activeShopId
        .flatMapLatest { db.auditAndSyncDao().observePendingCountForShop(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val allShops: StateFlow<List<ShopEntity>> = currentUser
        .flatMapLatest { user -> db.shopDao().observeShopsForOwner(user?.uid.orEmpty()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val activeShop: StateFlow<ShopEntity?> = combine(activeShopId, currentUser) { sid, user ->
        sid to user?.uid.orEmpty()
    }.flatMapLatest { (sid, uid) ->
        db.shopDao().observeShop(sid).map { shop ->
            if (shop != null && AccountIsolation.canAccessShop(uid, shop.ownerUid)) shop else null
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // Super-Admin-only visibility of any other local shops on this device (for 1-tap recovery if a test Gmail claimed default_shop)
    val recoverableDeviceShops: StateFlow<List<ShopEntity>> = combine(
        currentUser,
        db.shopDao().observeShops()
    ) { user, all ->
        if (user == null || !user.isSuperAdmin) emptyList()
        else all.filter { it.ownerUid != user.uid && !AccountIsolation.isShadowCloudShopId(it.id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _faceProfiles = MutableStateFlow<List<FaceProfileRecord>>(emptyList())
    val faceProfiles: StateFlow<List<FaceProfileRecord>> = _faceProfiles.asStateFlow()
    private val faceIdCooldownGuard = FaceIdCooldownGuard(cooldownMs = 60_000L)

    val businessProfile: StateFlow<BusinessTypeProfile> = activeShop
        .map { BusinessProfileCatalog.resolve(it?.businessType) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, BusinessProfileCatalog.DEFAULT_PROFILE)

    // ---------- TUITION / ACADEMY FLOWS (ACTIVE IN TUITION & GYM MODES) ----------
    val tuitionClasses: StateFlow<List<TuitionClassEntity>> = activeShopId
        .flatMapLatest { db.tuitionDao().observeClasses(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tuitionStudents: StateFlow<List<TuitionStudentEntity>> = activeShopId
        .flatMapLatest { db.tuitionDao().observeStudents(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tuitionAttendance: StateFlow<List<TuitionAttendanceEntity>> = activeShopId
        .flatMapLatest { db.tuitionDao().observeAttendance(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tuitionFeePayments: StateFlow<List<TuitionFeePaymentEntity>> = activeShopId
        .flatMapLatest { db.tuitionDao().observeFeePayments(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---------- HIGH-SCALE SQLITE-PAGED PRODUCT FLOWS (50,000+ ITEMS WITH ZERO LAG) ----------
    private val statsDayAnchor: Long = System.currentTimeMillis()
    val productStats: StateFlow<ProductStatsRow> = activeShopId
        .flatMapLatest { sid ->
            val now = System.currentTimeMillis()
            db.productDao().observeProductStats(sid, now, now + 30L * 86_400_000L)
        }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProductStatsRow())

    private val _posSearch = MutableStateFlow("")
    val posSearch: StateFlow<String> = _posSearch.asStateFlow()
    private val _posCategory = MutableStateFlow("All")
    val posCategory: StateFlow<String> = _posCategory.asStateFlow()
    private val _posLimit = MutableStateFlow(60)

    private val debouncedPosQuery: Flow<String> = _posSearch
        .map { it.trim() }
        .debounce { q -> if (q.isEmpty()) 0L else 90L }
        .distinctUntilChanged()

    val posProducts: StateFlow<List<ProductEntity>> = combine(
        activeShopId, _posCategory, debouncedPosQuery, _posLimit
    ) { sid, cat, q, lim -> PosQueryParams(sid, cat, q, lim) }
        .flatMapLatest { p -> db.productDao().observePosProductsPaged(p.shopId, p.category, p.q, p.limit) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val posTotalMatches: StateFlow<Int> = combine(activeShopId, _posCategory, debouncedPosQuery) { sid, cat, q ->
        Triple(sid, cat, q)
    }.flatMapLatest { (sid, cat, q) -> db.productDao().observePosProductsCount(sid, cat, q) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pinnedProducts: StateFlow<List<ProductEntity>> = activeShopId
        .flatMapLatest { sid -> db.productDao().observePinnedProducts(sid, 40) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _invSearch = MutableStateFlow("")
    val invSearch: StateFlow<String> = _invSearch.asStateFlow()
    private val _invTab = MutableStateFlow(0)
    val invTab: StateFlow<Int> = _invTab.asStateFlow()
    private val _invLimit = MutableStateFlow(60)

    private val debouncedInvQuery: Flow<String> = _invSearch
        .map { it.trim() }
        .debounce { q -> if (q.isEmpty()) 0L else 90L }
        .distinctUntilChanged()

    val inventoryProducts: StateFlow<List<ProductEntity>> = combine(
        activeShopId, debouncedInvQuery, _invTab, _invLimit
    ) { sid, q, tab, lim -> InvQueryParams(sid, q, tab, lim) }
        .flatMapLatest { p ->
            val now = statsDayAnchor
            db.productDao().observeInventoryProductsPaged(p.shopId, p.q, p.tab, now, now + 30L * 86_400_000L, p.limit)
        }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val inventoryTotalMatches: StateFlow<Int> = combine(activeShopId, debouncedInvQuery, _invTab) { sid, q, tab ->
        Triple(sid, q, tab)
    }.flatMapLatest { (sid, q, tab) ->
        val now = statsDayAnchor
        db.productDao().observeInventoryProductsCount(sid, q, tab, now, now + 30L * 86_400_000L)
    }.conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // SQLite-paged Barcode Label Studio flows (filtered by existing shop Categories, 50,000+ ready)
    private val _barcodeSearch = MutableStateFlow("")
    val barcodeSearch: StateFlow<String> = _barcodeSearch.asStateFlow()
    private val _barcodeCategory = MutableStateFlow("All")
    val barcodeCategory: StateFlow<String> = _barcodeCategory.asStateFlow()
    private val _barcodeLimit = MutableStateFlow(80)

    private val debouncedBarcodeQuery: Flow<String> = _barcodeSearch
        .map { it.trim() }
        .debounce { q -> if (q.isEmpty()) 0L else 90L }
        .distinctUntilChanged()

    val barcodeProducts: StateFlow<List<ProductEntity>> = combine(
        activeShopId, _barcodeCategory, debouncedBarcodeQuery, _barcodeLimit
    ) { sid, cat, q, lim -> PosQueryParams(sid, cat, q, lim) }
        .flatMapLatest { p -> db.productDao().observePosProductsPaged(p.shopId, p.category, p.q, p.limit) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val barcodeTotalMatches: StateFlow<Int> = combine(activeShopId, _barcodeCategory, debouncedBarcodeQuery) { sid, cat, q ->
        Triple(sid, cat, q)
    }.flatMapLatest { (sid, cat, q) -> db.productDao().observePosProductsCount(sid, cat, q) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Bounded picker list (top 500) used lazily ONLY when Branches / Batches / PO / Reports screens open
    val pickerProducts: StateFlow<List<ProductEntity>> = activeShopId
        .flatMapLatest { db.productDao().observeTopProducts(it, 500) }
        .conflate()
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val branches = activeShopId.flatMapLatest { db.branchDao().observeBranches(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val staff = activeShopId.flatMapLatest { db.staffDao().observeStaff(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categories = activeShopId.flatMapLatest { db.productDao().observeCategories(it) }
        .map { listOf("All") + it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), listOf("All"))
    val batches = activeShopId.flatMapLatest { db.batchDao().observeBatches(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val movements = activeShopId.flatMapLatest { db.stockDao().observeMovements(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val transfers = activeShopId.flatMapLatest { db.stockDao().observeTransfers(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val customers = activeShopId.flatMapLatest { db.partyDao().observeCustomers(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val suppliers = activeShopId.flatMapLatest { db.partyDao().observeSuppliers(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val ledgerEntries = activeShopId.flatMapLatest { db.partyDao().observeLedger(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sales = activeShopId.flatMapLatest { db.saleDao().observeSales(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val saleItems = activeShopId.flatMapLatest { db.saleDao().observeAllSaleItems(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val returns = activeShopId.flatMapLatest { db.saleDao().observeReturns(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val heldBills = activeShopId.flatMapLatest { db.saleDao().observeHeldBills(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val purchases = activeShopId.flatMapLatest { db.purchaseDao().observePurchases(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val purchaseItems = activeShopId.flatMapLatest { db.purchaseDao().observeAllPurchaseItems(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val expenses = activeShopId.flatMapLatest { db.expenseAndDrawerDao().observeExpenses(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val drawerSessions = activeShopId.flatMapLatest { db.expenseAndDrawerDao().observeSessions(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val openSession = drawerSessions.map { list -> list.firstOrNull { it.status == "OPEN" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val drawerEntries = activeShopId.flatMapLatest { db.expenseAndDrawerDao().observeEntries(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val auditLogs = activeShopId.flatMapLatest { db.auditAndSyncDao().observeAuditLogs(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeCashierName: StateFlow<String> = _activeStaff.map { it?.name ?: "Owner" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "Owner")
    val activeRole: StateFlow<String> = _activeStaff.map { it?.role ?: "OWNER" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "OWNER")

    val canApplyDiscount: Boolean get() = _activeStaff.value?.canApplyDiscount ?: true
    val maxDiscountPct: Double get() = _activeStaff.value?.maxDiscountPercent ?: 100.0
    val canRefundCancel: Boolean get() = _activeStaff.value?.canRefundCancel ?: true
    val canViewReports: Boolean get() = _activeStaff.value?.canViewReports ?: true
    val canManageSettings: Boolean get() = _activeStaff.value?.canManageSettings ?: true

    val isFirebaseConfigured: Boolean get() = FirebaseBootstrap.isConfigured(app)

    // Dashboard uses 1-row SQLite aggregate productStats instead of scanning 50,000 products in Kotlin!
    val dashboardSummary: StateFlow<DashboardSummary> = combine(
        productStats, sales, expenses, customers, suppliers
    ) { stats, sls, exps, custs, sups ->
        computeDashboard(stats, sls, exps, custs, sups)
    }.conflate()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardSummary())

    // ---------- ZERO-DATA-LOSS IN-APP AUTO-UPDATE ----------
    private val _appUpdateState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    val appUpdateState: StateFlow<AppUpdateUiState> = _appUpdateState.asStateFlow()

    val lastAutoBackupMs: StateFlow<Long> = prefs.lastAutoBackupMsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val lastAutoBackupSummary: StateFlow<String> = prefs.lastAutoBackupSummaryFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private var lastUpdateCheckMs: Long = 0L
    private var updateJob: Job? = null

    init {
        firebaseAuth?.addAuthStateListener(authListener)
        viewModelScope.launch(Dispatchers.IO) {
            AppUpdateManager.cleanupOldCachedApks(app)
        }
        viewModelScope.launch {
            prefs.printerWorkModeFlow.collect { raw ->
                ThermalPrinter.setWorkMode(PrinterWorkMode.fromCode(raw))
            }
        }
        viewModelScope.launch {
            activeShopId.collect { sid ->
                val loaded = withContext(Dispatchers.IO) {
                    FaceIdProfileStore.loadProfiles(app.filesDir, sid)
                }
                _faceProfiles.value = loaded
            }
        }
        // React in real time if Owner sets a higher minAppVersion in Admin Panel
        viewModelScope.launch {
            globalAppConfig.map { it.minAppVersion.trim() }.distinctUntilChanged().collect { minVer ->
                if (minVer.isNotBlank() && !isSuperAdmin.value && AppUpdateUtils.isBelowMinimumVersion(BuildConfig.VERSION_NAME, minVer)) {
                    checkForAppUpdate(manual = false, forceCheck = true)
                }
            }
        }
        viewModelScope.launch {
            val curUser = firebaseAuth?.currentUser?.toCloudUserInfo()
            val shop = activateWorkspaceForUser(curUser, tryCloudRestore = curUser != null)
            if (curUser != null) {
                startUserRegistryPresence(curUser)
                if (shop.autoSyncEnabled) {
                    delay(1200L)
                    syncCloudNow(silent = true, shopIdOverride = shop.id)
                }
            }
            delay(2500L)
            checkForAppUpdate(manual = false)
        }
    }

    override fun onCleared() {
        presenceJob?.cancel()
        updateJob?.cancel()
        registry.stopWatchingUser()
        registry.stopWatchingAllShopsForAdmin()
        firebaseAuth?.removeAuthStateListener(authListener)
        super.onCleared()
    }

    fun checkForAppUpdate(manual: Boolean = false, forceCheck: Boolean = false) {
        val current = _appUpdateState.value
        if (current is AppUpdateUiState.BackingUpData ||
            current is AppUpdateUiState.Downloading ||
            current is AppUpdateUiState.Checking
        ) return

        val now = System.currentTimeMillis()
        if (!manual && !forceCheck && now - lastUpdateCheckMs < 5L * 60_000L) return
        lastUpdateCheckMs = now

        val prevState = current
        if (manual) _appUpdateState.value = AppUpdateUiState.Checking

        viewModelScope.launch {
            val minVer = if (isSuperAdmin.value) "" else globalAppConfig.value.minAppVersion
            val isTargetedErpChannel = isSuperAdmin.value ||
                BusinessProfileCatalog.resolve(activeShop.value?.businessType).isManufacturingErpMode
            val result = AppUpdateManager.checkForUpdate(
                minRequiredVersion = minVer,
                context = app,
                isAdminChannel = isTargetedErpChannel
            )
            result.onSuccess { info ->
                if (info == null) {
                    _appUpdateState.value = AppUpdateUiState.Idle
                    if (manual) notify("BILLQIVA is up to date (v${BuildConfig.VERSION_NAME}) ✓")
                } else {
                    // Always present the New Update card on every app entry until updated
                    _appUpdateState.value = AppUpdateUiState.Available(info = info, showDialog = true)
                }
            }.onFailure { err ->
                if (manual) {
                    _appUpdateState.value = prevState.takeUnless { it is AppUpdateUiState.Checking } ?: AppUpdateUiState.Idle
                    notify("Update check failed: ${err.localizedMessage ?: "Check internet connection"}")
                }
            }
        }
    }

    fun openUpdateDialog() {
        val st = _appUpdateState.value
        if (st is AppUpdateUiState.Available) {
            _appUpdateState.value = st.copy(showDialog = true)
        }
    }

    fun dismissOptionalUpdate(info: AppUpdateInfo) {
        if (info.isMandatory) return
        // Dismiss for this foreground session only — will show again next time user enters the app until updated!
        _appUpdateState.value = AppUpdateUiState.Available(info = info, showDialog = false)
    }

    fun dismissUpdateError() {
        val st = _appUpdateState.value
        if (st is AppUpdateUiState.Failed) {
            _appUpdateState.value = if (st.info != null) {
                AppUpdateUiState.Available(info = st.info, showDialog = false)
            } else {
                AppUpdateUiState.Idle
            }
        }
    }

    /**
     * Zero-Data-Loss In-App Upgrade Pipeline:
     * 1. Flushes SQLite WAL journal & creates a local safety JSON snapshot under filesDir/backups/
     * 2. Flushes pending offline records to Firebase Cloud Firestore (if signed in)
     * 3. Downloads APK with live progress & verifies packageName + versionCode + SHA-256 certificate
     * 4. Checks Android 8+ install permission and launches in-place Package Installer
     */
    fun startSafeAppUpdate(info: AppUpdateInfo) {
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            val shopId = activeShopId.value
            val backupParts = mutableListOf<String>()

            // Step 1: SQLite WAL checkpoint + Local Safety Backup Snapshot
            _appUpdateState.value = AppUpdateUiState.BackingUpData(
                info = info,
                stepLabel = "Saving automatic local safety backup...",
                progressPercent = 8
            )
            val snapRes = withContext(Dispatchers.IO) {
                ReceiptAndReportExporter.createPreUpdateSafetyBackup(
                    context = app,
                    db = db,
                    shopId = shopId,
                    fromVersion = BuildConfig.VERSION_NAME,
                    toVersion = info.versionName
                )
            }
            snapRes.onSuccess { (_, summary) ->
                prefs.recordAutoBackup(System.currentTimeMillis(), summary)
                backupParts.add("Local Backup ($summary)")
            }

            // Step 2: Flush pending records to Firebase Cloud (bounded 8s so slow networks never stall)
            val canCloud = _currentUser.value != null && (isSuperAdmin.value || shopAccessState.value.cloudSyncAllowed)
            if (canCloud) {
                _appUpdateState.value = AppUpdateUiState.BackingUpData(
                    info = info,
                    stepLabel = "Syncing latest bills & stock to Cloud...",
                    progressPercent = 18
                )
                val synced = withTimeoutOrNull(8_000L) {
                    sync.syncNow(shopId, allowCloudSync = true)
                }
                if (synced != null && synced.isSuccess) {
                    prefs.setLastSyncMs(System.currentTimeMillis())
                    backupParts.add("Cloud Synced")
                }
            }

            val backupStatus = if (backupParts.isNotEmpty()) {
                "✓ Data Protected: ${backupParts.joinToString(" + ")}"
            } else {
                "✓ Local Database Checkpointed Safely"
            }

            // Step 3: Download & Cryptographically Verify APK
            _appUpdateState.value = AppUpdateUiState.Downloading(
                info = info,
                downloadedBytes = 0L,
                totalBytes = info.effectiveDownloadBytes.coerceAtLeast(info.apkSizeBytes),
                backupStatus = backupStatus
            )
            val dlResult = AppUpdateManager.downloadAndVerifyApk(app, info) { done, total ->
                _appUpdateState.value = AppUpdateUiState.Downloading(
                    info = info,
                    downloadedBytes = done,
                    totalBytes = total,
                    backupStatus = backupStatus
                )
            }

            dlResult.onSuccess { apkFile ->
                if (!AppUpdateManager.canInstallPackages(app)) {
                    _appUpdateState.value = AppUpdateUiState.NeedsInstallPermission(
                        info = info,
                        apkPath = apkFile.absolutePath,
                        backupStatus = backupStatus
                    )
                } else {
                    _appUpdateState.value = AppUpdateUiState.ReadyToInstall(
                        info = info,
                        apkPath = apkFile.absolutePath,
                        backupStatus = backupStatus
                    )
                    AppUpdateManager.launchApkInstaller(app, apkFile).onFailure { err ->
                        _appUpdateState.value = AppUpdateUiState.Failed(
                            info = info,
                            message = err.localizedMessage ?: "Could not open Android installer."
                        )
                    }
                }
            }.onFailure { err ->
                _appUpdateState.value = AppUpdateUiState.Failed(
                    info = info,
                    message = err.localizedMessage ?: "Update download failed. Check internet and try again."
                )
            }
        }
    }

    fun installVerifiedApk(apkPath: String) {
        val file = File(apkPath)
        AppUpdateManager.launchApkInstaller(app, file).onFailure { err ->
            notify(err.localizedMessage ?: "Could not start installer")
        }
    }

    fun onAppResume() {
        val st = _appUpdateState.value
        if (st is AppUpdateUiState.NeedsInstallPermission && AppUpdateManager.canInstallPackages(app)) {
            _appUpdateState.value = AppUpdateUiState.ReadyToInstall(
                info = st.info,
                apkPath = st.apkPath,
                backupStatus = st.backupStatus
            )
            installVerifiedApk(st.apkPath)
        }
    }

    // ---------- POS & INVENTORY SQLITE QUERY CONTROLS ----------
    fun setPosSearch(q: String) {
        _posSearch.value = q
        _posLimit.value = 60
    }

    fun setPosCategory(cat: String) {
        _posCategory.value = cat
        _posLimit.value = 60
    }

    fun loadMorePosProducts() {
        val current = _posLimit.value
        if (current < posTotalMatches.value) {
            _posLimit.value = current + 60
        }
    }

    fun setInvSearch(q: String) {
        _invSearch.value = q
        _invLimit.value = 60
    }

    fun setInvTab(tab: Int) {
        _invTab.value = tab
        _invLimit.value = 60
    }

    fun loadMoreInventoryProducts() {
        val current = _invLimit.value
        if (current < inventoryTotalMatches.value) {
            _invLimit.value = current + 60
        }
    }

    suspend fun findProductByBarcodeAsync(code: String): ProductEntity? =
        repo.findProductByBarcode(activeShopId.value, code)

    suspend fun getAllProductsForExport(): List<ProductEntity> =
        db.productDao().getAllNow(activeShopId.value)

    // ---------- ONLINE PRESENCE & ADMIN PANEL ----------
    fun onAppForeground() {
        isInForeground = true
        val now = System.currentTimeMillis()
        val wasBackgroundedLong = lastBackgroundedAtMs > 0L && (now - lastBackgroundedAtMs >= 3_000L)
        val hasAnyPin = ownerPinHash.value.isNotBlank() || staff.value.any { it.active && it.pinHash.isNotBlank() }
        if (PinLockoutPolicy.shouldAutoLockOnReturn(lockEnabled.value, hasAnyPin, lastBackgroundedAtMs, now)) {
            _isLocked.value = true
        }
        lastBackgroundedAtMs = 0L
        val signedIn = _currentUser.value
        if (signedIn != null) {
            startUserRegistryPresence(signedIn)
            if (activeShop.value?.autoSyncEnabled == true && now - lastSyncMs.value > 25_000L) {
                syncCloudNow(silent = true)
            }
        }
        // Re-present the BILLQIVA New Update card every time user re-enters the app if still not updated
        val curUpd = _appUpdateState.value
        if (wasBackgroundedLong && curUpd is AppUpdateUiState.Available && !curUpd.showDialog) {
            _appUpdateState.value = curUpd.copy(showDialog = true)
        }
        checkForAppUpdate(manual = false)
    }

    fun onAppBackground() {
        isInForeground = false
        lastBackgroundedAtMs = System.currentTimeMillis()
        presenceJob?.cancel()
        val uid = _currentUser.value?.uid ?: return
        viewModelScope.launch { registry.markOffline(uid) }
    }

    private fun startUserRegistryPresence(user: CloudUserInfo) {
        registry.startWatchingUser(
            uid = user.uid,
            email = user.email,
            onForceSignOut = {
                viewModelScope.launch {
                    notify("Admin signed out this device")
                    signOut(app, openWelcomeAfter = true)
                }
            }
        )
        presenceJob?.cancel()
        presenceJob = viewModelScope.launch {
            while (isInForeground) {
                pushHeartbeatOnce(user, isOnline = true)
                delay(60_000L)
            }
        }
    }

    private suspend fun pushHeartbeatOnce(
        user: CloudUserInfo,
        isOnline: Boolean,
        shopOverride: ShopEntity? = null
    ) {
        var shop = shopOverride
            ?: db.shopDao().getShop(activeShopId.value)?.takeIf { AccountIsolation.canAccessShop(user.uid, it.ownerUid) }
            ?: activeShop.value?.takeIf { AccountIsolation.canAccessShop(user.uid, it.ownerUid) }
            ?: db.shopDao().getShopsForOwner(user.uid).firstOrNull()
            ?: return
        // HARD MULTI-ACCOUNT GUARD: never push another account's shop to this user's registry!
        if (!AccountIsolation.canAccessShop(user.uid, shop.ownerUid)) return
        // Placeholder shop name -> use the signed-in registrant's own name (never the admin's).
        if (shop.name.isBlank() || shop.name.trim() == "My BILLQIVA Shop" || shop.name.trim() == "My ZELVO Shop") {
            val ownName = user.displayName.trim()
                .ifBlank { user.email.substringBefore('@').trim() }
            if (ownName.isNotBlank()) {
                shop = shop.copy(
                    name = ownName.take(120),
                    ownerUid = user.uid,
                    updatedAt = System.currentTimeMillis(),
                    syncStatus = SyncStatus.PENDING
                )
                runCatching { db.shopDao().upsert(shop) }
            }
        }
        val prodCount = runCatching { db.productDao().getProductCountNow(shop.id) }.getOrDefault(0)
        val salesCount = runCatching { db.saleDao().getSalesCountNow(shop.id) }.getOrDefault(0)
        val custCount = runCatching { db.partyDao().getCustomerCountNow(shop.id) }.getOrDefault(0)
        registry.pushPresenceHeartbeat(
            uid = user.uid,
            email = user.email,
            displayName = user.displayName,
            shop = shop,
            productCount = prodCount,
            salesCount = salesCount,
            todaySalesCents = dashboardSummary.value.todaySalesCents,
            customerCount = custCount,
            lastSyncAt = lastSyncMs.value,
            isOnline = isOnline
        ).onSuccess { outcome ->
            outcome.linkedRepMessage?.let { notify(it) }
            outcome.repWarningMessage?.let { notify(it) }
        }
    }

    fun setPendingRepCode(code: String) {
        viewModelScope.launch { prefs.setPendingRepCode(code) }
    }

    suspend fun lookupRepCodeAsync(code: String): Result<RepCodeLookupResult?> =
        registry.lookupRepCode(code)

    fun attachRepCodeNow(code: String, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        val uid = _currentUser.value?.uid
        if (uid.isNullOrBlank()) {
            setPendingRepCode(code)
            onDone(false, "Sign in first to link Rep code")
            return
        }
        viewModelScope.launch {
            registry.attachRepCodeToMyShop(uid, code)
                .onSuccess { res ->
                    val msg = "🤝 Linked to Rep: ${res.repName} (#${res.code}) ✓"
                    notify(msg)
                    onDone(true, msg)
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Could not link Rep code"
                    notify(msg)
                    onDone(false, msg)
                }
        }
    }

    fun refreshMyAccessStatus() {
        val uid = _currentUser.value?.uid ?: return
        viewModelScope.launch {
            registry.refreshAccessNow(uid)
                .onSuccess { st ->
                    if (st.status == "ACTIVE" && !st.isExpired()) notify("Account active ✓")
                    else notify("Current status: ${st.status}")
                }
                .onFailure { notify("Could not reach server — check internet") }
        }
    }

    fun startAdminWatch() { registry.startWatchingAllShopsForAdmin() }
    fun stopAdminWatch() { registry.stopWatchingAllShopsForAdmin() }

    fun refreshAdminShopsNow() {
        viewModelScope.launch {
            registry.refreshAllShopsNow()
                .onSuccess { count -> notify("Refreshed $count registered shops ✓") }
                .onFailure { notify(it.localizedMessage ?: "Refresh failed") }
        }
    }

    fun adminQuickSetShopStatus(target: RegisteredShopInfo, newStatus: String, reason: String) {
        viewModelScope.launch {
            registry.adminQuickSetStatus(target, newStatus, reason)
                .onSuccess {
                    notify(if (newStatus == "ACTIVE") "Activated ${target.shopName.ifBlank { target.email }} (30 days ✓)" else "Deactivated ${target.shopName.ifBlank { target.email }}")
                }
                .onFailure { notify(it.localizedMessage ?: "Admin update failed") }
        }
    }

    fun adminRenewShop30Days(target: RegisteredShopInfo) {
        viewModelScope.launch {
            registry.adminRenew30Days(target)
                .onSuccess {
                    notify("Renewed ${target.shopName.ifBlank { target.email }} for 30 days (Day 1/30) ✓")
                }
                .onFailure { notify(it.localizedMessage ?: "Renew failed") }
        }
    }

    fun adminUpdateShop(
        target: RegisteredShopInfo,
        status: String,
        plan: String,
        expiresAt: Long?,
        reason: String,
        note: String,
        notice: String,
        cloudAllowed: Boolean,
        forceSignOut: Boolean,
        repCode: String = target.repCode,
        repName: String = target.repName
    ) {
        viewModelScope.launch {
            registry.adminUpdateShop(target, status, plan, expiresAt, reason, note, notice, cloudAllowed, forceSignOut, repCode, repName)
                .onSuccess { notify("Updated ${target.shopName.ifBlank { target.email }} ✓") }
                .onFailure { notify(it.localizedMessage ?: "Update failed") }
        }
    }

    fun adminSaveSalesRep(
        email: String,
        repCode: String,
        name: String,
        phone: String,
        area: String,
        commissionPerShopCents: Long,
        active: Boolean,
        notes: String,
        existingRep: SalesRepInfo? = null,
        onResult: (Result<SalesRepInfo>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = registry.adminSaveSalesRep(email, repCode, name, phone, area, commissionPerShopCents, active, notes, existingRep)
            res.onSuccess { saved ->
                notify("Saved Rep: ${saved.name} (#${saved.repCode}) ✓")
            }.onFailure { err ->
                notify(err.localizedMessage ?: "Failed to save Sales Rep")
            }
            onResult(res)
        }
    }

    fun adminToggleSalesRepActive(rep: SalesRepInfo, active: Boolean) {
        viewModelScope.launch {
            registry.adminToggleSalesRepActive(rep, active)
                .onSuccess {
                    notify(if (active) "Activated Rep ${rep.name} (#${rep.repCode}) ✓" else "Paused Rep ${rep.name} (#${rep.repCode})")
                }
                .onFailure { notify(it.localizedMessage ?: "Failed to update Rep status") }
        }
    }

    fun adminDeleteSalesRep(rep: SalesRepInfo) {
        viewModelScope.launch {
            registry.adminDeleteSalesRep(rep)
                .onSuccess { notify("Deleted Rep ${rep.name} (#${rep.repCode})") }
                .onFailure { notify(it.localizedMessage ?: "Failed to delete Rep") }
        }
    }

    fun adminDeleteShop(target: RegisteredShopInfo) {
        viewModelScope.launch {
            registry.adminDeleteShopRecord(target)
                .onSuccess { notify("Removed ${target.shopName.ifBlank { target.email }}") }
                .onFailure { notify(it.localizedMessage ?: "Remove failed") }
        }
    }

    fun adminSaveGlobalConfig(config: GlobalAppConfig) {
        viewModelScope.launch {
            registry.adminSaveGlobalConfig(config)
                .onSuccess { notify("Global BILLQIVA controls saved ✓") }
                .onFailure { notify(it.localizedMessage ?: "Failed to save global controls") }
        }
    }

    fun notify(msg: String) {
        _messages.tryEmit(msg)
    }

    fun setLanguage(lang: AppLanguage) { viewModelScope.launch { prefs.setLanguage(lang) } }
    fun setDarkMode(enabled: Boolean) { viewModelScope.launch { prefs.setDarkMode(enabled) } }
    fun togglePosGridMode() { viewModelScope.launch { prefs.setPosGridMode(!posGridMode.value) } }
    fun setPrinterWorkMode(mode: PrinterWorkMode) {
        ThermalPrinter.setWorkMode(mode)
        viewModelScope.launch { prefs.setPrinterWorkMode(mode.code) }
    }
    fun togglePrinterWorkMode(shop: ShopEntity): PrinterWorkMode {
        val currentEff = ThermalPrinter.resolveEffectiveWorkMode(shop, printerWorkMode.value)
        val next = if (currentEff == PrinterWorkMode.LABEL_TSPL) PrinterWorkMode.RECEIPT_ESCPOS else PrinterWorkMode.LABEL_TSPL
        setPrinterWorkMode(next)
        return next
    }
    fun saveBarcodeLabelConfig(cfg: com.lankapos.app.core.BarcodeLabelConfig) {
        viewModelScope.launch {
            prefs.saveBarcodeLabelConfig(cfg)
            val lbl = if (cfg.size == com.lankapos.app.core.BarcodeLabelSize.CUSTOM) {
                "${cfg.safeCustomWidthMm}×${cfg.safeCustomHeightMm} mm"
            } else cfg.size.label
            notify("Saved Barcode Size: $lbl ✓")
        }
    }
    fun setLockEnabled(enabled: Boolean) { viewModelScope.launch { prefs.setLockEnabled(enabled) } }
    fun lockNow() { _isLocked.value = true }
    fun clearUnknownBarcode() { _unknownBarcode.value = null }

    /**
     * Switches the active Room workspace to the strictly isolated shop(s) owned by [user]
     * (or unowned offline guest workspace when [user] is null).
     * Guarantees zero cross-account data leakage AND zero data loss on app updates.
     */
    private suspend fun activateWorkspaceForUser(
        user: CloudUserInfo?,
        tryCloudRestore: Boolean = false
    ): ShopEntity {
        val uid = user?.uid.orEmpty()
        val lastUid = prefs.getLastSignedInUid()
        val rememberedShop = prefs.getLastActiveShopForUid(uid)

        // STEP 1 (CRITICAL): ALWAYS resolve/reclaim local workspace FIRST so legacy unowned shops
        // (and any data hidden behind a v1.16.1 shadow shop) are reclaimed BEFORE cloud restore runs!
        var resolved = repo.ensureWorkspaceForAccount(
            targetUid = uid,
            displayName = user?.displayName.orEmpty(),
            email = user?.email.orEmpty(),
            lastSignedInUid = lastUid,
            rememberedShopIdForTarget = rememberedShop
        )

        // STEP 2: Discover all remote shops owned by this exact UID so every shop created on
        // another phone/Web with the same Gmail is immediately available locally. If the current
        // local shop is an empty placeholder, switch directly to the account's active cloud shop!
        if (uid.isNotBlank() && tryCloudRestore) {
            val isLocalEmpty = repo.isShopLocallyEmptyNow(resolved.id)
            val restoredId = runCatching { sync.restoreAccountShopsFromCloud(uid) }.getOrNull()
            if (isLocalEmpty && !restoredId.isNullOrBlank() && restoredId != resolved.id) {
                val restoredShop = db.shopDao().getShop(restoredId)
                if (restoredShop != null && AccountIsolation.canAccessShop(uid, restoredShop.ownerUid)) {
                    val emptyPlaceholderId = resolved.id
                    resolved = restoredShop
                    if (emptyPlaceholderId == AccountIsolation.primaryShopIdForUid(uid)) {
                        repo.deleteEmptyShopIfUnused(emptyPlaceholderId)
                    }
                }
            }
        }

        prefs.setActiveShopId(resolved.id)
        prefs.setLastActiveShopForUid(uid, resolved.id)
        if (uid.isNotBlank()) {
            if (lastUid.isNotBlank() && lastUid != uid) {
                prefs.resetDeltaPullCursors()
                prefs.setLastSyncMs(0L)
            }
            prefs.setLastSignedInUid(uid)
        }
        _cart.value = CartState()
        _activeStaff.value = null
        _posSearch.value = ""
        _invSearch.value = ""
        _barcodeSearch.value = ""
        _unknownBarcode.value = null
        _lastScanFeedback.value = null
        return resolved
    }

    /** Super-Admin-only 1-tap device recovery if a test Gmail accidentally claimed a local legacy shop. */
    fun reclaimShopToMyAccount(shopId: String) {
        val user = _currentUser.value ?: return
        if (!user.isSuperAdmin) return
        viewModelScope.launch {
            val reclaimed = repo.reclaimShopForOwner(shopId, user.uid)
            if (reclaimed != null) {
                prefs.setActiveShopId(reclaimed.id)
                prefs.setLastActiveShopForUid(user.uid, reclaimed.id)
                _cart.value = CartState()
                notify("Recovered '${reclaimed.name}' to your account ✓")
                pushHeartbeatOnce(user, isOnline = isInForeground, shopOverride = reclaimed)
            }
        }
    }

    fun skipAuthOffline() {
        _showLoginGate.value = false
        viewModelScope.launch {
            activateWorkspaceForUser(null, tryCloudRestore = false)
            prefs.setAuthSkippedOffline(true)
        }
    }

    fun openLoginGate() { _showLoginGate.value = true }
    fun closeLoginGate() { _showLoginGate.value = false }

    fun onAuthSignedIn() {
        val user = firebaseAuth?.currentUser?.toCloudUserInfo()
        _currentUser.value = user
        _showLoginGate.value = false
        viewModelScope.launch {
            prefs.recordSignInTime(System.currentTimeMillis())
            prefs.setAuthSkippedOffline(true)
            val shop = activateWorkspaceForUser(user, tryCloudRestore = user != null)
            if (user != null) {
                pushHeartbeatOnce(user, isOnline = true, shopOverride = shop)
                startUserRegistryPresence(user)
                if (shop.autoSyncEnabled) {
                    syncCloudNow(silent = false, shopIdOverride = shop.id)
                }
            }
        }
    }

    fun signOut(context: Context, openWelcomeAfter: Boolean = true) {
        val prevUid = _currentUser.value?.uid.orEmpty()
        presenceJob?.cancel()
        autoSyncJob?.cancel()
        registry.stopWatchingUser()
        registry.stopWatchingAllShopsForAdmin()
        viewModelScope.launch {
            if (prevUid.isNotBlank()) {
                // Lock any legacy unowned shops to the signing-out Gmail account BEFORE clearing auth
                // so the next Gmail account signing in on this phone can NEVER see them!
                val lastUid = prefs.getLastSignedInUid()
                val allLocal = db.shopDao().getAllShopsNow()
                val otherAccountOwns = allLocal.any { it.ownerUid.isNotBlank() && it.ownerUid != prevUid }
                if (!otherAccountOwns && (lastUid.isBlank() || lastUid == prevUid)) {
                    db.shopDao().claimUnownedShops(prevUid)
                }
                prefs.setLastSignedInUid(prevUid)
                prefs.setLastActiveShopForUid(prevUid, activeShopId.value)
                registry.markOffline(prevUid)
            }
            firebaseAuth?.signOut()
            _currentUser.value = null
            _cart.value = CartState()
            _activeStaff.value = null
            _isLocked.value = false
            prefs.clearCachedAccess()
            prefs.resetDeltaPullCursors()
            prefs.setLastSyncMs(0L)
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
            if (openWelcomeAfter) {
                prefs.setAuthSkippedOffline(false)
                _showLoginGate.value = true
            } else {
                activateWorkspaceForUser(null, tryCloudRestore = false)
            }
            notify("Signed out — account data safely isolated ✓")
        }
    }

    private fun scheduleAutoSync() {
        if (firebaseAuth?.currentUser == null) return
        if (activeShop.value?.autoSyncEnabled != true) return
        if (!isSuperAdmin.value && !shopAccessState.value.cloudSyncAllowed) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            delay(4000L)
            syncCloudNow(silent = true)
        }
    }

    fun setOwnerPin(pin: String): Boolean {
        if (!PinCrypto.isValidPinFormat(pin)) {
            notify("PIN must be 4 to 8 digits")
            return false
        }
        val hashed = PinCrypto.hashPin(pin)
        viewModelScope.launch {
            prefs.setOwnerPin(hashed.hash, hashed.salt)
            notify("Encrypted Owner PIN saved")
        }
        return true
    }

    fun unlockWithPin(pin: String): Boolean {
        val nowMs = System.currentTimeMillis()
        if (PinLockoutPolicy.isLockedOut(pinLockoutUntilMs.value, nowMs)) {
            return false
        }
        if (ownerPinHash.value.isNotBlank() && PinCrypto.verifyPin(pin, ownerPinHash.value, ownerPinSalt.value)) {
            _activeStaff.value = null
            _isLocked.value = false
            viewModelScope.launch { prefs.clearPinLockoutState() }
            notify("Unlocked as Owner")
            return true
        }
        val match = staff.value.firstOrNull {
            it.active && it.pinHash.isNotBlank() && PinCrypto.verifyPin(pin, it.pinHash, it.pinSalt)
        }
        if (match != null) {
            _activeStaff.value = match
            _isLocked.value = false
            viewModelScope.launch { prefs.clearPinLockoutState() }
            notify("Switched to ${match.name} (${match.role})")
            return true
        }
        val nextFails = pinFailCount.value + 1
        val nextLockoutUntil = PinLockoutPolicy.computeLockoutUntilMs(nextFails, nowMs)
        viewModelScope.launch { prefs.savePinLockoutState(nextFails, nextLockoutUntil) }
        return false
    }

    fun unlockIfNoPin() {
        if (ownerPinHash.value.isBlank() && staff.value.none { it.active && it.pinHash.isNotBlank() }) {
            _activeStaff.value = null
            _isLocked.value = false
        }
    }

    // ---------- ULTRA-FAST CART ----------
    fun addProductToCart(p: ProductEntity, qtyToAdd: Double = 1.0) {
        _cart.update { cur ->
            val idx = cur.lines.indexOfFirst { it.productId == p.id }
            val newQty = if (idx >= 0) Money.roundQty(cur.lines[idx].qty + qtyToAdd) else Money.roundQty(qtyToAdd)
            val useWs = (cur.wholesaleMode || (p.wholesaleMinQty > 0.0 && newQty >= p.wholesaleMinQty)) && p.wholesalePriceCents > 0L
            val price = when {
                useWs -> p.wholesalePriceCents
                p.specialPriceCents > 0L -> p.specialPriceCents
                else -> p.sellingPriceCents
            }
            val updated = if (idx >= 0) {
                cur.lines.mapIndexed { i, line ->
                    if (i == idx) line.copy(qty = newQty, unitPriceCents = price) else line
                }
            } else {
                cur.lines + CartLine(p.id, p.name, p.barcode, p.unit, newQty, p.purchasePriceCents, price, 0L)
            }
            cur.copy(lines = updated)
        }
    }

    /**
     * Atomically sets exact quantity, optional unit price, and per-item discount for a product in the POS cart.
     * Lets cashiers bill bulk quantities (e.g. 100 pcs) with per-item discounts in a single dialog without tapping 100 times.
     */
    fun setProductInCart(p: ProductEntity, qty: Double, unitPriceCents: Long? = null, discountCents: Long = 0L) {
        val cleanQty = Money.roundQty(qty)
        _cart.update { cur ->
            val idx = cur.lines.indexOfFirst { it.productId == p.id }
            if (cleanQty <= 0.0) {
                if (idx >= 0) cur.copy(lines = cur.lines.filterIndexed { i, _ -> i != idx }) else cur
            } else {
                val useWs = (cur.wholesaleMode || (p.wholesaleMinQty > 0.0 && cleanQty >= p.wholesaleMinQty)) && p.wholesalePriceCents > 0L
                val defaultPrice = when {
                    useWs -> p.wholesalePriceCents
                    p.specialPriceCents > 0L -> p.specialPriceCents
                    else -> p.sellingPriceCents
                }
                val finalPrice = (unitPriceCents ?: defaultPrice).coerceAtLeast(0L)
                val gross = Money.multiplyQtyCents(cleanQty, finalPrice)
                val safeDisc = discountCents.coerceIn(0L, gross)
                val updated = if (idx >= 0) {
                    cur.lines.mapIndexed { i, line ->
                        if (i == idx) line.copy(qty = cleanQty, unitPriceCents = finalPrice, discountCents = safeDisc)
                        else line
                    }
                } else {
                    cur.lines + CartLine(p.id, p.name, p.barcode, p.unit, cleanQty, p.purchasePriceCents, finalPrice, safeDisc)
                }
                cur.copy(lines = updated)
            }
        }
    }

    fun addManualItem(name: String, unitPriceCents: Long, qty: Double, unit: String = "pcs") {
        if (name.isBlank() || qty <= 0.0) return
        _cart.update { cur ->
            cur.copy(lines = cur.lines + CartLine("", name.trim(), "", unit, Money.roundQty(qty), 0L, unitPriceCents.coerceAtLeast(0L), 0L))
        }
    }

    fun handleBarcodeScan(code: String, showUnknownDialog: Boolean = true) {
        val clean = code.trim()
        if (clean.isEmpty()) return
        val shopId = activeShopId.value
        viewModelScope.launch {
            val found = repo.findProductByBarcode(shopId, clean)
            if (found != null) {
                addProductToCart(found, 1.0)
                val latestLine = _cart.value.lines.firstOrNull { it.productId == found.id }
                _lastScanFeedback.value = LastScanFeedback(
                    barcode = clean,
                    productId = found.id,
                    productName = found.name,
                    unitPriceCents = latestLine?.unitPriceCents ?: found.sellingPriceCents,
                    qtyInCart = latestLine?.qty ?: 1.0,
                    found = true,
                    timestampMs = System.currentTimeMillis()
                )
            } else {
                _lastScanFeedback.value = LastScanFeedback(
                    barcode = clean,
                    found = false,
                    timestampMs = System.currentTimeMillis()
                )
                if (showUnknownDialog) {
                    _unknownBarcode.value = clean
                }
            }
        }
    }

    fun clearLastScanFeedback() {
        _lastScanFeedback.value = null
    }

    fun updateCartQty(index: Int, newQty: Double) {
        val rounded = Money.roundQty(newQty)
        _cart.update { cur ->
            val lines = if (rounded <= 0.0) cur.lines.filterIndexed { i, _ -> i != index }
            else cur.lines.mapIndexed { i, l -> if (i == index) l.copy(qty = rounded) else l }
            cur.copy(lines = lines)
        }
    }

    fun updateCartLine(index: Int, qty: Double, unitPriceCents: Long, discountCents: Long) {
        val rounded = Money.roundQty(qty)
        _cart.update { cur ->
            val lines = if (rounded <= 0.0) cur.lines.filterIndexed { i, _ -> i != index }
            else cur.lines.mapIndexed { i, l ->
                if (i == index) l.copy(qty = rounded, unitPriceCents = unitPriceCents.coerceAtLeast(0L), discountCents = discountCents.coerceAtLeast(0L))
                else l
            }
            cur.copy(lines = lines)
        }
    }

    fun setCartCustomer(customer: CustomerEntity?) {
        _cart.update { cur ->
            if (customer != null && customer.discountPercent > 0.0 && cur.billDiscountRaw <= 0.0) {
                cur.copy(selectedCustomer = customer, billDiscountRaw = customer.discountPercent, billDiscountIsPercent = true)
            } else {
                cur.copy(selectedCustomer = customer)
            }
        }
    }

    fun toggleWholesale() {
        val currentLines = _cart.value.lines
        val next = !_cart.value.wholesaleMode
        val ids = currentLines.mapNotNull { it.productId.takeIf { id -> id.isNotBlank() } }.distinct()
        if (ids.isEmpty()) {
            _cart.update { it.copy(wholesaleMode = next) }
            return
        }
        viewModelScope.launch {
            val map = db.productDao().getByIds(ids).associateBy { it.id }
            _cart.update { cur ->
                val repriced = cur.lines.map { line ->
                    val p = map[line.productId]
                    if (p != null) {
                        val price = if (next && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                        line.copy(unitPriceCents = price)
                    } else line
                }
                cur.copy(wholesaleMode = next, lines = repriced)
            }
        }
    }

    fun setBillDiscount(raw: Double, isPercent: Boolean) {
        if (raw > 0.0 && !canApplyDiscount) {
            notify("Your role cannot apply discounts")
            return
        }
        val base = _cart.value.afterItemDiscountCents
        val pct = if (isPercent) raw else if (base > 0L) (Money.toCents(raw).toDouble() / base.toDouble()) * 100.0 else 0.0
        if (raw > 0.0 && activeRole.value != "OWNER" && pct > maxDiscountPct + 0.01) {
            notify("Discount capped at $maxDiscountPct% for your role")
            return
        }
        _cart.update { it.copy(billDiscountRaw = raw.coerceAtLeast(0.0), billDiscountIsPercent = isPercent) }
    }

    fun clearCart() { _cart.value = CartState() }

    fun holdCurrentBill(label: String) {
        val shop = activeShop.value ?: return
        val c = _cart.value
        if (c.lines.isEmpty()) return
        val arr = JSONArray().apply {
            c.lines.forEach { l ->
                put(JSONObject().apply {
                    put("productId", l.productId); put("name", l.name); put("barcode", l.barcode)
                    put("unit", l.unit); put("qty", l.qty); put("purchasePriceCents", l.purchasePriceCents)
                    put("unitPriceCents", l.unitPriceCents); put("discountCents", l.discountCents)
                })
            }
        }
        viewModelScope.launch {
            db.saleDao().insertHeldBill(
                HeldBillEntity(
                    id = "hld_${UUID.randomUUID().toString().take(12)}",
                    shopId = shop.id, label = label.ifBlank { "Held Bill" },
                    customerId = c.selectedCustomer?.id.orEmpty(),
                    customerName = c.selectedCustomer?.name.orEmpty(),
                    itemsJson = arr.toString(),
                    billDiscountCents = c.billDiscountCents,
                    estimatedTotalCents = c.grandTotalCents(shop)
                )
            )
            _cart.value = CartState()
            notify("Bill held")
        }
    }

    fun resumeHeldBill(bill: HeldBillEntity) {
        val list = mutableListOf<CartLine>()
        runCatching {
            val arr = JSONArray(bill.itemsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    CartLine(
                        o.optString("productId"), o.optString("name"), o.optString("barcode"),
                        o.optString("unit", "pcs"), o.optDouble("qty", 1.0),
                        o.optLong("purchasePriceCents"), o.optLong("unitPriceCents"), o.optLong("discountCents")
                    )
                )
            }
        }
        val cust = customers.value.firstOrNull { it.id == bill.customerId }
        _cart.value = CartState(
            lines = list, selectedCustomer = cust,
            billDiscountRaw = Money.fromCents(bill.billDiscountCents),
            billDiscountIsPercent = false, resumedHeldBillId = bill.id
        )
        notify("Resumed ${bill.label}")
    }

    fun deleteHeldBill(id: String) {
        viewModelScope.launch { db.saleDao().deleteHeldBill(id) }
    }

    fun completeSale(
        method: String,
        cashCents: Long,
        cardCents: Long,
        bankCents: Long,
        notes: String,
        shouldPrint: Boolean,
        onDone: (SaleEntity, List<SaleItemEntity>) -> Unit
    ) {
        val shop = activeShop.value ?: return
        val c = _cart.value
        if (c.lines.isEmpty()) return
        if (!checkoutGuard.compareAndSet(false, true)) return
        _isCheckingOut.value = true
        val branchName = branches.value.firstOrNull { it.id == shop.activeBranchId }?.name ?: "Main Branch"
        viewModelScope.launch {
            try {
                val (sale, items) = repo.completeSaleAtomic(
                    shop = shop, branchName = branchName, cashierName = activeCashierName.value,
                    customer = c.selectedCustomer, items = c.lines,
                    subtotalCents = c.subtotalCents, itemDiscountCents = c.itemDiscountCents,
                    billDiscountCents = c.billDiscountCents,
                    billDiscountPercent = if (c.billDiscountIsPercent) c.billDiscountRaw else 0.0,
                    taxCents = c.taxCents(shop), grandTotalCents = c.grandTotalCents(shop),
                    totalCostCents = c.totalCostCents, profitCents = c.profitCents(),
                    paymentMethod = method, cashPaidCents = cashCents, cardPaidCents = cardCents, bankPaidCents = bankCents,
                    notes = notes, exchangeRefInvoiceNumber = c.exchangeRefInvoice, heldBillIdToDelete = c.resumedHeldBillId
                )
                _cart.value = CartState()
                _lastScanFeedback.value = null
                _isCheckingOut.value = false
                checkoutGuard.set(false)
                notify("Saved ${sale.invoiceNumber}")
                onDone(sale, items)
                scheduleAutoSync()
                if (shouldPrint && shop.printerType != "NONE" && shop.printerAddress.isNotBlank()) {
                    // Run auto-print in a separate non-blocking coroutine so slow/offline printers never block the next sale!
                    viewModelScope.launch {
                        ThermalPrinter.printReceipt(app, shop, sale, items)
                            .onFailure { notify("Bill saved — Printer offline (tap Print on receipt)") }
                    }
                }
            } catch (e: Exception) {
                notify(e.localizedMessage ?: "Checkout failed")
            } finally {
                _isCheckingOut.value = false
                checkoutGuard.set(false)
            }
        }
    }

    // ---------- INVENTORY / PARTIES / OPS ----------
    fun saveProduct(p: ProductEntity) {
        viewModelScope.launch {
            repo.saveProduct(p.copy(shopId = activeShopId.value), actorName = activeCashierName.value)
            notify("Product saved")
            scheduleAutoSync()
        }
    }

    fun toggleProductFavorite(p: ProductEntity) {
        val next = !p.isFavorite
        viewModelScope.launch(Dispatchers.IO) {
            db.productDao().setFavorite(p.id, next, System.currentTimeMillis())
            notify(if (next) "★ Pinned ${p.name}" else "Unpinned ${p.name}")
            scheduleAutoSync()
        }
    }

    fun saveProductsBatch(list: List<ProductEntity>) {
        if (list.isEmpty()) return
        val shopId = activeShopId.value
        val actor = activeCashierName.value
        viewModelScope.launch {
            repo.saveProductsBatchAtomic(list.map { it.copy(shopId = shopId) }, actorName = actor)
            notify(if (list.size == 1) "Saved '${list.first().name}'" else "Saved ${list.size} products!")
            scheduleAutoSync()
        }
    }

    fun setBarcodeSearch(q: String) {
        _barcodeSearch.value = q
        _barcodeLimit.value = 80
    }

    fun setBarcodeCategory(cat: String) {
        _barcodeCategory.value = cat
        _barcodeLimit.value = 80
    }

    fun loadMoreBarcodeProducts() {
        _barcodeLimit.value = (_barcodeLimit.value + 80).coerceAtMost(5000)
    }

    fun generateMissingBarcodesForCategory(category: String) {
        val shopId = activeShopId.value
        viewModelScope.launch(Dispatchers.IO) {
            val all = db.productDao().getAllNow(shopId)
            val targets = all.filter {
                it.barcode.isBlank() && (category == "All" || it.category.equals(category, ignoreCase = true))
            }
            if (targets.isEmpty()) {
                notify("All items in $category already have barcodes ✓")
                return@launch
            }
            val now = System.currentTimeMillis()
            val updated = targets.mapIndexed { idx, p ->
                p.copy(
                    barcode = com.lankapos.app.core.BarcodeUtils.generateEan13(now + idx * 17L),
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.productDao().upsertAll(updated)
            notify("Generated EAN-13 barcodes for ${updated.size} items in $category!")
            scheduleAutoSync()
        }
    }

    fun deleteProduct(id: String) {
        viewModelScope.launch {
            db.productDao().softDelete(id, System.currentTimeMillis())
            notify("Product removed")
            scheduleAutoSync()
        }
    }

    fun adjustStock(p: ProductEntity, delta: Double, reason: String) {
        viewModelScope.launch {
            repo.adjustStockAtomic(p, delta, reason, activeCashierName.value)
            notify("Stock updated")
            scheduleAutoSync()
        }
    }

    fun importCsv(rawCsv: String) {
        viewModelScope.launch {
            val parsed = CsvCodec.parseProducts(rawCsv)
            if (parsed.rows.isEmpty()) {
                notify(parsed.errors.firstOrNull() ?: "No valid rows in CSV")
                return@launch
            }
            val n = repo.bulkImportCsv(activeShopId.value, parsed.rows, activeCashierName.value)
            notify("Imported $n products")
            scheduleAutoSync()
        }
    }

    fun importSpreadsheetBytes(bytes: ByteArray, fileName: String) {
        viewModelScope.launch {
            val parsed = com.lankapos.app.core.SpreadsheetCodec.parseProductsFromBytes(bytes, fileName)
            if (parsed.rows.isEmpty()) {
                notify(parsed.errors.firstOrNull() ?: "No valid products found in file")
                return@launch
            }
            val n = repo.bulkImportCsv(activeShopId.value, parsed.rows, activeCashierName.value)
            val skipTxt = if (parsed.skipped > 0) " (${parsed.skipped} skipped)" else ""
            notify("Imported $n products successfully!$skipTxt ✓")
            scheduleAutoSync()
        }
    }

    fun importJsonBackup(rawJson: String) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            ReceiptAndReportExporter.importJsonBackup(rawJson, db, shopId)
                .onSuccess { msg -> notify(msg); scheduleAutoSync() }
                .onFailure { notify(it.localizedMessage ?: "Restore failed") }
        }
    }

    fun saveCustomer(c: CustomerEntity) {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            db.partyDao().upsertCustomer(
                c.copy(
                    id = c.id.ifBlank { "cus_${UUID.randomUUID().toString().take(12)}" },
                    shopId = activeShopId.value, updatedAt = now, syncStatus = SyncStatus.PENDING
                )
            )
            notify("Customer saved")
            scheduleAutoSync()
        }
    }

    fun deleteCustomer(id: String) {
        viewModelScope.launch {
            db.partyDao().softDeleteCustomer(id, System.currentTimeMillis())
            notify("Customer removed")
            scheduleAutoSync()
        }
    }

    fun payCustomerDebt(c: CustomerEntity, cents: Long, method: String, notes: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.payCustomerDebtAtomic(shop, c, cents, method, notes, activeCashierName.value)
            notify("Payment recorded")
            scheduleAutoSync()
        }
    }

    fun saveSupplier(s: SupplierEntity) {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            db.partyDao().upsertSupplier(
                s.copy(id = s.id.ifBlank { "sup_${UUID.randomUUID().toString().take(12)}" }, shopId = activeShopId.value, updatedAt = now)
            )
            notify("Supplier saved")
        }
    }

    fun deleteSupplier(id: String) {
        viewModelScope.launch {
            db.partyDao().softDeleteSupplier(id, System.currentTimeMillis())
            notify("Supplier removed")
        }
    }

    fun paySupplierDebt(s: SupplierEntity, cents: Long, method: String, notes: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.paySupplierDebtAtomic(shop, s, cents, method, notes, activeCashierName.value)
            notify("Supplier payment recorded")
        }
    }

    fun createPurchase(
        supplier: SupplierEntity,
        items: List<Pair<ProductEntity, Pair<Double, Long>>>,
        paidCents: Long,
        receiveNow: Boolean,
        notes: String,
        purchaseDateMs: Long = System.currentTimeMillis()
    ) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.createPurchaseAtomic(shop, supplier, items, paidCents, receiveNow, notes, activeCashierName.value, purchaseDateMs)
            notify(if (receiveNow) "Stock received & purchase (${items.size} items) saved ✓" else "Purchase order (${items.size} items) created ✓")
            scheduleAutoSync()
        }
    }

    fun receivePo(po: PurchaseEntity) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.receivePurchaseOrderAtomic(shop, po, activeCashierName.value)
            notify("${po.purchaseNumber} received into stock ✓")
            scheduleAutoSync()
        }
    }

    fun payPurchaseOrder(po: PurchaseEntity, amountCents: Long, method: String, notes: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.payPurchaseOrderAtomic(shop, po, amountCents, method, notes, activeCashierName.value)
            notify("Payment recorded for ${po.purchaseNumber} ✓")
            scheduleAutoSync()
        }
    }

    fun returnOrCancelPurchase(po: PurchaseEntity, reason: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.returnOrCancelPurchaseAtomic(shop, po, reason, activeCashierName.value)
            notify(if (po.status == "CONFIRMED") "${po.purchaseNumber} returned & stock reversed" else "${po.purchaseNumber} cancelled")
            scheduleAutoSync()
        }
    }

    fun addExpense(category: String, desc: String, cents: Long, deductDrawer: Boolean) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.addExpenseAtomic(shop, category, desc, cents, deductDrawer, activeCashierName.value)
            notify("Expense recorded")
            scheduleAutoSync()
        }
    }

    fun deleteExpense(id: String) {
        viewModelScope.launch {
            db.expenseAndDrawerDao().deleteExpense(id)
            notify("Expense deleted")
        }
    }

    fun openDrawerSession(openingCents: Long) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            db.expenseAndDrawerDao().upsertSession(
                CashDrawerSessionEntity(
                    id = "shf_${UUID.randomUUID().toString().take(12)}",
                    shopId = shop.id, branchId = shop.activeBranchId,
                    cashierName = activeCashierName.value, status = "OPEN",
                    openingCashCents = openingCents.coerceAtLeast(0L)
                )
            )
            notify("Cash drawer opened")
        }
    }

    fun drawerCashMove(type: String, cents: Long, reason: String) {
        val shop = activeShop.value ?: return
        val session = openSession.value ?: return
        if (cents <= 0L) return
        viewModelScope.launch {
            val updated = if (type == "CASH_IN") session.copy(cashInCents = session.cashInCents + cents)
            else session.copy(cashOutCents = session.cashOutCents + cents)
            db.expenseAndDrawerDao().upsertSession(updated)
            db.expenseAndDrawerDao().insertEntry(
                CashDrawerEntryEntity("cde_${UUID.randomUUID().toString().take(12)}", shop.id, session.id, type, cents, reason, activeCashierName.value)
            )
            notify(if (type == "CASH_IN") "Cash added to drawer" else "Cash taken from drawer")
        }
    }

    fun closeDrawerSession(session: CashDrawerSessionEntity, countedCents: Long) {
        viewModelScope.launch {
            val expected = (session.openingCashCents + session.cashSalesCents + session.cashInCents - session.cashOutCents - session.refundCents).coerceAtLeast(0L)
            val variance = countedCents - expected
            db.expenseAndDrawerDao().upsertSession(
                session.copy(
                    status = "CLOSED", expectedCashCents = expected,
                    closingCashCents = countedCents, varianceCents = variance,
                    closedAt = System.currentTimeMillis()
                )
            )
            notify("Shift closed")
        }
    }

    fun returnOrExchange(sale: SaleEntity, qtyMap: Map<String, Double>, reason: String, isExchange: Boolean, onExchangeReady: () -> Unit = {}) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            val totalReturnedQty = qtyMap.values.filter { it > 0.0001 }.sum()
            val refund = repo.returnSaleItemsAtomic(shop, sale, qtyMap, reason, isExchange, activeCashierName.value)
            val qtyTxt = if (totalReturnedQty > 0.0001) " • Stock +${Money.formatQty(totalReturnedQty)} restored ✓" else ""
            if (isExchange && refund > 0L) {
                val cust = customers.value.firstOrNull { it.id == sale.customerId }
                _cart.value = CartState(selectedCustomer = cust, exchangeRefInvoice = sale.invoiceNumber, exchangeCreditCents = refund)
                notify("Exchange credit ${Money.format(refund, shop.currency)} ready in POS$qtyTxt")
                onExchangeReady()
            } else {
                notify("Refund ${Money.format(refund, shop.currency)} processed$qtyTxt")
            }
            scheduleAutoSync()
        }
    }

    fun cancelSale(sale: SaleEntity, reason: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            val restoredQty = repo.cancelSaleAtomic(shop, sale, reason, activeCashierName.value)
            val qtyTxt = if (restoredQty > 0.0001) " • Stock +${Money.formatQty(restoredQty)} restored ✓" else " & stock restored ✓"
            notify("${sale.invoiceNumber} cancelled$qtyTxt")
            scheduleAutoSync()
        }
    }

    fun saveBranch(name: String, address: String, phone: String, isDefault: Boolean, existingId: String = "") {
        viewModelScope.launch {
            db.branchDao().upsert(
                BranchEntity(
                    id = existingId.ifBlank { "br_${UUID.randomUUID().toString().take(10)}" },
                    shopId = activeShopId.value,
                    name = name.trim(),
                    address = address.trim(),
                    phone = phone.trim(),
                    isDefault = isDefault
                )
            )
            notify("Branch saved")
        }
    }

    fun deleteBranch(id: String) {
        viewModelScope.launch {
            db.branchDao().deleteNonDefault(id)
            notify("Branch removed")
        }
    }

    fun selectBranch(branchId: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch { db.shopDao().upsert(shop.copy(activeBranchId = branchId, updatedAt = System.currentTimeMillis())) }
    }

    fun transferStock(from: BranchEntity, to: BranchEntity, product: ProductEntity, qty: Double, notes: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.recordTransferAtomic(shop, from, to, product, qty, notes, activeCashierName.value)
            notify("Stock transferred")
        }
    }

    fun saveBatch(p: ProductEntity, batchNo: String, qty: Double, costCents: Long, mfg: Long?, exp: Long?) {
        viewModelScope.launch {
            db.batchDao().upsert(
                ProductBatchEntity("bat_${UUID.randomUUID().toString().take(10)}", activeShopId.value, p.branchId, p.id, p.name, batchNo.trim(), qty, costCents, mfg, exp)
            )
            notify("Batch saved")
        }
    }

    fun deleteBatch(id: String) {
        viewModelScope.launch {
            db.batchDao().deleteById(id)
            notify("Batch removed")
        }
    }

    fun saveStaff(member: StaffEntity, plainPin: String) {
        viewModelScope.launch {
            val hashed = if (plainPin.isNotBlank() && PinCrypto.isValidPinFormat(plainPin)) PinCrypto.hashPin(plainPin) else null
            db.staffDao().upsert(
                member.copy(
                    id = member.id.ifBlank { "stf_${UUID.randomUUID().toString().take(10)}" },
                    shopId = activeShopId.value,
                    pinHash = hashed?.hash ?: member.pinHash,
                    pinSalt = hashed?.salt ?: member.pinSalt,
                    updatedAt = System.currentTimeMillis()
                )
            )
            notify("Staff saved")
        }
    }

    fun deleteStaff(id: String) {
        viewModelScope.launch {
            db.staffDao().deleteById(id)
            if (_activeStaff.value?.id == id) _activeStaff.value = null
            notify("Staff removed")
        }
    }

    fun updateShop(updated: ShopEntity) {
        val currentUid = _currentUser.value?.uid.orEmpty()
        viewModelScope.launch {
            val saved = updated.copy(
                ownerUid = updated.ownerUid.ifBlank { currentUid },
                updatedAt = System.currentTimeMillis(),
                syncStatus = SyncStatus.PENDING
            )
            db.shopDao().upsert(saved)
            notify("Saved")
            scheduleAutoSync()
            _currentUser.value?.let { pushHeartbeatOnce(it, isOnline = isInForeground, shopOverride = saved) }
        }
    }

    fun createNewShop(name: String, type: String, phone: String) {
        val newId = "shop_${UUID.randomUUID().toString().take(10)}"
        val now = System.currentTimeMillis()
        val currentUid = _currentUser.value?.uid.orEmpty()
        val cleanType = type.trim().ifBlank { BusinessProfileCatalog.DEFAULT_PROFILE.displayName }
        val profile = BusinessProfileCatalog.resolve(cleanType)
        viewModelScope.launch {
            val createdShop = ShopEntity(
                id = newId,
                name = name.trim(),
                businessType = profile.displayName,
                phone = phone.trim(),
                invoicePrefix = profile.defaultInvoicePrefix,
                receiptFooter = profile.defaultReceiptFooter,
                ownerUid = currentUid,
                activeBranchId = "main_$newId",
                updatedAt = now
            )
            db.shopDao().upsert(createdShop)
            db.branchDao().upsert(BranchEntity("main_$newId", newId, "Main Branch", isDefault = true, updatedAt = now))
            prefs.setActiveShopId(newId)
            prefs.setLastActiveShopForUid(currentUid, newId)
            _cart.value = CartState()
            notify("${profile.iconEmoji} Created ${name.trim()} (${profile.displayName})")
            scheduleAutoSync()
            _currentUser.value?.let { pushHeartbeatOnce(it, isOnline = isInForeground, shopOverride = createdShop) }
        }
    }

    fun updateShopBusinessType(shop: ShopEntity, newBusinessType: String) {
        val currentUid = _currentUser.value?.uid.orEmpty()
        val cleanType = newBusinessType.trim().ifBlank { BusinessProfileCatalog.DEFAULT_PROFILE.displayName }
        val oldProfile = BusinessProfileCatalog.resolve(shop.businessType)
        val newProfile = BusinessProfileCatalog.resolve(cleanType)
        val updatedPrefix = if (shop.invoicePrefix == oldProfile.defaultInvoicePrefix || shop.invoicePrefix == "INV") {
            newProfile.defaultInvoicePrefix
        } else shop.invoicePrefix
        val updatedFooter = if (shop.receiptFooter == oldProfile.defaultReceiptFooter || shop.receiptFooter == "Thank you! Come again.") {
            newProfile.defaultReceiptFooter
        } else shop.receiptFooter
        viewModelScope.launch {
            val updatedShop = shop.copy(
                businessType = newProfile.displayName,
                invoicePrefix = updatedPrefix,
                receiptFooter = updatedFooter,
                ownerUid = shop.ownerUid.ifBlank { currentUid },
                updatedAt = System.currentTimeMillis(),
                syncStatus = SyncStatus.PENDING
            )
            db.shopDao().upsert(updatedShop)
            _cart.value = CartState()
            notify("${newProfile.iconEmoji} Customized for ${newProfile.displayName} ✓")
            scheduleAutoSync()
            _currentUser.value?.let { pushHeartbeatOnce(it, isOnline = isInForeground, shopOverride = updatedShop) }
        }
    }

    fun switchShop(shopId: String) {
        val currentUid = _currentUser.value?.uid.orEmpty()
        viewModelScope.launch {
            val switched = db.shopDao().getShop(shopId) ?: return@launch
            if (!AccountIsolation.canAccessShop(currentUid, switched.ownerUid)) return@launch
            prefs.setActiveShopId(shopId)
            prefs.setLastActiveShopForUid(currentUid, shopId)
            _cart.value = CartState()
            _currentUser.value?.let {
                pushHeartbeatOnce(it, isOnline = isInForeground, shopOverride = switched)
                if (switched.autoSyncEnabled) {
                    syncCloudNow(silent = true, shopIdOverride = shopId)
                }
            }
        }
    }

    fun deleteShop(shopId: String) {
        val currentUid = _currentUser.value?.uid.orEmpty()
        viewModelScope.launch {
            val target = db.shopDao().getShop(shopId) ?: return@launch
            if (!AccountIsolation.canAccessShop(currentUid, target.ownerUid)) {
                notify("Cannot delete another account's business profile")
                return@launch
            }
            val owned = db.shopDao().getShopsForOwner(currentUid)
            if (owned.size <= 1) {
                notify("You must keep at least 1 active business profile")
                return@launch
            }
            val replacement = owned.firstOrNull { it.id != shopId } ?: return@launch
            if (activeShopId.value == shopId) {
                prefs.setActiveShopId(replacement.id)
                prefs.setLastActiveShopForUid(currentUid, replacement.id)
                _cart.value = CartState()
            }
            db.shopDao().deleteShopAndAllLocalData(shopId)
            if (currentUid.isNotBlank()) {
                sync.deleteShopFromCloud(currentUid, shopId)
                val activeAfter = db.shopDao().getShop(activeShopId.value) ?: replacement
                _currentUser.value?.let {
                    pushHeartbeatOnce(it, isOnline = isInForeground, shopOverride = activeAfter)
                }
            }
            notify("Deleted '${target.name}' ✓")
        }
    }

    // ---------- TUITION / ACADEMY ACTIONS (CLASSES, STUDENTS, QR ATTENDANCE, MONTHLY FEES) ----------

    fun saveTuitionClass(cls: TuitionClassEntity) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val id = cls.id.ifBlank { "cls_${UUID.randomUUID().toString().take(10)}" }
            db.tuitionDao().upsertClass(
                cls.copy(
                    id = id,
                    shopId = sid,
                    name = cls.name.trim(),
                    subject = cls.subject.trim().ifBlank { "General" },
                    grade = cls.grade.trim().ifBlank { "All Grades" },
                    teacherName = cls.teacherName.trim(),
                    schedule = cls.schedule.trim(),
                    active = true,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            notify("Saved class: ${cls.name.trim()} ✓")
        }
    }

    fun archiveTuitionClass(classId: String) {
        viewModelScope.launch {
            db.tuitionDao().archiveClass(classId, System.currentTimeMillis())
            notify("Class removed")
        }
    }

    fun saveTuitionStudent(student: TuitionStudentEntity) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val id = student.id.ifBlank { "stu_${UUID.randomUUID().toString().take(10)}" }
            val code = student.studentCode.trim().ifBlank {
                val count = db.tuitionDao().countAllStudents(sid)
                "ST${1001 + count}"
            }
            db.tuitionDao().upsertStudent(
                student.copy(
                    id = id,
                    shopId = sid,
                    studentCode = code,
                    name = student.name.trim(),
                    grade = student.grade.trim(),
                    phone = student.phone.trim(),
                    parentName = student.parentName.trim(),
                    parentPhone = student.parentPhone.trim(),
                    schoolName = student.schoolName.trim(),
                    feeConcessionPercent = student.feeConcessionPercent.coerceIn(0.0, 100.0),
                    notes = student.notes.trim(),
                    active = true,
                    createdAt = if (student.createdAt > 0L) student.createdAt else now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            notify("Saved ${student.name.trim()} ($code) ✓")
        }
    }

    fun saveTuitionStudentsBatch(students: List<TuitionStudentEntity>) {
        val valid = students.filter { it.name.isNotBlank() }
        if (valid.isEmpty()) return
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            var nextNum = 1001 + db.tuitionDao().countAllStudents(sid)
            val usedCodes = tuitionStudents.value.map { it.studentCode.uppercase() }.toMutableSet()
            val prepared = valid.map { st ->
                val rawCode = st.studentCode.trim()
                val finalCode = if (rawCode.isNotBlank()) {
                    usedCodes.add(rawCode.uppercase())
                    rawCode
                } else {
                    var candidate = "ST$nextNum"
                    while (candidate.uppercase() in usedCodes) {
                        nextNum++
                        candidate = "ST$nextNum"
                    }
                    nextNum++
                    usedCodes.add(candidate.uppercase())
                    candidate
                }
                st.copy(
                    id = st.id.ifBlank { "stu_${UUID.randomUUID().toString().take(10)}" },
                    shopId = sid,
                    studentCode = finalCode,
                    name = st.name.trim(),
                    grade = st.grade.trim(),
                    phone = st.phone.trim(),
                    parentName = st.parentName.trim(),
                    parentPhone = st.parentPhone.trim(),
                    schoolName = st.schoolName.trim(),
                    feeConcessionPercent = st.feeConcessionPercent.coerceIn(0.0, 100.0),
                    notes = st.notes.trim(),
                    active = true,
                    createdAt = if (st.createdAt > 0L) st.createdAt else now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.tuitionDao().upsertStudentsBatch(prepared)
            notify(
                if (prepared.size == 1) "Saved ${prepared.first().name} (${prepared.first().studentCode}) ✓"
                else "Saved ${prepared.size} students ✓"
            )
        }
    }

    fun importTuitionStudentsSpreadsheet(bytes: ByteArray, fileName: String, fallbackClassId: String = "") {
        val sid = activeShopId.value
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.lankapos.app.core.SpreadsheetCodec.parseStudentsFromBytes(bytes, fileName)
            }
            if (result.errors.isNotEmpty() && result.rows.isEmpty()) {
                notify(result.errors.first())
                return@launch
            }
            if (result.rows.isEmpty()) {
                notify("No student rows found in file")
                return@launch
            }

            val now = System.currentTimeMillis()
            val classByLowerName = tuitionClasses.value.associateBy { it.name.trim().lowercase() }.toMutableMap()
            var createdClasses = 0

            suspend fun resolveClassId(className: String, gradeHint: String): String {
                val key = className.trim().lowercase()
                classByLowerName[key]?.let { return it.id }
                val newId = "cls_${UUID.randomUUID().toString().take(10)}"
                val created = TuitionClassEntity(
                    id = newId,
                    shopId = sid,
                    name = className.trim(),
                    subject = className.trim(),
                    grade = gradeHint.ifBlank { "All Grades" },
                    monthlyFeeCents = 0L,
                    active = true,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
                db.tuitionDao().upsertClass(created)
                classByLowerName[key] = created
                createdClasses++
                return newId
            }

            var nextNum = 1001 + db.tuitionDao().countAllStudents(sid)
            val existingByCode = tuitionStudents.value.associateBy { it.studentCode.trim().uppercase() }.toMutableMap()
            val entities = mutableListOf<TuitionStudentEntity>()

            for (row in result.rows) {
                val classIds = mutableListOf<String>()
                row.classNames.forEach { cname ->
                    classIds += resolveClassId(cname, row.grade)
                }
                if (classIds.isEmpty() && fallbackClassId.isNotBlank()) {
                    classIds += fallbackClassId
                } else if (classIds.isEmpty() && tuitionClasses.value.size == 1) {
                    classIds += tuitionClasses.value.first().id
                }

                val existing = row.studentCode.trim().takeIf { it.isNotBlank() }?.let { existingByCode[it.uppercase()] }
                val finalCode = when {
                    row.studentCode.isNotBlank() -> row.studentCode.trim()
                    existing != null -> existing.studentCode
                    else -> {
                        var candidate = "ST$nextNum"
                        while (candidate.uppercase() in existingByCode) {
                            nextNum++
                            candidate = "ST$nextNum"
                        }
                        nextNum++
                        candidate
                    }
                }
                val mergedClasses = TuitionHelpers.formatEnrolledClassIds(
                    TuitionHelpers.parseEnrolledClassIds(existing?.enrolledClassIds.orEmpty()) + classIds
                )
                val ent = TuitionStudentEntity(
                    id = existing?.id ?: "stu_${UUID.randomUUID().toString().take(10)}",
                    shopId = sid,
                    studentCode = finalCode,
                    name = row.name,
                    grade = row.grade.ifBlank { existing?.grade.orEmpty() },
                    phone = row.phone.ifBlank { existing?.phone.orEmpty() },
                    parentName = row.parentName.ifBlank { existing?.parentName.orEmpty() },
                    parentPhone = row.parentPhone.ifBlank { existing?.parentPhone.orEmpty() },
                    schoolName = row.schoolName.ifBlank { existing?.schoolName.orEmpty() },
                    enrolledClassIds = mergedClasses,
                    feeConcessionPercent = row.feeConcessionPercent,
                    notes = row.notes.ifBlank { existing?.notes.orEmpty() },
                    active = true,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
                existingByCode[finalCode.uppercase()] = ent
                entities += ent
            }
            db.tuitionDao().upsertStudentsBatch(entities)
            val clsNote = if (createdClasses > 0) " (+$createdClasses new classes)" else ""
            notify("Imported ${entities.size} students$clsNote ✓")
        }
    }

    fun archiveTuitionStudent(studentId: String) {
        viewModelScope.launch {
            db.tuitionDao().archiveStudent(studentId, System.currentTimeMillis())
            notify("Student removed")
        }
    }

    // ==================== COMPANY ATTENDANCE WORKSPACE ACTIONS ====================

    fun seedDefaultCompanyDepartments() {
        val sid = activeShopId.value
        val profile = businessProfile.value
        val defaults = profile.defaultCategories.take(5)
        if (defaults.isEmpty()) return
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val existingNames = tuitionClasses.value.map { it.name.trim().lowercase() }.toSet()
            var added = 0
            defaults.forEach { deptName ->
                if (deptName.trim().lowercase() !in existingNames) {
                    db.tuitionDao().upsertClass(
                        TuitionClassEntity(
                            id = "dept_${UUID.randomUUID().toString().take(10)}",
                            shopId = sid,
                            name = deptName.trim(),
                            subject = profile.terminology.itemSingular,
                            grade = "Active",
                            schedule = BusinessProfileCatalog.COMPANY_SHIFTS.first(),
                            monthlyFeeCents = 0L,
                            active = true,
                            updatedAt = now,
                            syncStatus = SyncStatus.PENDING
                        )
                    )
                    added++
                }
            }
            if (added > 0) notify("Added $added ${profile.terminology.itemPlural} ✓")
            else notify("${profile.terminology.itemPlural} already exist")
        }
    }

    fun saveCompanyDepartment(dept: TuitionClassEntity) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val label = businessProfile.value.terminology.itemSingular
        viewModelScope.launch {
            db.tuitionDao().upsertClass(
                dept.copy(
                    id = dept.id.ifBlank { "dept_${UUID.randomUUID().toString().take(10)}" },
                    shopId = sid,
                    name = dept.name.trim(),
                    subject = label,
                    grade = "Active",
                    teacherName = dept.teacherName.trim(),
                    schedule = dept.schedule.trim(),
                    monthlyFeeCents = 0L,
                    active = true,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            notify("Saved $label: ${dept.name.trim()} ✓")
        }
    }

    fun archiveCompanyDepartment(deptId: String) {
        val label = businessProfile.value.terminology.itemSingular
        viewModelScope.launch {
            db.tuitionDao().archiveClass(deptId, System.currentTimeMillis())
            notify("$label removed")
        }
    }

    fun saveCompanyEmployee(employee: TuitionStudentEntity) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            val id = employee.id.ifBlank { "emp_${UUID.randomUUID().toString().take(10)}" }
            val code = employee.studentCode.trim().uppercase().ifBlank {
                val count = db.tuitionDao().countAllStudents(sid)
                "EMP${1001 + count}"
            }
            db.tuitionDao().upsertStudent(
                employee.copy(
                    id = id,
                    shopId = sid,
                    studentCode = code,
                    name = employee.name.trim(),
                    grade = employee.grade.trim(),
                    phone = employee.phone.trim(),
                    parentName = employee.parentName.trim(),
                    parentPhone = employee.parentPhone.trim(),
                    schoolName = employee.schoolName.trim(),
                    feeConcessionPercent = 0.0,
                    notes = employee.notes.trim(),
                    active = true,
                    createdAt = if (employee.createdAt > 0L) employee.createdAt else now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            notify("Saved ${employee.name.trim()} ($code) ✓")
        }
    }

    fun saveCompanyEmployeesBatch(employees: List<TuitionStudentEntity>) {
        val valid = employees.filter { it.name.isNotBlank() }
        if (valid.isEmpty()) return
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val partyPlural = businessProfile.value.terminology.partyPlural.lowercase()
        viewModelScope.launch {
            var nextNum = 1001 + db.tuitionDao().countAllStudents(sid)
            val usedCodes = tuitionStudents.value.map { it.studentCode.uppercase() }.toMutableSet()
            val prepared = valid.map { emp ->
                val rawCode = emp.studentCode.trim().uppercase()
                val finalCode = if (rawCode.isNotBlank()) {
                    usedCodes.add(rawCode)
                    rawCode
                } else {
                    var candidate = "EMP$nextNum"
                    while (candidate in usedCodes) {
                        nextNum++
                        candidate = "EMP$nextNum"
                    }
                    nextNum++
                    usedCodes.add(candidate)
                    candidate
                }
                emp.copy(
                    id = emp.id.ifBlank { "emp_${UUID.randomUUID().toString().take(10)}" },
                    shopId = sid,
                    studentCode = finalCode,
                    name = emp.name.trim(),
                    grade = emp.grade.trim(),
                    phone = emp.phone.trim(),
                    parentName = emp.parentName.trim(),
                    parentPhone = emp.parentPhone.trim(),
                    schoolName = emp.schoolName.trim(),
                    feeConcessionPercent = 0.0,
                    notes = emp.notes.trim(),
                    active = true,
                    createdAt = if (emp.createdAt > 0L) emp.createdAt else now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.tuitionDao().upsertStudentsBatch(prepared)
            notify(
                if (prepared.size == 1) "Saved ${prepared.first().name} (${prepared.first().studentCode}) ✓"
                else "Saved ${prepared.size} $partyPlural ✓"
            )
        }
    }

    fun importCompanyEmployeesSpreadsheet(bytes: ByteArray, fileName: String, fallbackDeptId: String = "") {
        val sid = activeShopId.value
        val terms = businessProfile.value.terminology
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                com.lankapos.app.core.SpreadsheetCodec.parseStudentsFromBytes(bytes, fileName)
            }
            if (result.errors.isNotEmpty() && result.rows.isEmpty()) {
                notify(result.errors.first())
                return@launch
            }
            if (result.rows.isEmpty()) {
                notify("No ${terms.partySingular.lowercase()} rows found in file")
                return@launch
            }

            val now = System.currentTimeMillis()
            val deptByLowerName = tuitionClasses.value.associateBy { it.name.trim().lowercase() }.toMutableMap()
            var createdDepts = 0

            suspend fun resolveDeptId(deptName: String): String {
                val key = deptName.trim().lowercase()
                deptByLowerName[key]?.let { return it.id }
                val newId = "dept_${UUID.randomUUID().toString().take(10)}"
                val created = TuitionClassEntity(
                    id = newId,
                    shopId = sid,
                    name = deptName.trim(),
                    subject = terms.itemSingular,
                    grade = "Active",
                    schedule = BusinessProfileCatalog.COMPANY_SHIFTS.first(),
                    monthlyFeeCents = 0L,
                    active = true,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
                db.tuitionDao().upsertClass(created)
                deptByLowerName[key] = created
                createdDepts++
                return newId
            }

            var nextNum = 1001 + db.tuitionDao().countAllStudents(sid)
            val existingByCode = tuitionStudents.value.associateBy { it.studentCode.trim().uppercase() }.toMutableMap()
            val entities = mutableListOf<TuitionStudentEntity>()

            for (row in result.rows) {
                val deptIds = mutableListOf<String>()
                row.classNames.forEach { dname -> deptIds += resolveDeptId(dname) }
                if (deptIds.isEmpty() && fallbackDeptId.isNotBlank()) {
                    deptIds += fallbackDeptId
                } else if (deptIds.isEmpty() && tuitionClasses.value.size == 1) {
                    deptIds += tuitionClasses.value.first().id
                }

                val existing = row.studentCode.trim().takeIf { it.isNotBlank() }?.let { existingByCode[it.uppercase()] }
                val finalCode = when {
                    row.studentCode.isNotBlank() -> row.studentCode.trim().uppercase()
                    existing != null -> existing.studentCode
                    else -> {
                        var candidate = "EMP$nextNum"
                        while (candidate in existingByCode) {
                            nextNum++
                            candidate = "EMP$nextNum"
                        }
                        nextNum++
                        candidate
                    }
                }
                val mergedDepts = TuitionHelpers.formatEnrolledClassIds(
                    TuitionHelpers.parseEnrolledClassIds(existing?.enrolledClassIds.orEmpty()) + deptIds
                )
                val ent = TuitionStudentEntity(
                    id = existing?.id ?: "emp_${UUID.randomUUID().toString().take(10)}",
                    shopId = sid,
                    studentCode = finalCode,
                    name = row.name,
                    grade = row.grade.ifBlank { existing?.grade.orEmpty() },
                    phone = row.phone.ifBlank { existing?.phone.orEmpty() },
                    parentName = row.parentName.ifBlank { existing?.parentName.orEmpty() },
                    parentPhone = row.parentPhone.ifBlank { existing?.parentPhone.orEmpty() },
                    schoolName = row.schoolName.ifBlank { existing?.schoolName.orEmpty() },
                    enrolledClassIds = mergedDepts,
                    feeConcessionPercent = 0.0,
                    notes = row.notes.ifBlank { existing?.notes.orEmpty() },
                    active = true,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
                existingByCode[finalCode] = ent
                entities += ent
            }
            db.tuitionDao().upsertStudentsBatch(entities)
            val dNote = if (createdDepts > 0) " (+$createdDepts new ${terms.itemPlural.lowercase()})" else ""
            notify("Imported ${entities.size} ${terms.partyPlural.lowercase()}$dNote ✓")
        }
    }

    fun archiveCompanyEmployee(employeeId: String) {
        val label = businessProfile.value.terminology.partySingular
        viewModelScope.launch {
            db.tuitionDao().archiveStudent(employeeId, System.currentTimeMillis())
            notify("$label removed")
        }
    }

    fun addCustomShift(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            prefs.addCustomShift(clean)
            notify("Saved shift: $clean ✓")
        }
    }

    fun removeCustomShift(value: String) {
        viewModelScope.launch {
            prefs.removeCustomShift(value)
            notify("Removed custom shift")
        }
    }

    fun addCustomDepartment(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            prefs.addCustomDepartment(clean)
            notify("Saved department option: $clean ✓")
        }
    }

    fun removeCustomDepartment(value: String) {
        viewModelScope.launch {
            prefs.removeCustomDepartment(value)
            notify("Removed custom department")
        }
    }

    fun addCustomDesignation(value: String) {
        val clean = value.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            prefs.addCustomDesignation(clean)
            notify("Saved designation: $clean ✓")
        }
    }

    fun removeCustomDesignation(value: String) {
        viewModelScope.launch {
            prefs.removeCustomDesignation(value)
            notify("Removed custom designation")
        }
    }

    fun enrollEmployeeFaceId(employee: TuitionStudentEntity, descriptors: List<FloatArray>) {
        if (descriptors.isEmpty()) return
        val sid = activeShopId.value
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                FaceIdProfileStore.saveProfile(
                    baseDir = app.filesDir,
                    shopId = sid,
                    profile = FaceProfileRecord(
                        employeeId = employee.id,
                        empCode = employee.studentCode,
                        employeeName = employee.name,
                        descriptors = descriptors
                    )
                )
            }
            _faceProfiles.value = updated
            notify("Face ID enrolled for ${employee.name} ✓")
        }
    }

    fun removeEmployeeFaceId(employeeId: String) {
        val sid = activeShopId.value
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                FaceIdProfileStore.deleteProfile(app.filesDir, sid, employeeId)
            }
            _faceProfiles.value = updated
            notify("Face ID removed")
        }
    }

    fun printEmployeeQrCardsThermal(
        employees: List<TuitionStudentEntity>,
        departments: List<TuitionClassEntity>
    ) {
        val shop = activeShop.value ?: return
        if (employees.isEmpty()) {
            notify("Select at least 1 employee to print QR")
            return
        }
        viewModelScope.launch {
            ThermalPrinter.printEmployeeQrCards(app, shop, employees, departments)
                .onSuccess { count -> notify("Printed $count Employee QR card(s) ✓") }
                .onFailure { err -> notify(err.localizedMessage ?: "Connect a thermal printer or use A4 PDF Print") }
        }
    }

    fun markCompanyAttendance(
        dept: TuitionClassEntity?,
        employee: TuitionStudentEntity,
        dateKey: String,
        status: String,
        meta: CompanyAttendanceMeta
    ) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val detId = CompanyAttendanceHelpers.attendanceRecordId(sid, employee.id, dateKey, meta.shiftNo)
        viewModelScope.launch {
            db.tuitionDao().upsertAttendance(
                TuitionAttendanceEntity(
                    id = detId,
                    shopId = sid,
                    classId = dept?.id ?: "general",
                    className = dept?.name ?: "General",
                    studentId = employee.id,
                    studentCode = employee.studentCode,
                    studentName = employee.name,
                    dateKey = dateKey,
                    status = status,
                    markedAt = now,
                    note = CompanyAttendanceHelpers.encodeMeta(meta),
                    syncStatus = SyncStatus.PENDING
                )
            )
        }
    }

    fun saveAttendanceAutoRules(rules: AttendanceAutoRules) {
        viewModelScope.launch {
            prefs.saveAttendanceAutoRules(rules)
            notify("Attendance auto-calculation rules saved ✓")
        }
    }

    /**
     * Marks attendance via QR scan or Face ID with strict cooldown duplicate prevention AND full
     * automatic shift detection + Present / Late / Half-Day + Worked Hours + OT calculation!
     */
    fun markAttendanceByQrOrFace(
        rawCodeOrEmployeeId: String,
        sourceTag: String,
        dateKey: String,
        shiftLabel: String,
        onFeedback: (String, Boolean) -> Unit
    ) {
        val cleanKey = CompanyAttendanceHelpers.parseEmployeeQrPayload(rawCodeOrEmployeeId)
        val emp = tuitionStudents.value.firstOrNull {
            it.id.equals(rawCodeOrEmployeeId.trim(), ignoreCase = true) ||
                it.studentCode.trim().equals(cleanKey, ignoreCase = true) ||
                it.studentCode.trim().equals(rawCodeOrEmployeeId.trim(), ignoreCase = true)
        }
        if (emp == null) {
            onFeedback("Employee not found ($cleanKey)", true)
            return
        }

        val now = System.currentTimeMillis()
        val cd = faceIdCooldownGuard.canMark(emp.id, now)
        if (!cd.allowed) {
            onFeedback("${emp.name}: ${cd.reason}", true)
            return
        }

        val feedbackMsg = executeAutoAttendancePunch(
            emp = emp,
            sourceTag = sourceTag,
            dateKey = dateKey,
            explicitShiftHint = shiftLabel,
            nowMillis = now
        )
        faceIdCooldownGuard.recordMarked(emp.id, now)
        onFeedback(feedbackMsg, false)
    }

    /**
     * 1-tap Auto Punch In / Out directly from the Daily Roll-Call list (auto-detects active shift,
     * marks Present / Late / Half-Day, and calculates Worked Hours + OT on Check-Out).
     */
    fun autoPunchEmployee(
        emp: TuitionStudentEntity,
        dateKey: String,
        explicitShiftHint: String = ""
    ) {
        val msg = executeAutoAttendancePunch(
            emp = emp,
            sourceTag = "Auto",
            dateKey = dateKey,
            explicitShiftHint = explicitShiftHint,
            nowMillis = System.currentTimeMillis()
        )
        notify(msg)
    }

    /**
     * Auto-calculates Check-Out for an existing open shift record (Worked Hours, Early-Out, Half-Day & OT).
     */
    fun autoCheckoutAttendanceRecord(
        emp: TuitionStudentEntity,
        rec: TuitionAttendanceEntity
    ) {
        val now = System.currentTimeMillis()
        val nowClock = CompanyAttendanceHelpers.formatClockHHmm(now)
        val meta = CompanyAttendanceHelpers.parseMeta(rec.note)
        val deptMap = tuitionClasses.value.associateBy { it.id }
        val existingDept = deptMap[rec.classId]
        val candidates = AttendanceAutoCalculator.buildCandidateShifts(
            departments = tuitionClasses.value,
            customShifts = customShifts.value,
            preferredDeptIds = TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
        )
        val explicitShift = AttendanceAutoCalculator.parseShiftSchedule(
            schedule = meta.shiftLabel.ifBlank { existingDept?.schedule },
            deptId = existingDept?.id ?: rec.classId,
            shiftName = existingDept?.name.orEmpty()
        )
        val eval = AttendanceAutoCalculator.evaluate(
            checkInHHmm = meta.checkIn.ifBlank { nowClock },
            checkOutHHmm = nowClock,
            explicitShift = explicitShift,
            candidateShifts = candidates,
            rules = attendanceAutoRules.value
        )
        val resolvedDept = eval.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] } ?: existingDept
        val resolvedShiftLabel = eval.matchedShift?.displayLabel?.takeIf { it.isNotBlank() } ?: meta.shiftLabel
        val updatedMeta = meta.copy(
            checkOut = nowClock,
            shiftLabel = resolvedShiftLabel,
            lateMinutes = eval.lateMinutes,
            workedMinutes = eval.workedMinutes,
            earlyOutMinutes = eval.earlyOutMinutes,
            otHours = eval.otHours,
            autoCalculated = true
        )
        markCompanyAttendance(resolvedDept, emp, rec.dateKey, eval.status, updatedMeta)
        val statusText = CompanyAttendanceHelpers.statusShortLabel(eval.status)
        notify("${emp.name} — Out $nowClock • $statusText (${eval.summaryReason})")
    }

    private fun executeAutoAttendancePunch(
        emp: TuitionStudentEntity,
        sourceTag: String,
        dateKey: String,
        explicitShiftHint: String,
        nowMillis: Long
    ): String {
        val deptMap = tuitionClasses.value.associateBy { it.id }
        val preferredDeptIds = TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
        val candidates = AttendanceAutoCalculator.buildCandidateShifts(
            departments = tuitionClasses.value,
            customShifts = customShifts.value,
            preferredDeptIds = preferredDeptIds
        )
        val rules = attendanceAutoRules.value
        val nowClock = CompanyAttendanceHelpers.formatClockHHmm(nowMillis)
        val todayRecs = tuitionAttendance.value
            .filter { it.studentId == emp.id && it.dateKey == dateKey }
            .sortedBy { CompanyAttendanceHelpers.parseMeta(it.note).shiftNo }

        val lastRec = todayRecs.lastOrNull()
        val lastMeta = lastRec?.let { CompanyAttendanceHelpers.parseMeta(it.note) }

        // If employee has an open shift today without Check-Out -> auto Check-Out & compute Worked Hours / OT / Half-Day
        if (lastRec != null && lastMeta != null && lastMeta.checkOut.isBlank() &&
            (lastRec.status == CompanyAttendanceHelpers.STATUS_PRESENT ||
                lastRec.status == CompanyAttendanceHelpers.STATUS_LATE ||
                lastRec.status == CompanyAttendanceHelpers.STATUS_HALF_DAY)
        ) {
            val existingDept = deptMap[lastRec.classId]
            val explicitShift = AttendanceAutoCalculator.parseShiftSchedule(
                schedule = lastMeta.shiftLabel.ifBlank { existingDept?.schedule },
                deptId = existingDept?.id ?: lastRec.classId,
                shiftName = existingDept?.name.orEmpty()
            )
            val eval = AttendanceAutoCalculator.evaluate(
                checkInHHmm = lastMeta.checkIn.ifBlank { nowClock },
                checkOutHHmm = nowClock,
                explicitShift = explicitShift,
                candidateShifts = candidates,
                rules = rules
            )
            val resolvedDept = eval.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] } ?: existingDept
            val resolvedShiftLabel = eval.matchedShift?.displayLabel?.takeIf { it.isNotBlank() } ?: lastMeta.shiftLabel
            val outMeta = lastMeta.copy(
                checkOut = nowClock,
                shiftLabel = resolvedShiftLabel,
                lateMinutes = eval.lateMinutes,
                workedMinutes = eval.workedMinutes,
                earlyOutMinutes = eval.earlyOutMinutes,
                otHours = eval.otHours,
                autoCalculated = true
            )
            markCompanyAttendance(resolvedDept, emp, dateKey, eval.status, outMeta)
            val statusTxt = CompanyAttendanceHelpers.statusShortLabel(eval.status)
            return "${emp.name} — Out $nowClock • $statusTxt (${eval.summaryReason})"
        }

        // New Check-In (Shift 1 or next Shift #2/#3...) -> auto-detect shift & compute Present / Late / Half-Day!
        val nextShiftNo = if (lastRec == null) 1 else ((lastMeta?.shiftNo ?: 1) + 1).coerceAtMost(9)
        val explicitShift = explicitShiftHint.takeIf { it.isNotBlank() }?.let { hint ->
            val matchedDept = tuitionClasses.value.firstOrNull {
                it.schedule.equals(hint, ignoreCase = true) || it.name.equals(hint, ignoreCase = true)
            }
            AttendanceAutoCalculator.parseShiftSchedule(
                schedule = matchedDept?.schedule ?: hint,
                deptId = matchedDept?.id.orEmpty(),
                shiftName = matchedDept?.name.orEmpty()
            )
        }
        val eval = AttendanceAutoCalculator.evaluate(
            checkInHHmm = nowClock,
            checkOutHHmm = "",
            explicitShift = explicitShift,
            candidateShifts = candidates,
            rules = rules
        )
        val resolvedDept = eval.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] }
            ?: preferredDeptIds.firstOrNull()?.let { deptMap[it] }
        val resolvedShiftLabel = eval.matchedShift?.displayLabel?.takeIf { it.isNotBlank() }
            ?: resolvedDept?.let { d -> if (d.schedule.isNotBlank()) "${d.name} (${d.schedule})" else d.name }
            ?: explicitShiftHint

        val inMeta = CompanyAttendanceMeta(
            checkIn = nowClock,
            shiftNo = nextShiftNo,
            shiftLabel = resolvedShiftLabel,
            remark = sourceTag,
            lateMinutes = eval.lateMinutes,
            workedMinutes = 0,
            earlyOutMinutes = 0,
            otHours = 0.0,
            autoCalculated = true
        )
        markCompanyAttendance(resolvedDept, emp, dateKey, eval.status, inMeta)
        val statusTxt = CompanyAttendanceHelpers.statusShortLabel(eval.status)
        val shiftTag = resolvedShiftLabel.ifBlank { "Shift #$nextShiftNo" }
        return "${emp.name} — $statusTxt • $shiftTag ($nowClock • ${eval.summaryReason})"
    }

    fun importCompanyAttendanceSpreadsheet(bytes: ByteArray, fileName: String) {
        val sid = activeShopId.value
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                com.lankapos.app.core.SpreadsheetCodec.parseCompanyAttendanceFromBytes(bytes, fileName)
            }
            if (parsed.errors.isNotEmpty() && parsed.rows.isEmpty()) {
                notify(parsed.errors.first())
                return@launch
            }
            if (parsed.rows.isEmpty()) {
                notify("No valid attendance rows found in file")
                return@launch
            }
            val now = System.currentTimeMillis()
            val empByCode = tuitionStudents.value.associateBy { it.studentCode.trim().uppercase() }
            val empByName = tuitionStudents.value.associateBy { it.name.trim().lowercase() }
            val deptById = tuitionClasses.value.associateBy { it.id }
            val deptByName = tuitionClasses.value.associateBy { it.name.trim().lowercase() }

            val entities = mutableListOf<TuitionAttendanceEntity>()
            var unmatched = 0

            for (row in parsed.rows) {
                val emp = row.empCode.takeIf { it.isNotBlank() }?.let { empByCode[it.uppercase()] }
                    ?: row.empName.takeIf { it.isNotBlank() }?.let { empByName[it.lowercase()] }
                if (emp == null) {
                    unmatched++
                    continue
                }
                val dept = row.department.takeIf { it.isNotBlank() }?.let { deptByName[it.lowercase()] }
                    ?: TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds).firstOrNull()?.let { deptById[it] }
                val meta = CompanyAttendanceMeta(
                    checkIn = row.checkIn,
                    checkOut = row.checkOut,
                    otHours = row.otHours,
                    remark = row.remark,
                    shiftNo = row.shiftNo,
                    shiftLabel = row.shiftLabel.ifBlank { dept?.schedule.orEmpty() }
                )
                entities += TuitionAttendanceEntity(
                    id = CompanyAttendanceHelpers.attendanceRecordId(sid, emp.id, row.dateKey, row.shiftNo),
                    shopId = sid,
                    classId = dept?.id ?: "general",
                    className = dept?.name ?: row.department.ifBlank { "General" },
                    studentId = emp.id,
                    studentCode = emp.studentCode,
                    studentName = emp.name,
                    dateKey = row.dateKey,
                    status = row.status,
                    markedAt = now,
                    note = CompanyAttendanceHelpers.encodeMeta(meta),
                    syncStatus = SyncStatus.PENDING
                )
            }
            if (entities.isEmpty()) {
                notify("No matching employees found — download the Pre-Filled Attendance Template first")
                return@launch
            }
            db.tuitionDao().upsertAttendanceBatch(entities)
            val skipNote = if (unmatched > 0) " ($unmatched unmatched skipped)" else ""
            notify("Imported ${entities.size} attendance records$skipNote ✓")
        }
    }

    fun bulkMarkCompanyAttendance(
        dept: TuitionClassEntity?,
        employees: List<TuitionStudentEntity>,
        alreadyMarkedIds: Set<String>,
        dateKey: String,
        status: String
    ) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val pending = employees.filter { it.id !in alreadyMarkedIds }
        if (pending.isEmpty()) {
            notify("Everyone is already marked ✓")
            return
        }
        val deptMap = tuitionClasses.value.associateBy { it.id }
        val rules = attendanceAutoRules.value
        val isWorkingStatus = status == CompanyAttendanceHelpers.STATUS_PRESENT ||
            status == CompanyAttendanceHelpers.STATUS_LATE ||
            status == CompanyAttendanceHelpers.STATUS_HALF_DAY
        val inTime = if (isWorkingStatus) CompanyAttendanceHelpers.formatClockHHmm(now) else ""
        val explicitDeptShift = dept?.let { d ->
            AttendanceAutoCalculator.parseShiftSchedule(d.schedule, deptId = d.id, shiftName = d.name)
        }
        viewModelScope.launch {
            val batch = pending.map { emp ->
                val prefIds = TuitionHelpers.parseEnrolledClassIds(emp.enrolledClassIds)
                val candidates = AttendanceAutoCalculator.buildCandidateShifts(
                    departments = tuitionClasses.value,
                    customShifts = customShifts.value,
                    preferredDeptIds = prefIds
                )
                val eval = if (status == CompanyAttendanceHelpers.STATUS_PRESENT && inTime.isNotBlank()) {
                    AttendanceAutoCalculator.evaluate(
                        checkInHHmm = inTime,
                        checkOutHHmm = "",
                        explicitShift = explicitDeptShift,
                        candidateShifts = candidates,
                        rules = rules
                    )
                } else null
                val resolvedDept = eval?.matchedShift?.deptId?.takeIf { it.isNotBlank() }?.let { deptMap[it] }
                    ?: dept
                    ?: prefIds.firstOrNull()?.let { deptMap[it] }
                val finalStatus = eval?.status ?: status
                val shiftLabel = eval?.matchedShift?.displayLabel
                    ?: resolvedDept?.let { d -> if (d.schedule.isNotBlank()) "${d.name} (${d.schedule})" else d.name }
                    ?: ""
                val meta = CompanyAttendanceMeta(
                    checkIn = inTime,
                    shiftNo = 1,
                    shiftLabel = shiftLabel,
                    lateMinutes = eval?.lateMinutes ?: 0,
                    autoCalculated = eval != null
                )
                TuitionAttendanceEntity(
                    id = CompanyAttendanceHelpers.attendanceRecordId(sid, emp.id, dateKey, 1),
                    shopId = sid,
                    classId = resolvedDept?.id ?: "general",
                    className = resolvedDept?.name ?: "General",
                    studentId = emp.id,
                    studentCode = emp.studentCode,
                    studentName = emp.name,
                    dateKey = dateKey,
                    status = finalStatus,
                    markedAt = now,
                    note = CompanyAttendanceHelpers.encodeMeta(meta),
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.tuitionDao().upsertAttendanceBatch(batch)
            if (status == CompanyAttendanceHelpers.STATUS_PRESENT) {
                val pCnt = batch.count { it.status == CompanyAttendanceHelpers.STATUS_PRESENT }
                val lCnt = batch.count { it.status == CompanyAttendanceHelpers.STATUS_LATE }
                val hCnt = batch.count { it.status == CompanyAttendanceHelpers.STATUS_HALF_DAY }
                val breakdown = buildList {
                    if (pCnt > 0) add("$pCnt Present")
                    if (lCnt > 0) add("$lCnt Late")
                    if (hCnt > 0) add("$hCnt Half-Day")
                }.joinToString(", ")
                notify("Auto-marked ${batch.size} ($breakdown) ✓")
            } else {
                notify("Marked ${batch.size} as ${CompanyAttendanceHelpers.statusShortLabel(status)} ✓")
            }
        }
    }

    fun markTuitionAttendance(
        cls: TuitionClassEntity,
        student: TuitionStudentEntity,
        dateKey: String,
        status: String,
        note: String = ""
    ) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val detId = "${sid}_${cls.id}_${student.id}_$dateKey"
        viewModelScope.launch {
            db.tuitionDao().upsertAttendance(
                TuitionAttendanceEntity(
                    id = detId,
                    shopId = sid,
                    classId = cls.id,
                    className = cls.name,
                    studentId = student.id,
                    studentCode = student.studentCode,
                    studentName = student.name,
                    dateKey = dateKey,
                    status = status,
                    markedAt = now,
                    note = note.trim(),
                    syncStatus = SyncStatus.PENDING
                )
            )
        }
    }

    fun markRemainingStudentsAbsent(
        cls: TuitionClassEntity,
        enrolledStudents: List<TuitionStudentEntity>,
        alreadyMarkedStudentIds: Set<String>,
        dateKey: String
    ) {
        val sid = activeShopId.value
        val now = System.currentTimeMillis()
        val pending = enrolledStudents.filter { it.id !in alreadyMarkedStudentIds }
        if (pending.isEmpty()) {
            notify("All students are already marked ✓")
            return
        }
        viewModelScope.launch {
            val batch = pending.map { st ->
                TuitionAttendanceEntity(
                    id = "${sid}_${cls.id}_${st.id}_$dateKey",
                    shopId = sid,
                    classId = cls.id,
                    className = cls.name,
                    studentId = st.id,
                    studentCode = st.studentCode,
                    studentName = st.name,
                    dateKey = dateKey,
                    status = "ABSENT",
                    markedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            }
            db.tuitionDao().upsertAttendanceBatch(batch)
            notify("Marked ${batch.size} remaining as Absent")
        }
    }

    fun scanStudentForAttendance(
        rawCode: String,
        selectedClass: TuitionClassEntity?,
        dateKey: String,
        monthKey: String,
        onResult: (TuitionAttendanceScanFeedback) -> Unit
    ) {
        val code = rawCode.trim()
        if (code.isBlank()) return
        val sid = activeShopId.value
        viewModelScope.launch {
            val student = db.tuitionDao().findStudentByCode(sid, code)
                ?: tuitionStudents.value.firstOrNull {
                    it.studentCode.equals(code, ignoreCase = true) || it.phone.equals(code, ignoreCase = true)
                }
            if (student == null) {
                onResult(
                    TuitionAttendanceScanFeedback(
                        scannedCode = code,
                        found = false,
                        message = "Student ID '$code' not found! Register student first."
                    )
                )
                return@launch
            }
            val enrolledIds = TuitionHelpers.parseEnrolledClassIds(student.enrolledClassIds)
            val targetClass = selectedClass
                ?: tuitionClasses.value.firstOrNull { it.id in enrolledIds }
                ?: tuitionClasses.value.firstOrNull()
            if (targetClass == null) {
                onResult(
                    TuitionAttendanceScanFeedback(
                        scannedCode = code,
                        found = true,
                        student = student,
                        message = "Create a class first to mark attendance for ${student.name}"
                    )
                )
                return@launch
            }
            // Mark PRESENT deterministically
            val detId = "${sid}_${targetClass.id}_${student.id}_$dateKey"
            db.tuitionDao().upsertAttendance(
                TuitionAttendanceEntity(
                    id = detId,
                    shopId = sid,
                    classId = targetClass.id,
                    className = targetClass.name,
                    studentId = student.id,
                    studentCode = student.studentCode,
                    studentName = student.name,
                    dateKey = dateKey,
                    status = "PRESENT",
                    markedAt = System.currentTimeMillis(),
                    syncStatus = SyncStatus.PENDING
                )
            )
            // Auto-check monthly fee payment status for this class & month!
            val netFee = TuitionHelpers.calculateNetFeeCents(targetClass.monthlyFeeCents, student.feeConcessionPercent)
            val paidRecord = tuitionFeePayments.value.firstOrNull {
                it.studentId == student.id && it.classId == targetClass.id && it.monthKey == monthKey
            }
            val isFreeCard = netFee == 0L
            val isFeePaid = isFreeCard || paidRecord != null
            onResult(
                TuitionAttendanceScanFeedback(
                    scannedCode = code,
                    found = true,
                    student = student,
                    targetClass = targetClass,
                    feePaidForMonth = isFeePaid,
                    isFreeCard = isFreeCard,
                    netFeeCents = netFee,
                    monthKey = monthKey,
                    message = if (isFeePaid) {
                        "${student.name} (${student.studentCode}) • PRESENT ✓ • ${TuitionHelpers.formatMonthLabel(monthKey)} Fee PAID ✓"
                    } else {
                        "${student.name} (${student.studentCode}) • PRESENT ✓ • ${TuitionHelpers.formatMonthLabel(monthKey)} Fee UNPAID!"
                    }
                )
            )
        }
    }

    fun collectTuitionFee(
        student: TuitionStudentEntity,
        cls: TuitionClassEntity,
        monthKey: String,
        amountCents: Long,
        paymentMethod: String,
        note: String,
        onCompleted: (SaleEntity, List<SaleItemEntity>) -> Unit
    ) {
        val shop = activeShop.value ?: return
        val branchName = branches.value.firstOrNull { it.id == shop.activeBranchId }?.name ?: "Main Branch"
        viewModelScope.launch {
            runCatching {
                repo.recordTuitionFeePaymentAtomic(
                    shop = shop,
                    branchName = branchName,
                    cashierName = activeCashierName.value,
                    student = student,
                    cls = cls,
                    monthKey = monthKey,
                    amountCents = amountCents,
                    paymentMethod = paymentMethod,
                    note = note
                )
            }.onSuccess { (payment, sale, items) ->
                notify("Fee Recorded: ${student.name} • ${payment.receiptNumber} ✓")
                scheduleAutoSync()
                onCompleted(sale, items)
            }.onFailure { err ->
                notify(err.localizedMessage ?: "Could not record fee payment")
            }
        }
    }

    fun deleteTuitionFeePayment(paymentId: String) {
        viewModelScope.launch {
            db.tuitionDao().deleteFeePayment(paymentId)
            notify("Fee entry removed")
        }
    }

    fun syncCloudNow(silent: Boolean = false, shopIdOverride: String? = null) {
        val shopId = shopIdOverride?.takeIf { it.isNotBlank() } ?: activeShopId.value
        val allowSync = isSuperAdmin.value || shopAccessState.value.cloudSyncAllowed
        viewModelScope.launch {
            sync.syncNow(shopId, allowCloudSync = allowSync)
                .onSuccess { count ->
                    prefs.setLastSyncMs(System.currentTimeMillis())
                    _currentUser.value?.let { pushHeartbeatOnce(it, isOnline = isInForeground) }
                    if (!silent || count > 0) {
                        notify(if (count > 0) "Synced $count records with cloud" else "Cloud is up to date ✓")
                    }
                }
                .onFailure {
                    if (!silent) notify(it.localizedMessage ?: "Cloud sync unavailable")
                }
        }
    }

    private fun computeDashboard(
        stats: ProductStatsRow,
        sls: List<SaleEntity>,
        exps: List<ExpenseEntity>,
        custs: List<CustomerEntity>,
        sups: List<SupplierEntity>
    ): DashboardSummary {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val todayStart = cal.timeInMillis
        val dayMs = 86_400_000L
        val weekStart = todayStart - 6L * dayMs
        val dayNames = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dailySums = LongArray(7)
        val labels = Array(7) { i ->
            cal.timeInMillis = weekStart + i * dayMs
            dayNames[cal.get(Calendar.DAY_OF_WEEK) - 1]
        }

        var salesCents = 0L; var profitCents = 0L; var bills = 0
        var cash = 0L; var card = 0L; var bank = 0L; var credit = 0L
        for (s in sls) {
            if (s.status == "CANCELLED" || s.status == "RETURNED") continue
            val ratio = if (s.grandTotalCents > 0L && s.returnedTotalCents > 0L)
                ((s.grandTotalCents - s.returnedTotalCents).toDouble() / s.grandTotalCents.toDouble()).coerceIn(0.0, 1.0)
            else 1.0
            val net = (s.grandTotalCents - s.returnedTotalCents).coerceAtLeast(0L)
            if (s.createdAt >= weekStart) {
                val idx = ((s.createdAt - weekStart) / dayMs).toInt()
                if (idx in 0..6) dailySums[idx] += net
            }
            if (s.createdAt >= todayStart) {
                bills++; salesCents += net
                profitCents += (s.profitCents * ratio).toLong()
                cash += (((s.cashPaidCents - s.changeAmountCents).coerceAtLeast(0L)) * ratio).toLong()
                card += (s.cardPaidCents * ratio).toLong()
                bank += (s.bankPaidCents * ratio).toLong()
                credit += (s.creditAmountCents * ratio).toLong()
            }
        }
        val expCents = exps.filter { it.createdAt >= todayStart }.sumOf { it.amountCents }
        return DashboardSummary(
            todaySalesCents = salesCents,
            todayProfitCents = profitCents,
            todayExpensesCents = expCents,
            todayBills = bills,
            cashSalesCents = cash, cardSalesCents = card, bankSalesCents = bank, creditSalesCents = credit,
            lowStockCount = stats.lowStockCount,
            outOfStockCount = stats.outOfStockCount,
            expiringCount = stats.expiringCount,
            expiredCount = stats.expiredCount,
            customerDueCents = custs.sumOf { it.outstandingCents.coerceAtLeast(0L) },
            supplierDueCents = sups.sumOf { it.outstandingCents.coerceAtLeast(0L) },
            stockValueCents = stats.stockValueCents,
            productCount = stats.totalCount,
            weeklySalesCents = List(7) { labels[it] to dailySums[it] }
        )
    }

    // ==================== MANUFACTURING ERP & INVENTORY MANAGEMENT SYSTEM (MILESTONE 1) ====================

    val erpSettings: StateFlow<ErpSettingsEntity?> = activeShopId
        .flatMapLatest { erpRepo.observeSettings(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val erpMenus: StateFlow<List<ErpMenuEntity>> = activeShopId
        .flatMapLatest { erpRepo.observeMenus(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpModules: StateFlow<List<ErpModuleEntity>> = activeShopId
        .flatMapLatest { erpRepo.observeModules(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpAuditLogs: StateFlow<List<ErpAuditLogEntity>> = activeShopId
        .flatMapLatest { erpRepo.observeAuditLogs(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private fun erpActorName(): String =
        _currentUser.value?.label?.takeIf { it.isNotBlank() } ?: activeShop.value?.name.orEmpty().ifBlank { "Company Admin" }

    fun ensureErpInitializedForActiveShop() {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            runCatching {
                erpRepo.ensureInitialized(shop, erpActorName())
                erpOpsRepo.pullAllOpsFromCloud(shop.id)
            }
        }
    }

    val erpSetupRecords: StateFlow<List<ErpSetupRecordEntity>> = activeShopId
        .flatMapLatest { erpOpsRepo.observeSetupRecords(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpInventoryItems: StateFlow<List<ErpInventoryItemEntity>> = activeShopId
        .flatMapLatest { erpOpsRepo.observeInventoryItems(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpStockTxns: StateFlow<List<ErpStockTxnEntity>> = activeShopId
        .flatMapLatest { erpOpsRepo.observeStockTxns(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpJobOrders: StateFlow<List<ErpJobOrderEntity>> = activeShopId
        .flatMapLatest { erpOpsRepo.observeJobOrders(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val erpJobLines: StateFlow<List<ErpJobLineEntity>> = activeShopId
        .flatMapLatest { erpOpsRepo.observeJobLines(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun saveErpSetupRecord(kind: String, code: String, name: String, detailsJson: String) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching { erpOpsRepo.saveSetupRecord(shopId, kind, code, name, detailsJson, erpActorName()) }
                .onSuccess { notify("Saved ${kind.lowercase().replace("_", " ")} \"${it.name}\"") }
                .onFailure { notify(it.message ?: "Unable to save record") }
        }
    }

    fun deleteErpSetupRecord(rec: ErpSetupRecordEntity) {
        viewModelScope.launch {
            runCatching { erpOpsRepo.deleteSetupRecord(rec, erpActorName()) }
                .onSuccess { notify("Deleted \"${rec.name}\"") }
                .onFailure { notify(it.message ?: "Unable to delete record") }
        }
    }

    fun saveErpInventoryItem(
        name: String, code: String, itemType: String, unit: String,
        warehouseId: String, warehouseName: String, batchNumber: String,
        openingStock: Double, minStock: Double, unitCostCents: Long
    ) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching {
                erpOpsRepo.saveInventoryItem(shopId, name, code, itemType, unit, warehouseId, warehouseName, batchNumber, openingStock, minStock, unitCostCents, erpActorName())
            }.onSuccess { notify("Added \"${it.name}\" ✓") }
                .onFailure { notify(it.message ?: "Unable to save item") }
        }
    }

    fun recordErpStockTxn(itemId: String, txnType: String, qtyDelta: Double, txnDate: String, jobNumber: String, notes: String) {
        val shopId = activeShopId.value
        val allowNeg = erpSettings.value?.allowNegativeStock ?: false
        viewModelScope.launch {
            runCatching { erpOpsRepo.recordAtomicStockTxn(shopId, itemId, txnType, qtyDelta, txnDate, "", jobNumber, notes, allowNeg, erpActorName()) }
                .onSuccess { notify("Atomic $txnType recorded (Bal: ${Money.formatQty(it.balanceAfter)}) ✓") }
                .onFailure { notify(it.message ?: "Stock transaction rejected") }
        }
    }

    fun saveErpJobOrder(
        existing: ErpJobOrderEntity?, jobNumber: String, orderType: String, plannedQty: Double,
        unit: String, allowancePercent: Double, batchOrBlendNo: String, batchOrBlendName: String,
        productionAreaName: String, startDate: String, status: String
    ) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching {
                erpOpsRepo.saveJobOrder(shopId, existing, jobNumber, orderType, plannedQty, unit, allowancePercent, batchOrBlendNo, batchOrBlendName, productionAreaName, startDate, status, erpActorName())
            }.onSuccess { notify("Job #${it.jobNumber} (${it.status.replace("_", " ")}) saved ✓") }
                .onFailure { notify(it.message ?: "Unable to save job order") }
        }
    }

    fun saveErpJobCosts(
        job: ErpJobOrderEntity, revenueCents: Long, labourCents: Long, packagingCents: Long,
        machineCents: Long, electricityCents: Long, otherCents: Long
    ) {
        viewModelScope.launch {
            runCatching { erpOpsRepo.saveJobCosts(job, revenueCents, labourCents, packagingCents, machineCents, electricityCents, otherCents, erpActorName()) }
                .onSuccess { notify("Cost sheet updated for #${job.jobNumber} ✓") }
                .onFailure { notify(it.message ?: "Unable to save costs") }
        }
    }

    fun recordErpJobLine(
        jobOrderId: String, jobNumber: String, lineCategory: String, stage: String,
        itemId: String, itemName: String, batchRef: String, warehouseName: String, unit: String,
        eventDate: String, qty: Double, sweepingLossQty: Double, processLossQty: Double,
        sampleQty: Double, damagedQty: Double, returnQty: Double, approvedQty: Double,
        rejectedQty: Double, unitCostCents: Long, checkedOk: Boolean, remarks: String, syncStock: Boolean
    ) {
        val shopId = activeShopId.value
        val allowNeg = erpSettings.value?.allowNegativeStock ?: false
        viewModelScope.launch {
            runCatching {
                erpOpsRepo.recordJobLine(
                    shopId, jobOrderId, jobNumber, lineCategory, stage, itemId, itemName, batchRef,
                    warehouseName, unit, eventDate, qty, sweepingLossQty, processLossQty, sampleQty,
                    damagedQty, returnQty, approvedQty, rejectedQty, unitCostCents, checkedOk, remarks,
                    syncStock, allowNeg, erpActorName()
                )
            }.onSuccess { notify("Recorded ${stage.replace("_", " ")} ✓") }
                .onFailure { notify(it.message ?: "Unable to save movement") }
        }
    }

    fun approveOrRejectErpLine(line: ErpJobLineEntity, status: String) {
        viewModelScope.launch {
            runCatching { erpOpsRepo.approveOrRejectLine(line, status, erpActorName()) }
                .onSuccess { notify("Marked $status ✓") }
                .onFailure { notify(it.message ?: "Unable to update approval") }
        }
    }

    fun updateErpWorkflowSettings(orderTypesCsv: String, stagesCsv: String, unitsCsv: String, allowNegativeStock: Boolean) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching { erpOpsRepo.updateSettingsWorkflow(shopId, orderTypesCsv, stagesCsv, unitsCsv, allowNegativeStock, erpActorName()) }
                .onSuccess { notify("Workflow policies saved ✓") }
                .onFailure { notify(it.message ?: "Unable to save policies") }
        }
    }

    fun saveErpMenu(
        existing: ErpMenuEntity?,
        name: String,
        icon: String,
        description: String,
        displayOrder: Int,
        parentMenuId: String,
        moduleKey: String,
        allowedRoleIds: List<String>,
        isActive: Boolean
    ) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching {
                erpRepo.saveMenu(
                    shopId = shopId,
                    existing = existing,
                    name = name,
                    icon = icon,
                    description = description,
                    displayOrder = displayOrder,
                    parentMenuId = parentMenuId,
                    moduleKey = moduleKey,
                    allowedRoleIds = allowedRoleIds,
                    isActive = isActive,
                    actorName = erpActorName()
                )
            }.onSuccess {
                notify(if (existing == null) "Added menu \"${it.name}\"" else "Updated menu \"${it.name}\"")
            }.onFailure {
                notify(it.message ?: "Unable to save menu")
            }
        }
    }

    fun reorderErpMenus(ordered: List<ErpMenuEntity>) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching { erpRepo.reorderMenus(shopId, ordered, erpActorName()) }
                .onSuccess { notify("Menu order updated") }
                .onFailure { notify(it.message ?: "Unable to reorder menus") }
        }
    }

    fun toggleErpMenuActive(menu: ErpMenuEntity) {
        viewModelScope.launch {
            runCatching { erpRepo.toggleMenuActive(menu, erpActorName()) }
                .onSuccess { notify("\"${menu.name}\" ${if (menu.isActive) "hidden" else "enabled"}") }
                .onFailure { notify(it.message ?: "Unable to update menu") }
        }
    }

    fun archiveErpMenu(menu: ErpMenuEntity) {
        viewModelScope.launch {
            runCatching { erpRepo.archiveMenu(menu, erpActorName()) }
                .onSuccess { notify("Archived \"${menu.name}\" — restore anytime in Menu Manager") }
                .onFailure { notify(it.message ?: "Unable to archive menu") }
        }
    }

    fun restoreErpMenu(menu: ErpMenuEntity) {
        viewModelScope.launch {
            runCatching { erpRepo.restoreMenu(menu, erpActorName()) }
                .onSuccess { notify("Restored menu \"${menu.name}\"") }
                .onFailure { notify(it.message ?: "Unable to restore menu") }
        }
    }

    fun deleteErpMenuPermanent(menu: ErpMenuEntity) {
        viewModelScope.launch {
            runCatching { erpRepo.permanentlyDeleteMenu(menu, erpActorName()) }
                .onSuccess { notify("Deleted menu \"${menu.name}\" (business records preserved)") }
                .onFailure { notify(it.message ?: "Unable to delete menu") }
        }
    }

    fun clearErpSampleMenus() {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching { erpRepo.clearAllSampleMenus(shopId, erpActorName()) }
                .onSuccess { count -> notify("Cleared $count SAMPLE / DEMO menu item(s). Clean workspace ready.") }
                .onFailure { notify(it.message ?: "Unable to clear sample data") }
        }
    }

    fun addErpOptionalSampleMenu() {
        val shopId = activeShopId.value
        viewModelScope.launch {
            runCatching { erpRepo.addOptionalSampleMenu(shopId, erpActorName()) }
                .onSuccess { notify("Added optional removable SAMPLE / DEMO menu") }
                .onFailure { notify(it.message ?: "Unable to add sample menu") }
        }
    }

    fun toggleErpModule(moduleKey: String, enabled: Boolean) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            erpRepo.toggleModule(shopId, moduleKey, enabled, erpActorName())
                .onSuccess { notify("${ErpModuleCatalog.metaFor(moduleKey).defaultName} ${if (enabled) "enabled" else "disabled"}") }
                .onFailure { notify(it.message ?: "Unable to update module") }
        }
    }
}
