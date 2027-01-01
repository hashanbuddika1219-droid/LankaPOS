package com.lankapos.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ShopDao {
    @Query("SELECT * FROM shops ORDER BY updatedAt ASC")
    fun observeShops(): Flow<List<ShopEntity>>

    @Query("SELECT * FROM shops WHERE ownerUid = :ownerUid ORDER BY updatedAt ASC")
    fun observeShopsForOwner(ownerUid: String): Flow<List<ShopEntity>>

    @Query("SELECT * FROM shops ORDER BY updatedAt ASC")
    suspend fun getAllShopsNow(): List<ShopEntity>

    @Query("SELECT * FROM shops WHERE ownerUid = :ownerUid ORDER BY updatedAt ASC")
    suspend fun getShopsForOwner(ownerUid: String): List<ShopEntity>

    @Query("UPDATE shops SET ownerUid = :ownerUid, syncStatus = 'PENDING' WHERE ownerUid = ''")
    suspend fun claimUnownedShops(ownerUid: String)

    @Query("UPDATE shops SET ownerUid = :ownerUid, syncStatus = 'PENDING' WHERE id = :shopId")
    suspend fun reassignShopOwner(shopId: String, ownerUid: String)

    @Query("DELETE FROM shops WHERE id = :shopId")
    suspend fun deleteShopById(shopId: String)

    @Query("DELETE FROM branches WHERE shopId = :shopId")
    suspend fun deleteBranchesByShop(shopId: String)

    @Query("DELETE FROM staff WHERE shopId = :shopId")
    suspend fun deleteStaffByShop(shopId: String)

    @Query("DELETE FROM products WHERE shopId = :shopId")
    suspend fun deleteProductsByShop(shopId: String)

    @Query("DELETE FROM product_batches WHERE shopId = :shopId")
    suspend fun deleteBatchesByShop(shopId: String)

    @Query("DELETE FROM stock_movements WHERE shopId = :shopId")
    suspend fun deleteMovementsByShop(shopId: String)

    @Query("DELETE FROM stock_transfers WHERE shopId = :shopId")
    suspend fun deleteTransfersByShop(shopId: String)

    @Query("DELETE FROM customers WHERE shopId = :shopId")
    suspend fun deleteCustomersByShop(shopId: String)

    @Query("DELETE FROM suppliers WHERE shopId = :shopId")
    suspend fun deleteSuppliersByShop(shopId: String)

    @Query("DELETE FROM ledger_entries WHERE shopId = :shopId")
    suspend fun deleteLedgerByShop(shopId: String)

    @Query("DELETE FROM sales WHERE shopId = :shopId")
    suspend fun deleteSalesByShop(shopId: String)

    @Query("DELETE FROM sale_items WHERE shopId = :shopId")
    suspend fun deleteSaleItemsByShop(shopId: String)

    @Query("DELETE FROM payments WHERE shopId = :shopId")
    suspend fun deletePaymentsByShop(shopId: String)

    @Query("DELETE FROM held_bills WHERE shopId = :shopId")
    suspend fun deleteHeldBillsByShop(shopId: String)

    @Query("DELETE FROM purchases WHERE shopId = :shopId")
    suspend fun deletePurchasesByShop(shopId: String)

    @Query("DELETE FROM purchase_items WHERE shopId = :shopId")
    suspend fun deletePurchaseItemsByShop(shopId: String)

    @Query("DELETE FROM expenses WHERE shopId = :shopId")
    suspend fun deleteExpensesByShop(shopId: String)

    @Query("DELETE FROM cash_drawer_sessions WHERE shopId = :shopId")
    suspend fun deleteDrawerSessionsByShop(shopId: String)

    @Query("DELETE FROM cash_drawer_entries WHERE shopId = :shopId")
    suspend fun deleteDrawerEntriesByShop(shopId: String)

    @Query("DELETE FROM returns WHERE shopId = :shopId")
    suspend fun deleteReturnsByShop(shopId: String)

    @Query("DELETE FROM audit_logs WHERE shopId = :shopId")
    suspend fun deleteAuditLogsByShop(shopId: String)

    @Query("DELETE FROM tuition_classes WHERE shopId = :shopId")
    suspend fun deleteTuitionClassesByShop(shopId: String)

    @Query("DELETE FROM tuition_students WHERE shopId = :shopId")
    suspend fun deleteTuitionStudentsByShop(shopId: String)

    @Query("DELETE FROM tuition_attendance WHERE shopId = :shopId")
    suspend fun deleteTuitionAttendanceByShop(shopId: String)

    @Query("DELETE FROM tuition_fee_payments WHERE shopId = :shopId")
    suspend fun deleteTuitionFeesByShop(shopId: String)

    @Transaction
    suspend fun deleteShopAndAllLocalData(shopId: String) {
        deleteTuitionFeesByShop(shopId)
        deleteTuitionAttendanceByShop(shopId)
        deleteTuitionStudentsByShop(shopId)
        deleteTuitionClassesByShop(shopId)
        deleteAuditLogsByShop(shopId)
        deleteReturnsByShop(shopId)
        deleteDrawerEntriesByShop(shopId)
        deleteDrawerSessionsByShop(shopId)
        deleteExpensesByShop(shopId)
        deletePurchaseItemsByShop(shopId)
        deletePurchasesByShop(shopId)
        deleteHeldBillsByShop(shopId)
        deletePaymentsByShop(shopId)
        deleteSaleItemsByShop(shopId)
        deleteSalesByShop(shopId)
        deleteLedgerByShop(shopId)
        deleteSuppliersByShop(shopId)
        deleteCustomersByShop(shopId)
        deleteTransfersByShop(shopId)
        deleteMovementsByShop(shopId)
        deleteBatchesByShop(shopId)
        deleteProductsByShop(shopId)
        deleteStaffByShop(shopId)
        deleteBranchesByShop(shopId)
        deleteShopById(shopId)
    }

    @Query("SELECT * FROM shops WHERE id = :shopId LIMIT 1")
    suspend fun getShop(shopId: String): ShopEntity?

    @Query("SELECT * FROM shops WHERE id = :shopId LIMIT 1")
    fun observeShop(shopId: String): Flow<ShopEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shop: ShopEntity)

    @Query("UPDATE shops SET lastBillNumber = lastBillNumber + 1, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :shopId")
    suspend fun incrementBillNumber(shopId: String, now: Long)
}

@Dao
interface BranchDao {
    @Query("SELECT * FROM branches WHERE shopId = :shopId ORDER BY isDefault DESC, name ASC")
    fun observeBranches(shopId: String): Flow<List<BranchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(branch: BranchEntity)

    @Query("DELETE FROM branches WHERE id = :id AND isDefault = 0")
    suspend fun deleteNonDefault(id: String)
}

@Dao
interface StaffDao {
    @Query("SELECT * FROM staff WHERE shopId = :shopId ORDER BY name ASC")
    fun observeStaff(shopId: String): Flow<List<StaffEntity>>

    @Query("SELECT * FROM staff WHERE shopId = :shopId AND active = 1")
    suspend fun getActiveStaff(shopId: String): List<StaffEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: StaffEntity)

    @Query("DELETE FROM staff WHERE id = :id")
    suspend fun deleteById(id: String)
}

data class ProductStatsRow(
    val totalCount: Int = 0,
    val pinnedCount: Int = 0,
    val stockValueCents: Long = 0L,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val expiringCount: Int = 0,
    val expiredCount: Int = 0
)

@Dao
interface ProductDao {
    @Query("""
        SELECT
            COUNT(*) AS totalCount,
            COALESCE(SUM(CASE WHEN isFavorite = 1 THEN 1 ELSE 0 END), 0) AS pinnedCount,
            CAST(COALESCE(SUM(CASE WHEN stockQty > 0 THEN ROUND(stockQty * (CASE WHEN purchasePriceCents > 0 THEN purchasePriceCents ELSE sellingPriceCents END)) ELSE 0 END), 0) AS INTEGER) AS stockValueCents,
            COALESCE(SUM(CASE WHEN stockQty > 0 AND stockQty <= minStock THEN 1 ELSE 0 END), 0) AS lowStockCount,
            COALESCE(SUM(CASE WHEN stockQty <= 0 THEN 1 ELSE 0 END), 0) AS outOfStockCount,
            COALESCE(SUM(CASE WHEN expiryDateMillis IS NOT NULL AND expiryDateMillis >= :now AND expiryDateMillis <= :thirtyDays THEN 1 ELSE 0 END), 0) AS expiringCount,
            COALESCE(SUM(CASE WHEN expiryDateMillis IS NOT NULL AND expiryDateMillis > 0 AND expiryDateMillis < :now THEN 1 ELSE 0 END), 0) AS expiredCount
        FROM products
        WHERE shopId = :shopId AND isDeleted = 0
    """)
    fun observeProductStats(shopId: String, now: Long, thirtyDays: Long): Flow<ProductStatsRow>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:category = 'All' OR (:category = '★ Pinned' AND isFavorite = 1) OR category = :category)
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
        ORDER BY isFavorite DESC, soldCount DESC, name ASC
        LIMIT :limit
    """)
    fun observePosProductsPaged(shopId: String, category: String, q: String, limit: Int): Flow<List<ProductEntity>>

    @Query("""
        SELECT COUNT(*) FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:category = 'All' OR (:category = '★ Pinned' AND isFavorite = 1) OR category = :category)
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
    """)
    fun observePosProductsCount(shopId: String, category: String, q: String): Flow<Int>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0 AND isFavorite = 1
        ORDER BY soldCount DESC, name ASC
        LIMIT :limit
    """)
    fun observePinnedProducts(shopId: String, limit: Int = 30): Flow<List<ProductEntity>>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
          AND (
            :tab = 0
            OR (:tab = 1 AND stockQty > 0 AND stockQty <= minStock)
            OR (:tab = 2 AND stockQty <= 0)
            OR (:tab = 3 AND expiryDateMillis IS NOT NULL AND expiryDateMillis >= :now AND expiryDateMillis <= :thirtyDays)
            OR (:tab = 4 AND expiryDateMillis IS NOT NULL AND expiryDateMillis > 0 AND expiryDateMillis < :now)
            OR (:tab = 5 AND isFavorite = 1)
          )
        ORDER BY isFavorite DESC, name ASC
        LIMIT :limit
    """)
    fun observeInventoryProductsPaged(shopId: String, q: String, tab: Int, now: Long, thirtyDays: Long, limit: Int): Flow<List<ProductEntity>>

    @Query("""
        SELECT COUNT(*) FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
          AND (
            :tab = 0
            OR (:tab = 1 AND stockQty > 0 AND stockQty <= minStock)
            OR (:tab = 2 AND stockQty <= 0)
            OR (:tab = 3 AND expiryDateMillis IS NOT NULL AND expiryDateMillis >= :now AND expiryDateMillis <= :thirtyDays)
            OR (:tab = 4 AND expiryDateMillis IS NOT NULL AND expiryDateMillis > 0 AND expiryDateMillis < :now)
            OR (:tab = 5 AND isFavorite = 1)
          )
    """)
    fun observeInventoryProductsCount(shopId: String, q: String, tab: Int, now: Long, thirtyDays: Long): Flow<Int>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY isFavorite DESC, name ASC LIMIT :limit")
    fun observeTopProducts(shopId: String, limit: Int): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY isFavorite DESC, name ASC")
    fun observeAllProducts(shopId: String): Flow<List<ProductEntity>>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:category = 'All' OR (:category = '★ Pinned' AND isFavorite = 1) OR category = :category)
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' OR brand LIKE '%' || :q || '%')
        ORDER BY isFavorite DESC, soldCount DESC, name ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchPaged(shopId: String, q: String, category: String, limit: Int, offset: Int): List<ProductEntity>

    @Query("SELECT DISTINCT category FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY category ASC")
    fun observeCategories(shopId: String): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM products WHERE shopId = :shopId AND isDeleted = 0")
    fun observeProductCount(shopId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM products WHERE shopId = :shopId AND isDeleted = 0")
    suspend fun getProductCountNow(shopId: String): Int

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (barcode = :code COLLATE NOCASE OR sku = :code COLLATE NOCASE OR extraBarcodes LIKE '%' || :code || '%')
        LIMIT 5
    """)
    suspend fun findByBarcodeCandidates(shopId: String, code: String): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ProductEntity>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0")
    suspend fun getAllNow(shopId: String): List<ProductEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(product: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(products: List<ProductEntity>)

    @Query("UPDATE products SET isFavorite = :isFavorite, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, now: Long)

    @Query("UPDATE products SET stockQty = stockQty + :delta, soldCount = MAX(0, soldCount + :soldDelta), updatedAt = :now, syncStatus = 'PENDING' WHERE id = :productId")
    suspend fun adjustStock(productId: String, delta: Double, soldDelta: Double, now: Long)

    @Query("UPDATE products SET purchasePriceCents = :costCents, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :productId")
    suspend fun updatePurchasePrice(productId: String, costCents: Long, now: Long)

    @Query("UPDATE products SET isDeleted = 1, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)

    @Query("SELECT * FROM products WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingSync(shopId: String): List<ProductEntity>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND syncStatus = 'PENDING' LIMIT :limit")
    suspend fun getPendingSyncChunk(shopId: String, limit: Int): List<ProductEntity>

    @Query("UPDATE products SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)
}

@Dao
interface BatchDao {
    @Query("SELECT * FROM product_batches WHERE shopId = :shopId ORDER BY COALESCE(expiryDateMillis, 9999999999999) ASC")
    fun observeBatches(shopId: String): Flow<List<ProductBatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(batch: ProductBatchEntity)

    @Query("DELETE FROM product_batches WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface StockDao {
    @Query("SELECT * FROM stock_movements WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observeMovements(shopId: String): Flow<List<StockMovementEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMovement(movement: StockMovementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMovements(movements: List<StockMovementEntity>)

    @Query("SELECT * FROM stock_transfers WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 150")
    fun observeTransfers(shopId: String): Flow<List<StockTransferEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransfer(transfer: StockTransferEntity)
}

@Dao
interface PartyDao {
    @Query("SELECT * FROM customers WHERE shopId = :shopId AND isDeleted = 0 ORDER BY name ASC")
    fun observeCustomers(shopId: String): Flow<List<CustomerEntity>>

    @Query("SELECT COUNT(*) FROM customers WHERE shopId = :shopId AND isDeleted = 0")
    suspend fun getCustomerCountNow(shopId: String): Int

    @Query("SELECT * FROM customers WHERE id = :id LIMIT 1")
    suspend fun getCustomer(id: String): CustomerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomer(customer: CustomerEntity)

    @Query("UPDATE customers SET totalPurchasesCents = totalPurchasesCents + :purchDelta, totalPaidCents = totalPaidCents + :paidDelta, outstandingCents = MAX(0, outstandingCents + :dueDelta), updatedAt = :now, syncStatus = 'PENDING' WHERE id = :customerId")
    suspend fun updateCustomerTotals(customerId: String, purchDelta: Long, paidDelta: Long, dueDelta: Long, now: Long)

    @Query("UPDATE customers SET isDeleted = 1, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun softDeleteCustomer(id: String, now: Long)

    @Query("SELECT * FROM customers WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingCustomers(shopId: String): List<CustomerEntity>

    @Query("UPDATE customers SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markCustomersSynced(ids: List<String>)

    @Query("SELECT * FROM suppliers WHERE shopId = :shopId AND isDeleted = 0 ORDER BY name ASC")
    fun observeSuppliers(shopId: String): Flow<List<SupplierEntity>>

    @Query("SELECT * FROM suppliers WHERE id = :id LIMIT 1")
    suspend fun getSupplier(id: String): SupplierEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplier(supplier: SupplierEntity)

    @Query("UPDATE suppliers SET totalPurchasedCents = totalPurchasedCents + :purchDelta, totalPaidCents = totalPaidCents + :paidDelta, outstandingCents = MAX(0, outstandingCents + :dueDelta), updatedAt = :now, syncStatus = 'PENDING' WHERE id = :supplierId")
    suspend fun updateSupplierTotals(supplierId: String, purchDelta: Long, paidDelta: Long, dueDelta: Long, now: Long)

    @Query("UPDATE suppliers SET isDeleted = 1, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun softDeleteSupplier(id: String, now: Long)

    @Query("SELECT * FROM suppliers WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingSuppliers(shopId: String): List<SupplierEntity>

    @Query("UPDATE suppliers SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markSuppliersSynced(ids: List<String>)

    @Query("SELECT * FROM ledger_entries WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 500")
    fun observeLedger(shopId: String): Flow<List<LedgerEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLedger(entry: LedgerEntryEntity)
}

@Dao
interface SaleDao {
    @Query("SELECT COUNT(*) FROM sales WHERE shopId = :shopId")
    suspend fun getSalesCountNow(shopId: String): Int

    @Query("SELECT * FROM sales WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 300")
    fun observeSales(shopId: String): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSale(saleId: String): SaleEntity?

    @Query("SELECT * FROM sales WHERE shopId = :shopId AND invoiceNumber = :invoiceNumber LIMIT 1")
    suspend fun getSaleByInvoice(shopId: String, invoiceNumber: String): SaleEntity?

    @Query("SELECT * FROM sale_items WHERE saleId = :saleId")
    suspend fun getSaleItems(saleId: String): List<SaleItemEntity>

    @Query("SELECT * FROM sale_items WHERE shopId = :shopId")
    fun observeAllSaleItems(shopId: String): Flow<List<SaleItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSale(sale: SaleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSaleItems(items: List<SaleItemEntity>)

    @Update
    suspend fun updateSale(sale: SaleEntity)

    @Query("UPDATE sale_items SET returnedQty = returnedQty + :delta WHERE id = :itemId")
    suspend fun addReturnedQty(itemId: String, delta: Double)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(payment: PaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReturn(ret: ReturnEntity)

    @Query("SELECT * FROM returns WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observeReturns(shopId: String): Flow<List<ReturnEntity>>

    @Query("SELECT * FROM held_bills WHERE shopId = :shopId ORDER BY createdAt DESC")
    fun observeHeldBills(shopId: String): Flow<List<HeldBillEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHeldBill(bill: HeldBillEntity)

    @Query("DELETE FROM held_bills WHERE id = :id")
    suspend fun deleteHeldBill(id: String)

    @Query("SELECT * FROM sales WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingSales(shopId: String): List<SaleEntity>

    @Query("UPDATE sales SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markSalesSynced(ids: List<String>)
}

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observePurchases(shopId: String): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchase_items WHERE shopId = :shopId")
    fun observeAllPurchaseItems(shopId: String): Flow<List<PurchaseItemEntity>>

    @Query("SELECT * FROM purchases WHERE shopId = :shopId AND supplierId = :supplierId AND status = 'CONFIRMED' AND outstandingCents > 0 ORDER BY createdAt ASC")
    suspend fun getUnpaidPurchasesForSupplier(shopId: String, supplierId: String): List<PurchaseEntity>

    @Query("SELECT * FROM purchase_items WHERE purchaseId = :purchaseId")
    suspend fun getItems(purchaseId: String): List<PurchaseItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(purchase: PurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<PurchaseItemEntity>)
}

@Dao
interface ExpenseAndDrawerDao {
    @Query("SELECT COUNT(*) FROM expenses WHERE shopId = :shopId")
    suspend fun getExpenseCountNow(shopId: String): Int

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getExpense(id: String): ExpenseEntity?

    @Query("SELECT * FROM expenses WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 300")
    fun observeExpenses(shopId: String): Flow<List<ExpenseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: ExpenseEntity)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpense(id: String)

    @Query("SELECT * FROM expenses WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingExpenses(shopId: String): List<ExpenseEntity>

    @Query("UPDATE expenses SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markExpensesSynced(ids: List<String>)

    @Query("SELECT * FROM cash_drawer_sessions WHERE shopId = :shopId ORDER BY openedAt DESC LIMIT 100")
    fun observeSessions(shopId: String): Flow<List<CashDrawerSessionEntity>>

    @Query("SELECT * FROM cash_drawer_sessions WHERE shopId = :shopId AND status = 'OPEN' LIMIT 1")
    suspend fun getOpenSession(shopId: String): CashDrawerSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: CashDrawerSessionEntity)

    @Query("SELECT * FROM cash_drawer_entries WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observeEntries(shopId: String): Flow<List<CashDrawerEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: CashDrawerEntryEntity)
}

@Dao
interface AuditAndSyncDao {
    @Query("SELECT * FROM audit_logs WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observeAuditLogs(shopId: String): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAudit(log: AuditLogEntity)

    @Query("""
        SELECT
            (SELECT COUNT(*) FROM products WHERE shopId = :shopId AND syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM customers WHERE shopId = :shopId AND syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM sales WHERE shopId = :shopId AND syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM expenses WHERE shopId = :shopId AND syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM shops WHERE id = :shopId AND syncStatus = 'PENDING')
    """)
    fun observePendingCountForShop(shopId: String): Flow<Int>

    @Query("""
        SELECT
            (SELECT COUNT(*) FROM products WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM customers WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM sales WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM expenses WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM shops WHERE syncStatus = 'PENDING')
    """)
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM sync_records WHERE status = 'PENDING' ORDER BY createdAt ASC LIMIT 100")
    suspend fun getPendingRecords(): List<SyncRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(record: SyncRecordEntity)

    @Query("DELETE FROM sync_records WHERE id IN (:ids)")
    suspend fun clearRecords(ids: List<String>)

    @Query("UPDATE sync_records SET status = 'ERROR', errorMessage = :err WHERE id = :id")
    suspend fun markRecordError(id: String, err: String)
}

@Dao
interface TuitionDao {
    @Query("SELECT * FROM tuition_classes WHERE shopId = :shopId AND active = 1 ORDER BY grade ASC, name ASC")
    fun observeClasses(shopId: String): Flow<List<TuitionClassEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClass(cls: TuitionClassEntity)

    @Query("UPDATE tuition_classes SET active = 0, updatedAt = :now WHERE id = :id")
    suspend fun archiveClass(id: String, now: Long)

    @Query("SELECT * FROM tuition_students WHERE shopId = :shopId AND active = 1 ORDER BY name ASC")
    fun observeStudents(shopId: String): Flow<List<TuitionStudentEntity>>

    @Query("SELECT * FROM tuition_students WHERE shopId = :shopId AND active = 1 AND UPPER(studentCode) = UPPER(:code) LIMIT 1")
    suspend fun findStudentByCode(shopId: String, code: String): TuitionStudentEntity?

    @Query("SELECT COUNT(*) FROM tuition_students WHERE shopId = :shopId")
    suspend fun countAllStudents(shopId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudent(student: TuitionStudentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudentsBatch(students: List<TuitionStudentEntity>)

    @Query("UPDATE tuition_students SET active = 0, updatedAt = :now WHERE id = :id")
    suspend fun archiveStudent(id: String, now: Long)

    @Query("SELECT * FROM tuition_attendance WHERE shopId = :shopId ORDER BY markedAt DESC LIMIT 3000")
    fun observeAttendance(shopId: String): Flow<List<TuitionAttendanceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(record: TuitionAttendanceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendanceBatch(records: List<TuitionAttendanceEntity>)

    @Query("SELECT * FROM tuition_fee_payments WHERE shopId = :shopId ORDER BY paidAt DESC LIMIT 3000")
    fun observeFeePayments(shopId: String): Flow<List<TuitionFeePaymentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeePayment(payment: TuitionFeePaymentEntity)

    @Query("DELETE FROM tuition_fee_payments WHERE id = :id")
    suspend fun deleteFeePayment(id: String)
}
