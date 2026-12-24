package com.lankapos.app.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.lankapos.app.LankaPosApp
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.Money
import com.lankapos.app.core.PinCrypto
import com.lankapos.app.data.CartLine
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class CloudUserInfo(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String?
) {
    val label: String get() = displayName.ifBlank { email.substringBefore("@").ifBlank { "Account" } }
    val initial: String get() = label.trim().take(1).uppercase().ifBlank { "U" }
}

private fun FirebaseUser.toCloudUserInfo(): CloudUserInfo = CloudUserInfo(
    uid = uid,
    email = email.orEmpty(),
    displayName = displayName.orEmpty(),
    photoUrl = photoUrl?.toString()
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

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LankaPosApp
    private val repo = app.repository
    private val db = app.database
    private val prefs = app.preferences
    private val sync = app.syncEngine

    private val checkoutGuard = AtomicBoolean(false)
    private var autoSyncJob: Job? = null
    private val _isCheckingOut = MutableStateFlow(false)
    val isCheckingOut = _isCheckingOut.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    private val _unknownBarcode = MutableStateFlow<String?>(null)
    val unknownBarcode = _unknownBarcode.asStateFlow()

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
        _currentUser.value = fa.currentUser?.toCloudUserInfo()
    }

    val language = prefs.languageFlow.stateIn(viewModelScope, SharingStarted.Eagerly, AppLanguage.ENGLISH)
    val darkMode = prefs.darkModeFlow.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val posGridMode = prefs.posGridModeFlow.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val lockEnabled = prefs.lockEnabledFlow.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val ownerPinHash = prefs.ownerPinHashFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val ownerPinSalt = prefs.ownerPinSaltFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val lastSyncMs = prefs.lastSyncMsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val authSkippedOffline: StateFlow<Boolean?> = prefs.authSkippedOfflineFlow
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val syncState: StateFlow<CloudSyncState> = sync.state
    val pendingSyncCount: StateFlow<Int> = db.auditAndSyncDao().observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val allShops = db.shopDao().observeShops().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val activeShopId = prefs.activeShopIdFlow.stateIn(viewModelScope, SharingStarted.Eagerly, "default_shop")
    val activeShop: StateFlow<ShopEntity?> = activeShopId
        .flatMapLatest { db.shopDao().observeShop(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val branches = activeShopId.flatMapLatest { db.branchDao().observeBranches(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val staff = activeShopId.flatMapLatest { db.staffDao().observeStaff(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val products = activeShopId.flatMapLatest { db.productDao().observeAllProducts(it) }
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

    val dashboardSummary: StateFlow<DashboardSummary> = combine(
        products, sales, expenses, customers, suppliers
    ) { prods, sls, exps, custs, sups ->
        computeDashboard(prods, sls, exps, custs, sups)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardSummary())

    init {
        firebaseAuth?.addAuthStateListener(authListener)
        viewModelScope.launch {
            val shop = repo.ensureDefaultShop()
            if (firebaseAuth?.currentUser != null && shop.autoSyncEnabled) {
                delay(1200L)
                syncCloudNow(silent = true)
            }
        }
    }

    override fun onCleared() {
        firebaseAuth?.removeAuthStateListener(authListener)
        super.onCleared()
    }

    fun notify(msg: String) {
        _messages.tryEmit(msg)
    }

    fun setLanguage(lang: AppLanguage) { viewModelScope.launch { prefs.setLanguage(lang) } }
    fun setDarkMode(enabled: Boolean) { viewModelScope.launch { prefs.setDarkMode(enabled) } }
    fun togglePosGridMode() { viewModelScope.launch { prefs.setPosGridMode(!posGridMode.value) } }
    fun setLockEnabled(enabled: Boolean) { viewModelScope.launch { prefs.setLockEnabled(enabled) } }
    fun lockNow() { _isLocked.value = true }
    fun clearUnknownBarcode() { _unknownBarcode.value = null }

    fun skipAuthOffline() {
        _showLoginGate.value = false
        viewModelScope.launch { prefs.setAuthSkippedOffline(true) }
    }

    fun openLoginGate() {
        _showLoginGate.value = true
    }

    fun closeLoginGate() {
        _showLoginGate.value = false
    }

    fun onAuthSignedIn() {
        _currentUser.value = firebaseAuth?.currentUser?.toCloudUserInfo()
        _showLoginGate.value = false
        viewModelScope.launch {
            prefs.setAuthSkippedOffline(true)
            if (activeShop.value?.autoSyncEnabled != false) {
                syncCloudNow(silent = false)
            }
        }
    }

    fun signOut(context: Context, openWelcomeAfter: Boolean = true) {
        firebaseAuth?.signOut()
        _currentUser.value = null
        viewModelScope.launch {
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
            if (openWelcomeAfter) {
                prefs.setAuthSkippedOffline(false)
                _showLoginGate.value = true
            }
            notify("Signed out — local shop data kept safe")
        }
    }

    private fun scheduleAutoSync() {
        if (firebaseAuth?.currentUser == null) return
        if (activeShop.value?.autoSyncEnabled != true) return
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
        if (ownerPinHash.value.isNotBlank() && PinCrypto.verifyPin(pin, ownerPinHash.value, ownerPinSalt.value)) {
            _activeStaff.value = null
            _isLocked.value = false
            notify("Unlocked as Owner")
            return true
        }
        val match = staff.value.firstOrNull {
            it.active && it.pinHash.isNotBlank() && PinCrypto.verifyPin(pin, it.pinHash, it.pinSalt)
        }
        if (match != null) {
            _activeStaff.value = match
            _isLocked.value = false
            notify("Switched to ${match.name} (${match.role})")
            return true
        }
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

    fun addManualItem(name: String, unitPriceCents: Long, qty: Double, unit: String = "pcs") {
        if (name.isBlank() || qty <= 0.0) return
        _cart.update { cur ->
            cur.copy(lines = cur.lines + CartLine("", name.trim(), "", unit, Money.roundQty(qty), 0L, unitPriceCents.coerceAtLeast(0L), 0L))
        }
    }

    fun handleBarcodeScan(code: String) {
        val clean = code.trim()
        if (clean.isEmpty()) return
        val shopId = activeShopId.value
        viewModelScope.launch {
            val found = repo.findProductByBarcode(shopId, clean)
            if (found != null) {
                addProductToCart(found, 1.0)
                notify("+1 ${found.name}")
            } else {
                _unknownBarcode.value = clean
            }
        }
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
        _cart.update { cur ->
            val next = !cur.wholesaleMode
            val map = products.value.associateBy { it.id }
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

    fun clearCart() {
        _cart.value = CartState()
    }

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
                notify("Saved ${sale.invoiceNumber}")
                onDone(sale, items)
                scheduleAutoSync()
                if (shouldPrint && shop.printerType != "NONE" && shop.printerAddress.isNotBlank()) {
                    ThermalPrinter.printReceipt(app, shop, sale, items)
                        .onFailure { notify("Saved, print failed: ${it.localizedMessage}") }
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

    fun saveProductsBatch(list: List<ProductEntity>) {
        if (list.isEmpty()) return
        val shopId = activeShopId.value
        val actor = activeCashierName.value
        viewModelScope.launch {
            list.forEach { p ->
                repo.saveProduct(p.copy(shopId = shopId), actorName = actor)
            }
            notify(if (list.size == 1) "Saved '${list.first().name}'" else "Saved ${list.size} products!")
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

    fun createPurchase(supplier: SupplierEntity, items: List<Pair<ProductEntity, Pair<Double, Long>>>, paidCents: Long, receiveNow: Boolean, notes: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.createPurchaseAtomic(shop, supplier, items, paidCents, receiveNow, notes, activeCashierName.value)
            notify(if (receiveNow) "Stock received & purchase saved" else "Purchase order created")
            scheduleAutoSync()
        }
    }

    fun receivePo(po: PurchaseEntity) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.receivePurchaseOrderAtomic(shop, po, activeCashierName.value)
            notify("${po.purchaseNumber} received into stock")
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
            val refund = repo.returnSaleItemsAtomic(shop, sale, qtyMap, reason, isExchange, activeCashierName.value)
            if (isExchange && refund > 0L) {
                val cust = customers.value.firstOrNull { it.id == sale.customerId }
                _cart.value = CartState(selectedCustomer = cust, exchangeRefInvoice = sale.invoiceNumber, exchangeCreditCents = refund)
                notify("Exchange credit ${Money.format(refund, shop.currency)} ready in POS")
                onExchangeReady()
            } else {
                notify("Refund ${Money.format(refund, shop.currency)} processed")
            }
            scheduleAutoSync()
        }
    }

    fun cancelSale(sale: SaleEntity, reason: String) {
        val shop = activeShop.value ?: return
        viewModelScope.launch {
            repo.cancelSaleAtomic(shop, sale, reason, activeCashierName.value)
            notify("${sale.invoiceNumber} cancelled & stock restored")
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
        viewModelScope.launch {
            db.shopDao().upsert(updated.copy(updatedAt = System.currentTimeMillis(), syncStatus = SyncStatus.PENDING))
            notify("Saved")
            scheduleAutoSync()
        }
    }

    fun createNewShop(name: String, type: String, phone: String) {
        val newId = "shop_${UUID.randomUUID().toString().take(10)}"
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            db.shopDao().upsert(ShopEntity(id = newId, name = name.trim(), businessType = type.trim(), phone = phone.trim(), updatedAt = now))
            db.branchDao().upsert(BranchEntity("main_$newId", newId, "Main Branch", isDefault = true, updatedAt = now))
            prefs.setActiveShopId(newId)
            _cart.value = CartState()
            notify("Switched to $name")
        }
    }

    fun switchShop(shopId: String) {
        viewModelScope.launch {
            prefs.setActiveShopId(shopId)
            _cart.value = CartState()
        }
    }

    fun syncCloudNow(silent: Boolean = false) {
        val shopId = activeShopId.value
        viewModelScope.launch {
            sync.syncNow(shopId)
                .onSuccess { count ->
                    prefs.setLastSyncMs(System.currentTimeMillis())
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
        prods: List<ProductEntity>,
        sls: List<SaleEntity>,
        exps: List<ExpenseEntity>,
        custs: List<CustomerEntity>,
        sups: List<SupplierEntity>
    ): DashboardSummary {
        val cal = Calendar.getInstance()
        val now = cal.timeInMillis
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
        val thirtyDays = now + 30L * dayMs
        var stockVal = 0L; var low = 0; var out = 0; var expiring = 0; var expired = 0
        for (p in prods) {
            if (p.stockQty > 0.0) {
                val unitRate = p.purchasePriceCents.takeIf { it > 0L } ?: p.sellingPriceCents
                stockVal += Money.multiplyQtyCents(p.stockQty, unitRate)
            }
            if (p.stockQty <= 0.0) out++ else if (p.stockQty <= p.minStock) low++
            val e = p.expiryDateMillis
            if (e != null && e in 1 until now) expired++
            else if (e != null && e in now..thirtyDays) expiring++
        }
        return DashboardSummary(
            todaySalesCents = salesCents,
            todayProfitCents = profitCents,
            todayExpensesCents = expCents,
            todayBills = bills,
            cashSalesCents = cash, cardSalesCents = card, bankSalesCents = bank, creditSalesCents = credit,
            lowStockCount = low, outOfStockCount = out, expiringCount = expiring, expiredCount = expired,
            customerDueCents = custs.sumOf { it.outstandingCents.coerceAtLeast(0L) },
            supplierDueCents = sups.sumOf { it.outstandingCents.coerceAtLeast(0L) },
            stockValueCents = stockVal, productCount = prods.size,
            weeklySalesCents = List(7) { labels[it] to dailySums[it] }
        )
    }
}
