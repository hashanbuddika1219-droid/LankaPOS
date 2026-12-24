package com.lankapos.app.data.cloud

import android.content.Context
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
 * Full offline-first Firestore bidirectional sync engine.
 * - Push: uploads pending shops (including receipt customizer prefs), products, customers,
 *   sales, and expenses idempotently using stable UUID doc IDs.
 * - Pull: pulls newer cloud products & customers down on demand (LWW by updatedAt) so a shop
 *   owner can safely move to a new Android phone without losing inventory or customer dues!
 */
class CloudSyncEngine(
    private val context: Context,
    private val db: LankaPosDatabase
) {
    private val _state = MutableStateFlow<CloudSyncState>(
        if (FirebaseBootstrap.isConfigured(context)) CloudSyncState.Idle else CloudSyncState.LocalOnly
    )
    val state: StateFlow<CloudSyncState> = _state.asStateFlow()

    suspend fun syncNow(shopId: String): Result<Int> = withContext(Dispatchers.IO) {
        val auth = FirebaseBootstrap.authOrNull(context)
        val fs = FirebaseBootstrap.firestoreOrNull(context)
        if (auth == null || fs == null) {
            _state.value = CloudSyncState.LocalOnly
            return@withContext Result.failure(IllegalStateException("Add google-services.json for package com.lankapos.app to enable Firebase Cloud Sync."))
        }
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            _state.value = CloudSyncState.Idle
            return@withContext Result.failure(IllegalStateException("Sign in under More → Cloud Account & Sync first."))
        }
        _state.value = CloudSyncState.Syncing("Syncing local & cloud data...")
        try {
            var count = 0
            val shopRef = fs.collection("users").document(uid).collection("shops").document(shopId)

            // 1. Push shop profile + receipt customization settings
            val shop = db.shopDao().getShop(shopId)
            if (shop != null && shop.syncStatus == SyncStatus.PENDING) {
                shopRef.set(
                    mapOf(
                        "id" to shop.id, "name" to shop.name, "businessType" to shop.businessType,
                        "address" to shop.address, "phone" to shop.phone, "brn" to shop.brn, "tin" to shop.tin,
                        "currency" to shop.currency, "timeZone" to shop.timeZone, "invoicePrefix" to shop.invoicePrefix,
                        "lastBillNumber" to shop.lastBillNumber, "taxEnabled" to shop.taxEnabled, "taxRate" to shop.taxRate,
                        "headerNote" to shop.headerNote, "headerAlign" to shop.headerAlign,
                        "logoSize" to shop.logoSize, "receiptFontSize" to shop.receiptFontSize,
                        "receiptFooter" to shop.receiptFooter, "paperWidthMm" to shop.paperWidthMm,
                        "showLogo" to shop.showLogo, "showAddress" to shop.showAddress, "showPhone" to shop.showPhone,
                        "showBrn" to shop.showBrn, "showTin" to shop.showTin, "showDateTime" to shop.showDateTime,
                        "showCashier" to shop.showCashier, "showCustomer" to shop.showCustomer,
                        "showDiscounts" to shop.showDiscounts, "showPaymentBreakdown" to shop.showPaymentBreakdown,
                        "showBarcode" to shop.showBarcode, "showAppBranding" to shop.showAppBranding,
                        "ownerUid" to uid, "updatedAt" to shop.updatedAt
                    ),
                    SetOptions.merge()
                ).await()
                db.shopDao().upsert(shop.copy(syncStatus = SyncStatus.SYNCED))
                count++
            }

            // 2. Push pending products
            db.productDao().getPendingSync(shopId).chunked(200).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { p ->
                    batch.set(
                        shopRef.collection("products").document(p.id),
                        mapOf(
                            "id" to p.id, "shopId" to p.shopId, "ownerUid" to uid,
                            "name" to p.name, "barcode" to p.barcode, "extraBarcodes" to p.extraBarcodes,
                            "sku" to p.sku, "category" to p.category, "brand" to p.brand, "unit" to p.unit,
                            "purchasePriceCents" to p.purchasePriceCents, "sellingPriceCents" to p.sellingPriceCents,
                            "wholesalePriceCents" to p.wholesalePriceCents, "wholesaleMinQty" to p.wholesaleMinQty,
                            "stockQty" to p.stockQty, "minStock" to p.minStock, "soldCount" to p.soldCount,
                            "batchNumber" to p.batchNumber, "expiryDateMillis" to p.expiryDateMillis,
                            "isDeleted" to p.isDeleted, "updatedAt" to p.updatedAt
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.productDao().markSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 3. Push pending customers
            db.partyDao().getPendingCustomers(shopId).chunked(200).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { c ->
                    batch.set(
                        shopRef.collection("customers").document(c.id),
                        mapOf(
                            "id" to c.id, "shopId" to c.shopId, "ownerUid" to uid,
                            "name" to c.name, "phone" to c.phone, "address" to c.address,
                            "creditLimitCents" to c.creditLimitCents, "discountPercent" to c.discountPercent,
                            "totalPurchasesCents" to c.totalPurchasesCents, "totalPaidCents" to c.totalPaidCents,
                            "outstandingCents" to c.outstandingCents, "isDeleted" to c.isDeleted, "updatedAt" to c.updatedAt
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.partyDao().markCustomersSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 4. Push pending sales
            db.saleDao().getPendingSales(shopId).chunked(150).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { s ->
                    batch.set(
                        shopRef.collection("sales").document(s.id),
                        mapOf(
                            "id" to s.id, "shopId" to s.shopId, "ownerUid" to uid,
                            "invoiceNumber" to s.invoiceNumber, "status" to s.status,
                            "customerId" to s.customerId, "customerName" to s.customerName,
                            "cashierName" to s.cashierName, "branchName" to s.branchName,
                            "subtotalCents" to s.subtotalCents, "itemDiscountCents" to s.itemDiscountCents,
                            "billDiscountCents" to s.billDiscountCents, "taxCents" to s.taxCents,
                            "grandTotalCents" to s.grandTotalCents, "totalCostCents" to s.totalCostCents,
                            "profitCents" to s.profitCents, "returnedTotalCents" to s.returnedTotalCents,
                            "paymentMethod" to s.paymentMethod, "cashPaidCents" to s.cashPaidCents,
                            "cardPaidCents" to s.cardPaidCents, "bankPaidCents" to s.bankPaidCents,
                            "paidAmountCents" to s.paidAmountCents, "creditAmountCents" to s.creditAmountCents,
                            "changeAmountCents" to s.changeAmountCents, "notes" to s.notes,
                            "createdAt" to s.createdAt, "updatedAt" to s.updatedAt
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.saleDao().markSalesSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 5. Push pending expenses
            db.expenseAndDrawerDao().getPendingExpenses(shopId).chunked(200).forEach { chunk ->
                val batch = fs.batch()
                chunk.forEach { e ->
                    batch.set(
                        shopRef.collection("expenses").document(e.id),
                        mapOf(
                            "id" to e.id, "shopId" to e.shopId, "ownerUid" to uid,
                            "category" to e.category, "description" to e.description,
                            "amountCents" to e.amountCents, "deductFromDrawer" to e.deductFromDrawer,
                            "actorName" to e.actorName, "createdAt" to e.createdAt
                        ),
                        SetOptions.merge()
                    )
                }
                batch.commit().await()
                db.expenseAndDrawerDao().markExpensesSynced(chunk.map { it.id })
                count += chunk.size
            }

            // 6. Pull newer cloud products & customers (multi-device restore, LWW by updatedAt)
            val remoteProducts = shopRef.collection("products").get().await()
            val localProdMap = db.productDao().getAllNow(shopId).associateBy { it.id }
            val pulledProds = mutableListOf<ProductEntity>()
            for (doc in remoteProducts.documents) {
                val rUpdated = doc.getLong("updatedAt") ?: 0L
                val existing = localProdMap[doc.id]
                if (existing == null || rUpdated > existing.updatedAt) {
                    pulledProds.add(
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
                            isDeleted = doc.getBoolean("isDeleted") ?: false,
                            updatedAt = rUpdated,
                            syncStatus = SyncStatus.SYNCED
                        )
                    )
                }
            }
            if (pulledProds.isNotEmpty()) {
                db.productDao().upsertAll(pulledProds)
                count += pulledProds.size
            }

            val remoteCusts = shopRef.collection("customers").get().await()
            for (doc in remoteCusts.documents) {
                val rUpdated = doc.getLong("updatedAt") ?: 0L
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
