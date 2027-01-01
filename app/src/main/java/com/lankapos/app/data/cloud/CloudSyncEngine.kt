package com.lankapos.app.data.cloud

import android.content.Context
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.lankapos.app.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed class CloudSyncState {
    data object LocalOnly : CloudSyncState()
    data object Idle : CloudSyncState()
    data class Syncing(val message: String) : CloudSyncState()
    data class Error(val message: String) : CloudSyncState()
}

/**
 * High-scale offline-first Firestore bidirectional DELTA sync engine.
 * - Push: streams pending records in bounded chunks (400 docs per Firestore WriteBatch) so
 *   even 50,000+ pending products never cause OOM or UI slowdowns.
 * - Pull: uses incremental `updatedAt > lastPullMs` cursors in 500-doc pages and fetches only
 *   matching local IDs (`getByIds`) instead of loading the entire catalog into RAM!
 */
class CloudSyncEngine(
    private val context: Context,
    private val db: LankaPosDatabase,
    private val prefs: AppPreferences
) {
    private val _state = MutableStateFlow<CloudSyncState>(
        if (FirebaseBootstrap.isConfigured(context)) CloudSyncState.Idle else CloudSyncState.LocalOnly
    )
    val state: StateFlow<CloudSyncState> = _state.asStateFlow()

    /**
     * Discovers any existing shops stored in Firestore under `users/{uid}/shops` for the signed-in
     * account and restores missing shop profiles locally (safely isolating IDs if a legacy
     * `default_shop` ID belongs to a different local account on this phone).
     * Returns the preferred restored local shopId if a remote shop was found.
     */
    suspend fun restoreAccountShopsFromCloud(uid: String): String? = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext null
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return@withContext null
        val remoteSnaps = runCatching {
            fs.collection("users").document(uid).collection("shops").get().await()
        }.getOrNull() ?: return@withContext null
        if (remoteSnaps.isEmpty) return@withContext null

        val regSnap = runCatching {
            fs.collection("registered_shops").document(uid).get().await()
        }.getOrNull()
        val rawRegistryShopId = regSnap?.getString("shopId").orEmpty().trim()
        val registryRemoteId = Regex("^u_[A-Za-z0-9]{1,10}_(.+)$").find(rawRegistryShopId)?.groupValues?.getOrNull(1)
            ?: rawRegistryShopId

        var matchedRegistryLocalId: String? = null
        var newestLocalId: String? = null
        var newestUpdatedAt = Long.MIN_VALUE
        val now = System.currentTimeMillis()
        for (doc in remoteSnaps.documents) {
            val remoteId = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
            val existingAtRemoteId = db.shopDao().getShop(remoteId)
            val localId = com.lankapos.app.core.AccountIsolation.resolveRemoteShopLocalId(
                remoteShopId = remoteId,
                uid = uid,
                existingOwnerOfRemoteId = existingAtRemoteId?.ownerUid
            )
            val remoteUpdated = doc.getLong("updatedAt") ?: now
            val existingLocal = db.shopDao().getShop(localId)
            if (existingLocal == null) {
                val restored = ShopEntity(
                    id = localId,
                    name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: "My BILLQIVA Shop",
                    businessType = doc.getString("businessType")?.takeIf { it.isNotBlank() } ?: "Grocery & Retail",
                    address = doc.getString("address").orEmpty(),
                    phone = doc.getString("phone").orEmpty(),
                    brn = doc.getString("brn").orEmpty(),
                    tin = doc.getString("tin").orEmpty(),
                    currency = doc.getString("currency")?.takeIf { it.isNotBlank() } ?: "LKR",
                    timeZone = doc.getString("timeZone")?.takeIf { it.isNotBlank() } ?: "Asia/Colombo",
                    invoicePrefix = doc.getString("invoicePrefix")?.takeIf { it.isNotBlank() } ?: "INV",
                    lastBillNumber = (doc.getLong("lastBillNumber") ?: 0L).coerceAtLeast(0L),
                    taxEnabled = doc.getBoolean("taxEnabled") ?: false,
                    taxRate = doc.getDouble("taxRate") ?: 0.0,
                    headerNote = doc.getString("headerNote").orEmpty(),
                    headerAlign = doc.getString("headerAlign") ?: "CENTER",
                    logoSize = doc.getString("logoSize") ?: "MEDIUM",
                    receiptFontSize = doc.getString("receiptFontSize") ?: "NORMAL",
                    receiptFooter = doc.getString("receiptFooter") ?: "Thank you! Come again.",
                    paperWidthMm = doc.getLong("paperWidthMm")?.toInt()?.takeIf { it == 58 || it == 80 } ?: 0,
                    showLogo = doc.getBoolean("showLogo") ?: true,
                    showAddress = doc.getBoolean("showAddress") ?: true,
                    showPhone = doc.getBoolean("showPhone") ?: true,
                    showBrn = doc.getBoolean("showBrn") ?: false,
                    showTin = doc.getBoolean("showTin") ?: false,
                    showDateTime = doc.getBoolean("showDateTime") ?: true,
                    showCashier = doc.getBoolean("showCashier") ?: true,
                    showCustomer = doc.getBoolean("showCustomer") ?: true,
                    showDiscounts = doc.getBoolean("showDiscounts") ?: true,
                    showPaymentBreakdown = doc.getBoolean("showPaymentBreakdown") ?: true,
                    showBarcode = doc.getBoolean("showBarcode") ?: true,
                    showAppBranding = doc.getBoolean("showAppBranding") ?: true,
                    ownerUid = uid,
                    activeBranchId = "main_$localId",
                    updatedAt = remoteUpdated,
                    syncStatus = SyncStatus.SYNCED
                )
                db.shopDao().upsert(restored)
                db.branchDao().upsert(
                    BranchEntity(id = "main_$localId", shopId = localId, name = "Main Branch", isDefault = true, updatedAt = now)
                )
            } else if (existingLocal.ownerUid == uid && existingLocal.syncStatus != SyncStatus.PENDING && remoteUpdated > existingLocal.updatedAt) {
                db.shopDao().upsert(
                    existingLocal.copy(
                        name = doc.getString("name")?.takeIf { it.isNotBlank() } ?: existingLocal.name,
                        businessType = doc.getString("businessType")?.takeIf { it.isNotBlank() } ?: existingLocal.businessType,
                        address = doc.getString("address") ?: existingLocal.address,
                        phone = doc.getString("phone") ?: existingLocal.phone,
                        lastBillNumber = maxOf(existingLocal.lastBillNumber, doc.getLong("lastBillNumber") ?: 0L),
                        updatedAt = remoteUpdated,
                        syncStatus = SyncStatus.SYNCED
                    )
                )
            }
            if (registryRemoteId.isNotBlank() && (remoteId == registryRemoteId || doc.id == registryRemoteId)) {
                matchedRegistryLocalId = localId
            }
            if (remoteUpdated >= newestUpdatedAt) {
                newestUpdatedAt = remoteUpdated
                newestLocalId = localId
            }
        }
        matchedRegistryLocalId ?: newestLocalId
    }

    /** Deletes a business profile document from Firestore under `users/{uid}/shops/{shopId}`. */
    suspend fun deleteShopFromCloud(uid: String, shopId: String) = withContext(Dispatchers.IO) {
        if (uid.isBlank() || shopId.isBlank()) return@withContext
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return@withContext
        val remoteShopDocId = Regex("^u_[A-Za-z0-9]{1,10}_(.+)$").find(shopId)?.groupValues?.getOrNull(1) ?: shopId
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(remoteShopDocId).delete().await()
        }
    }

    suspend fun syncNow(shopId: String, allowCloudSync: Boolean = true): Result<Int> = withContext(Dispatchers.IO) {
        if (!allowCloudSync) {
            _state.value = CloudSyncState.Error("Cloud sync disabled by admin")
            return@withContext Result.failure(IllegalStateException("Cloud sync is currently disabled for this shop by Admin."))
        }
        val auth = FirebaseBootstrap.authOrNull(context)
        val fs = FirebaseBootstrap.firestoreOrNull(context)
        if (auth == null || fs == null) {
            _state.value = CloudSyncState.LocalOnly
            return@withContext Result.failure(IllegalStateException("Firebase is not configured in this build."))
        }
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            _state.value = CloudSyncState.Idle
            return@withContext Result.failure(IllegalStateException("Sign in under More → Cloud Account & Sync first."))
        }
        // HARD MULTI-ACCOUNT ISOLATION GUARD: never sync a shop owned by a different Gmail account!
        val localShopCheck = db.shopDao().getShop(shopId)
        if (localShopCheck != null && !com.lankapos.app.core.AccountIsolation.canAccessShop(uid, localShopCheck.ownerUid)) {
            _state.value = CloudSyncState.Idle
            return@withContext Result.failure(IllegalStateException("Shop belongs to a different account — sync blocked for safety."))
        }
        _state.value = CloudSyncState.Syncing("Syncing local & cloud data...")
        try {
            var count = 0
            // Strip local collision prefix (`u_<uidPrefix>_`) when mapping back to Firestore doc ID
            val remoteShopDocId = Regex("^u_[A-Za-z0-9]{1,10}_(.+)$").find(shopId)?.groupValues?.getOrNull(1) ?: shopId
            val shopRef = fs.collection("users").document(uid).collection("shops").document(remoteShopDocId)

            // 1. Sync shop profile + receipt customization settings
            val shop = localShopCheck
            val remoteShopSnap = runCatching { shopRef.get().await() }.getOrNull()
            val remoteShopUpdated = remoteShopSnap?.getLong("updatedAt") ?: 0L
            if (shop != null && remoteShopSnap != null && remoteShopSnap.exists() && remoteShopUpdated > shop.updatedAt) {
                val pulledShop = shop.copy(
                    name = remoteShopSnap.getString("name")?.takeIf { it.isNotBlank() } ?: shop.name,
                    businessType = remoteShopSnap.getString("businessType") ?: shop.businessType,
                    address = remoteShopSnap.getString("address") ?: shop.address,
                    phone = remoteShopSnap.getString("phone") ?: shop.phone,
                    brn = remoteShopSnap.getString("brn") ?: shop.brn,
                    tin = remoteShopSnap.getString("tin") ?: shop.tin,
                    currency = remoteShopSnap.getString("currency")?.takeIf { it.isNotBlank() } ?: shop.currency,
                    timeZone = remoteShopSnap.getString("timeZone")?.takeIf { it.isNotBlank() } ?: shop.timeZone,
                    invoicePrefix = remoteShopSnap.getString("invoicePrefix")?.takeIf { it.isNotBlank() } ?: shop.invoicePrefix,
                    lastBillNumber = maxOf(shop.lastBillNumber, remoteShopSnap.getLong("lastBillNumber") ?: 0L),
                    taxEnabled = remoteShopSnap.getBoolean("taxEnabled") ?: shop.taxEnabled,
                    taxRate = remoteShopSnap.getDouble("taxRate") ?: shop.taxRate,
                    headerNote = remoteShopSnap.getString("headerNote") ?: shop.headerNote,
                    headerAlign = remoteShopSnap.getString("headerAlign") ?: shop.headerAlign,
                    logoSize = remoteShopSnap.getString("logoSize") ?: shop.logoSize,
                    receiptFontSize = remoteShopSnap.getString("receiptFontSize") ?: shop.receiptFontSize,
                    receiptFooter = remoteShopSnap.getString("receiptFooter") ?: shop.receiptFooter,
                    paperWidthMm = if (shop.paperWidthMm == 0) 0 else (remoteShopSnap.getLong("paperWidthMm")?.toInt()?.takeIf { it == 58 || it == 80 } ?: shop.paperWidthMm),
                    showLogo = remoteShopSnap.getBoolean("showLogo") ?: shop.showLogo,
                    showAddress = remoteShopSnap.getBoolean("showAddress") ?: shop.showAddress,
                    showPhone = remoteShopSnap.getBoolean("showPhone") ?: shop.showPhone,
                    showBrn = remoteShopSnap.getBoolean("showBrn") ?: shop.showBrn,
                    showTin = remoteShopSnap.getBoolean("showTin") ?: shop.showTin,
                    showDateTime = remoteShopSnap.getBoolean("showDateTime") ?: shop.showDateTime,
                    showCashier = remoteShopSnap.getBoolean("showCashier") ?: shop.showCashier,
                    showCustomer = remoteShopSnap.getBoolean("showCustomer") ?: shop.showCustomer,
                    showDiscounts = remoteShopSnap.getBoolean("showDiscounts") ?: shop.showDiscounts,
                    showPaymentBreakdown = remoteShopSnap.getBoolean("showPaymentBreakdown") ?: shop.showPaymentBreakdown,
                    showBarcode = remoteShopSnap.getBoolean("showBarcode") ?: shop.showBarcode,
                    showAppBranding = remoteShopSnap.getBoolean("showAppBranding") ?: shop.showAppBranding,
                    ownerUid = uid,
                    updatedAt = remoteShopUpdated,
                    syncStatus = SyncStatus.SYNCED
                )
                db.shopDao().upsert(pulledShop)
                count++
            } else if (shop != null && (shop.syncStatus == SyncStatus.PENDING || remoteShopSnap == null || !remoteShopSnap.exists())) {
                val safeAlign = if (shop.headerAlign == "LEFT") "LEFT" else "CENTER"
                val safeLogoSize = if (shop.logoSize in listOf("SMALL", "MEDIUM", "LARGE")) shop.logoSize else "MEDIUM"
                val safeFontSize = if (shop.receiptFontSize in listOf("COMPACT", "NORMAL", "LARGE")) shop.receiptFontSize else "NORMAL"
                val safePaper = if (com.lankapos.app.hardware.ThermalPrinter.resolveEffectiveReceiptWidthMm(shop) >= 80) 80 else 58
                shopRef.set(
                    mapOf(
                        "id" to remoteShopDocId, "name" to shop.name.ifBlank { "My BILLQIVA Shop" }.take(160), "businessType" to shop.businessType.take(100),
                        "address" to shop.address.take(400), "phone" to shop.phone.take(40), "brn" to shop.brn.take(80), "tin" to shop.tin.take(80),
                        "currency" to shop.currency.ifBlank { "LKR" }.take(10), "timeZone" to shop.timeZone.ifBlank { "Asia/Colombo" }.take(64),
                        "invoicePrefix" to shop.invoicePrefix.ifBlank { "INV" }.take(20),
                        "lastBillNumber" to shop.lastBillNumber.coerceAtLeast(0L), "taxEnabled" to shop.taxEnabled, "taxRate" to shop.taxRate.coerceIn(0.0, 100.0),
                        "headerNote" to shop.headerNote.take(200), "headerAlign" to safeAlign,
                        "logoSize" to safeLogoSize, "receiptFontSize" to safeFontSize,
                        "receiptFooter" to shop.receiptFooter.take(500), "paperWidthMm" to safePaper,
                        "showLogo" to shop.showLogo, "showAddress" to shop.showAddress, "showPhone" to shop.showPhone,
                        "showBrn" to shop.showBrn, "showTin" to shop.showTin, "showDateTime" to shop.showDateTime,
                        "showCashier" to shop.showCashier, "showCustomer" to shop.showCustomer,
                        "showDiscounts" to shop.showDiscounts, "showPaymentBreakdown" to shop.showPaymentBreakdown,
                        "showBarcode" to shop.showBarcode, "showAppBranding" to shop.showAppBranding,
                        "ownerUid" to uid, "updatedAt" to shop.updatedAt.coerceAtLeast(0L)
                    ),
                    SetOptions.merge()
                ).await()
                db.shopDao().upsert(shop.copy(syncStatus = SyncStatus.SYNCED))
                count++
            }

            // 2. Push pending products in bounded 400-row streaming chunks (zero OOM even for 50k pending items!)
            while (true) {
                val chunk = db.productDao().getPendingSyncChunk(shopId, 400)
                if (chunk.isEmpty()) break
                val batch = fs.batch()
                chunk.forEach { p ->
                    batch.set(
                        shopRef.collection("products").document(p.id),
                        mapOf(
                            "id" to p.id, "shopId" to remoteShopDocId, "ownerUid" to uid,
                            "name" to p.name.ifBlank { "Item" }.take(200), "barcode" to p.barcode.take(128), "extraBarcodes" to p.extraBarcodes.take(1000),
                            "sku" to p.sku.take(128), "category" to p.category.take(100), "brand" to p.brand.take(100), "unit" to p.unit.take(40),
                            "purchasePriceCents" to p.purchasePriceCents.coerceAtLeast(0L), "sellingPriceCents" to p.sellingPriceCents.coerceAtLeast(0L),
                            "wholesalePriceCents" to p.wholesalePriceCents.coerceAtLeast(0L), "wholesaleMinQty" to p.wholesaleMinQty.coerceAtLeast(0.0),
                            "stockQty" to p.stockQty.coerceIn(-100_000_000.0, 100_000_000.0), "minStock" to p.minStock.coerceAtLeast(0.0), "soldCount" to p.soldCount.coerceAtLeast(0.0),
                            "batchNumber" to p.batchNumber.take(100), "expiryDateMillis" to p.expiryDateMillis,
                            "isFavorite" to p.isFavorite,
                            "isDeleted" to p.isDeleted, "updatedAt" to p.updatedAt.coerceAtLeast(0L)
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.productDao().markSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 3. Push pending customers
            db.partyDao().getPendingCustomers(shopId).chunked(300).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { c ->
                    batch.set(
                        shopRef.collection("customers").document(c.id),
                        mapOf(
                            "id" to c.id, "shopId" to remoteShopDocId, "ownerUid" to uid,
                            "name" to c.name.ifBlank { "Customer" }.take(160), "phone" to c.phone.take(40), "address" to c.address.take(400),
                            "creditLimitCents" to c.creditLimitCents.coerceAtLeast(0L), "discountPercent" to c.discountPercent.coerceIn(0.0, 100.0),
                            "totalPurchasesCents" to c.totalPurchasesCents.coerceAtLeast(0L), "totalPaidCents" to c.totalPaidCents.coerceAtLeast(0L),
                            "outstandingCents" to c.outstandingCents.coerceAtLeast(0L), "isDeleted" to c.isDeleted, "updatedAt" to c.updatedAt.coerceAtLeast(0L)
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.partyDao().markCustomersSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 4. Push pending sales (including full itemized unit prices & totals via SaleItemsCodec)
            db.saleDao().getPendingSales(shopId).chunked(200).forEach { chunk ->
                val batch = fs.batch()
                for (s in chunk) {
                    val safeGrand = s.grandTotalCents.coerceAtLeast(0L)
                    val safeCreated = s.createdAt.coerceAtLeast(0L)
                    val localLines = db.saleDao().getSaleItems(s.id)
                    val encodedNotes = if (localLines.isNotEmpty()) {
                        com.lankapos.app.core.SaleItemsCodec.encodeItemsToNote(localLines)
                    } else {
                        s.notes
                    }
                    batch.set(
                        shopRef.collection("sales").document(s.id),
                        mapOf(
                            "id" to s.id, "shopId" to remoteShopDocId, "ownerUid" to uid,
                            "invoiceNumber" to s.invoiceNumber.ifBlank { s.id }.take(64), "status" to s.status,
                            "customerId" to s.customerId.take(128), "customerName" to s.customerName.take(160),
                            "cashierName" to s.cashierName.take(120), "branchName" to s.branchName.take(120),
                            "subtotalCents" to s.subtotalCents.coerceAtLeast(0L), "itemDiscountCents" to s.itemDiscountCents.coerceAtLeast(0L),
                            "billDiscountCents" to s.billDiscountCents.coerceAtLeast(0L), "taxCents" to s.taxCents.coerceAtLeast(0L),
                            "grandTotalCents" to safeGrand, "totalCostCents" to s.totalCostCents.coerceAtLeast(0L),
                            "profitCents" to s.profitCents, "returnedTotalCents" to s.returnedTotalCents.coerceIn(0L, safeGrand),
                            "paymentMethod" to s.paymentMethod, "cashPaidCents" to s.cashPaidCents.coerceAtLeast(0L),
                            "cardPaidCents" to s.cardPaidCents.coerceAtLeast(0L), "bankPaidCents" to s.bankPaidCents.coerceAtLeast(0L),
                            "paidAmountCents" to s.paidAmountCents.coerceIn(0L, safeGrand), "creditAmountCents" to s.creditAmountCents.coerceIn(0L, safeGrand),
                            "changeAmountCents" to s.changeAmountCents.coerceAtLeast(0L), "notes" to encodedNotes.take(1000),
                            "createdAt" to safeCreated, "updatedAt" to s.updatedAt.coerceAtLeast(safeCreated)
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.saleDao().markSalesSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 5. Push pending expenses
            val allowedExpCats = setOf("RENT", "UTILITIES", "SALARY", "TRANSPORT", "SUPPLIES", "MAINTENANCE", "OTHER")
            db.expenseAndDrawerDao().getPendingExpenses(shopId).chunked(250).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { e ->
                    batch.set(
                        shopRef.collection("expenses").document(e.id),
                        mapOf(
                            "id" to e.id, "shopId" to remoteShopDocId, "ownerUid" to uid,
                            "category" to if (e.category in allowedExpCats) e.category else "OTHER", "description" to e.description.take(500),
                            "amountCents" to e.amountCents.coerceAtLeast(0L), "deductFromDrawer" to e.deductFromDrawer,
                            "actorName" to e.actorName.take(120), "createdAt" to e.createdAt.coerceAtLeast(0L)
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.expenseAndDrawerDao().markExpensesSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 5b. Push pending suppliers
            db.partyDao().getPendingSuppliers(shopId).chunked(300).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { sup ->
                    batch.set(
                        shopRef.collection("suppliers").document(sup.id),
                        mapOf(
                            "id" to sup.id, "shopId" to remoteShopDocId, "ownerUid" to uid,
                            "name" to sup.name.ifBlank { "Supplier" }.take(160), "phone" to sup.phone.take(40), "address" to sup.address.take(400),
                            "totalPurchasedCents" to sup.totalPurchasedCents.coerceAtLeast(0L),
                            "totalPaidCents" to sup.totalPaidCents.coerceAtLeast(0L),
                            "outstandingCents" to sup.outstandingCents.coerceAtLeast(0L),
                            "isDeleted" to sup.isDeleted, "updatedAt" to sup.updatedAt.coerceAtLeast(0L)
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.partyDao().markSuppliersSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 6. INCREMENTAL DELTA PULL for products, customers, sales, expenses & suppliers (paginated 500 docs at a time!)
            // Apply a 5-minute clock-skew safety overlap so records created on another device/PC with slight clock drift are NEVER skipped.
            val skewOverlapMs = 5L * 60L * 1000L
            fun safePullStart(saved: Long, localEmpty: Boolean): Long =
                if (saved <= 0L || localEmpty) 0L else (saved - skewOverlapMs).coerceAtLeast(0L)
            val (savedProdCursor, savedCustCursor) = prefs.getDeltaPullCursors(uid, shopId)
            val (savedSaleCursor, savedExpCursor, savedSupCursor) = prefs.getExtendedPullCursors(uid, shopId)
            val prevProdCursor = safePullStart(savedProdCursor, db.productDao().getProductCountNow(shopId) == 0)
            val prevCustCursor = safePullStart(savedCustCursor, db.partyDao().getCustomerCountNow(shopId) == 0)
            val prevSaleCursor = safePullStart(savedSaleCursor, db.saleDao().getSalesCountNow(shopId) == 0)
            val prevExpCursor = safePullStart(savedExpCursor, db.expenseAndDrawerDao().getExpenseCountNow(shopId) == 0)
            val prevSupCursor = safePullStart(savedSupCursor, false)

            var maxProdUpdated = prevProdCursor
            var prodCursor = prevProdCursor
            while (true) {
                val pageSnap = shopRef.collection("products")
                    .whereGreaterThan("updatedAt", prodCursor)
                    .orderBy("updatedAt", Query.Direction.ASCENDING)
                    .limit(500)
                    .get()
                    .await()
                if (pageSnap.isEmpty) break
                val docIds = pageSnap.documents.map { it.id }
                val existingMap = docIds.chunked(400).flatMap { db.productDao().getByIds(it) }.associateBy { it.id }
                val toUpsert = mutableListOf<ProductEntity>()
                for (doc in pageSnap.documents) {
                    val rUpdated = doc.getLong("updatedAt") ?: 0L
                    if (rUpdated > maxProdUpdated) maxProdUpdated = rUpdated
                    val existing = existingMap[doc.id]
                    if (existing == null || rUpdated > existing.updatedAt) {
                        toUpsert.add(
                            ProductEntity(
                                id = doc.getString("id") ?: doc.id,
                                shopId = shopId,
                                name = doc.getString("name").orEmpty(),
                                barcode = doc.getString("barcode").orEmpty(),
                                extraBarcodes = doc.getString("extraBarcodes").orEmpty(),
                                sku = doc.getString("sku").orEmpty(),
                                category = doc.getString("category") ?: "General",
                                brand = doc.getString("brand").orEmpty(),
                                unit = doc.getString("unit") ?: "pcs",
                                purchasePriceCents = doc.getLong("purchasePriceCents") ?: 0L,
                                sellingPriceCents = doc.getLong("sellingPriceCents") ?: 0L,
                                wholesalePriceCents = doc.getLong("wholesalePriceCents") ?: 0L,
                                wholesaleMinQty = doc.getDouble("wholesaleMinQty") ?: 0.0,
                                stockQty = doc.getDouble("stockQty") ?: 0.0,
                                minStock = doc.getDouble("minStock") ?: 5.0,
                                soldCount = doc.getDouble("soldCount") ?: 0.0,
                                batchNumber = doc.getString("batchNumber").orEmpty(),
                                expiryDateMillis = doc.getLong("expiryDateMillis"),
                                imagePath = existing?.imagePath.orEmpty(),
                                isFavorite = doc.getBoolean("isFavorite") ?: existing?.isFavorite ?: false,
                                isDeleted = doc.getBoolean("isDeleted") ?: false,
                                updatedAt = rUpdated,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                    }
                }
                if (toUpsert.isNotEmpty()) {
                    toUpsert.chunked(400).forEach { db.productDao().upsertAll(it) }
                    count += toUpsert.size
                }
                if (pageSnap.size() < 500 || maxProdUpdated <= prodCursor) break
                prodCursor = maxProdUpdated
            }

            var maxCustUpdated = prevCustCursor
            var custCursor = prevCustCursor
            while (true) {
                val custSnap = shopRef.collection("customers")
                    .whereGreaterThan("updatedAt", custCursor)
                    .orderBy("updatedAt", Query.Direction.ASCENDING)
                    .limit(500)
                    .get()
                    .await()
                if (custSnap.isEmpty) break
                for (doc in custSnap.documents) {
                    val rUpdated = doc.getLong("updatedAt") ?: 0L
                    if (rUpdated > maxCustUpdated) maxCustUpdated = rUpdated
                    val existing = db.partyDao().getCustomer(doc.id)
                    if (existing == null || rUpdated > existing.updatedAt) {
                        db.partyDao().upsertCustomer(
                            CustomerEntity(
                                id = doc.getString("id") ?: doc.id,
                                shopId = shopId,
                                name = doc.getString("name").orEmpty(),
                                phone = doc.getString("phone").orEmpty(),
                                address = doc.getString("address").orEmpty(),
                                creditLimitCents = doc.getLong("creditLimitCents") ?: 0L,
                                discountPercent = doc.getDouble("discountPercent") ?: 0.0,
                                totalPurchasesCents = doc.getLong("totalPurchasesCents") ?: 0L,
                                totalPaidCents = doc.getLong("totalPaidCents") ?: 0L,
                                outstandingCents = doc.getLong("outstandingCents") ?: 0L,
                                isDeleted = doc.getBoolean("isDeleted") ?: false,
                                updatedAt = rUpdated,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                        count++
                    }
                }
                if (custSnap.size() < 500 || maxCustUpdated <= custCursor) break
                custCursor = maxCustUpdated
            }

            // 7. Delta pull sales (same Gmail across devices shows identical bills, items, revenue & 7-day charts!)
            var maxSaleUpdated = prevSaleCursor
            var saleCursor = prevSaleCursor
            var cachedProductsForSales: List<ProductEntity>? = null
            while (true) {
                val saleSnap = shopRef.collection("sales")
                    .whereGreaterThan("updatedAt", saleCursor)
                    .orderBy("updatedAt", Query.Direction.ASCENDING)
                    .limit(500)
                    .get()
                    .await()
                if (saleSnap.isEmpty) break
                for (doc in saleSnap.documents) {
                    val rUpdated = doc.getLong("updatedAt") ?: doc.getLong("createdAt") ?: 0L
                    if (rUpdated > maxSaleUpdated) maxSaleUpdated = rUpdated
                    val saleId = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                    val existing = db.saleDao().getSale(saleId)
                    val notesStr = doc.getString("notes").orEmpty()
                    val grand = (doc.getLong("grandTotalCents") ?: 0L).coerceAtLeast(0L)
                    val subCents = (doc.getLong("subtotalCents") ?: grand).coerceAtLeast(0L)
                    if (existing == null || rUpdated > existing.updatedAt) {
                        var invNo = doc.getString("invoiceNumber")?.takeIf { it.isNotBlank() } ?: saleId
                        val collision = db.saleDao().getSaleByInvoice(shopId, invNo)
                        if (collision != null && collision.id != saleId) {
                            invNo = "${invNo}-${saleId.takeLast(4)}"
                        }
                        val created = doc.getLong("createdAt") ?: rUpdated
                        runCatching {
                            db.saleDao().insertSale(
                                SaleEntity(
                                    id = saleId,
                                    shopId = shopId,
                                    branchId = existing?.branchId ?: "main_$shopId",
                                    branchName = doc.getString("branchName")?.takeIf { it.isNotBlank() } ?: "Main Branch",
                                    invoiceNumber = invNo,
                                    status = doc.getString("status")?.takeIf { it.isNotBlank() } ?: "COMPLETED",
                                    customerId = doc.getString("customerId").orEmpty(),
                                    customerName = doc.getString("customerName").orEmpty(),
                                    cashierName = doc.getString("cashierName")?.takeIf { it.isNotBlank() } ?: "Owner",
                                    subtotalCents = subCents,
                                    itemDiscountCents = (doc.getLong("itemDiscountCents") ?: 0L).coerceAtLeast(0L),
                                    billDiscountCents = (doc.getLong("billDiscountCents") ?: 0L).coerceAtLeast(0L),
                                    taxCents = (doc.getLong("taxCents") ?: 0L).coerceAtLeast(0L),
                                    grandTotalCents = grand,
                                    totalCostCents = (doc.getLong("totalCostCents") ?: 0L).coerceAtLeast(0L),
                                    profitCents = doc.getLong("profitCents") ?: 0L,
                                    returnedTotalCents = (doc.getLong("returnedTotalCents") ?: 0L).coerceIn(0L, grand),
                                    paymentMethod = doc.getString("paymentMethod")?.takeIf { it.isNotBlank() } ?: "CASH",
                                    cashPaidCents = (doc.getLong("cashPaidCents") ?: 0L).coerceAtLeast(0L),
                                    cardPaidCents = (doc.getLong("cardPaidCents") ?: 0L).coerceAtLeast(0L),
                                    bankPaidCents = (doc.getLong("bankPaidCents") ?: 0L).coerceAtLeast(0L),
                                    paidAmountCents = (doc.getLong("paidAmountCents") ?: grand).coerceIn(0L, grand),
                                    creditAmountCents = (doc.getLong("creditAmountCents") ?: 0L).coerceIn(0L, grand),
                                    changeAmountCents = (doc.getLong("changeAmountCents") ?: 0L).coerceAtLeast(0L),
                                    notes = notesStr,
                                    createdAt = created,
                                    updatedAt = maxOf(rUpdated, created),
                                    syncStatus = SyncStatus.SYNCED
                                )
                            )
                            count++
                        }
                    }
                    // Ensure sale_items exist locally for every pulled sale so Receipts & Reprints always show itemized lines!
                    if (notesStr.isNotBlank() && db.saleDao().getSaleItems(saleId).isEmpty()) {
                        val prods = cachedProductsForSales ?: db.productDao().getAllNow(shopId).also { cachedProductsForSales = it }
                        val parsedItems = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
                            saleId = saleId,
                            shopId = shopId,
                            notes = notesStr,
                            products = prods,
                            expectedSubtotalCents = subCents
                        )
                        if (parsedItems.isNotEmpty()) {
                            runCatching { db.saleDao().insertSaleItems(parsedItems) }
                        }
                    }
                }
                if (saleSnap.size() < 500 || maxSaleUpdated <= saleCursor) break
                saleCursor = maxSaleUpdated
            }

            // 8. Delta pull expenses
            var maxExpCreated = prevExpCursor
            var expCursor = prevExpCursor
            while (true) {
                val expSnap = shopRef.collection("expenses")
                    .whereGreaterThan("createdAt", expCursor)
                    .orderBy("createdAt", Query.Direction.ASCENDING)
                    .limit(500)
                    .get()
                    .await()
                if (expSnap.isEmpty) break
                for (doc in expSnap.documents) {
                    val rCreated = doc.getLong("createdAt") ?: 0L
                    if (rCreated > maxExpCreated) maxExpCreated = rCreated
                    val expId = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                    if (db.expenseAndDrawerDao().getExpense(expId) == null) {
                        db.expenseAndDrawerDao().insertExpense(
                            ExpenseEntity(
                                id = expId,
                                shopId = shopId,
                                branchId = "main_$shopId",
                                category = doc.getString("category")?.takeIf { it.isNotBlank() } ?: "OTHER",
                                description = doc.getString("description").orEmpty(),
                                amountCents = (doc.getLong("amountCents") ?: 0L).coerceAtLeast(0L),
                                deductFromDrawer = doc.getBoolean("deductFromDrawer") ?: true,
                                actorName = doc.getString("actorName")?.takeIf { it.isNotBlank() } ?: "Owner",
                                createdAt = rCreated,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                        count++
                    }
                }
                if (expSnap.size() < 500 || maxExpCreated <= expCursor) break
                expCursor = maxExpCreated
            }

            // 9. Delta pull suppliers
            var maxSupUpdated = prevSupCursor
            var supCursor = prevSupCursor
            while (true) {
                val supSnap = shopRef.collection("suppliers")
                    .whereGreaterThan("updatedAt", supCursor)
                    .orderBy("updatedAt", Query.Direction.ASCENDING)
                    .limit(500)
                    .get()
                    .await()
                if (supSnap.isEmpty) break
                for (doc in supSnap.documents) {
                    val rUpdated = doc.getLong("updatedAt") ?: 0L
                    if (rUpdated > maxSupUpdated) maxSupUpdated = rUpdated
                    val supId = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                    val existing = db.partyDao().getSupplier(supId)
                    if (existing == null || rUpdated > existing.updatedAt) {
                        db.partyDao().upsertSupplier(
                            SupplierEntity(
                                id = supId,
                                shopId = shopId,
                                name = doc.getString("name").orEmpty(),
                                phone = doc.getString("phone").orEmpty(),
                                address = doc.getString("address").orEmpty(),
                                totalPurchasedCents = (doc.getLong("totalPurchasedCents") ?: 0L).coerceAtLeast(0L),
                                totalPaidCents = (doc.getLong("totalPaidCents") ?: 0L).coerceAtLeast(0L),
                                outstandingCents = (doc.getLong("outstandingCents") ?: 0L).coerceAtLeast(0L),
                                isDeleted = doc.getBoolean("isDeleted") ?: false,
                                updatedAt = rUpdated,
                                syncStatus = SyncStatus.SYNCED
                            )
                        )
                        count++
                    }
                }
                if (supSnap.size() < 500 || maxSupUpdated <= supCursor) break
                supCursor = maxSupUpdated
            }

            if (
                maxProdUpdated != savedProdCursor ||
                maxCustUpdated != savedCustCursor ||
                maxSaleUpdated != savedSaleCursor ||
                maxExpCreated != savedExpCursor ||
                maxSupUpdated != savedSupCursor
            ) {
                prefs.saveDeltaPullCursors(
                    uid = uid,
                    shopId = shopId,
                    productPullMs = maxProdUpdated,
                    customerPullMs = maxCustUpdated,
                    salePullMs = maxSaleUpdated,
                    expensePullMs = maxExpCreated,
                    supplierPullMs = maxSupUpdated
                )
            }

            val queue = db.auditAndSyncDao().getPendingRecords()
            if (queue.isNotEmpty()) db.auditAndSyncDao().clearRecords(queue.map { it.id })

            _state.value = CloudSyncState.Idle
            Result.success(count)
        } catch (e: Exception) {
            _state.value = CloudSyncState.Error(e.localizedMessage ?: "Sync failed")
            Result.failure(e)
        }
    }
}
