package com.lankapos.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ShopDao {
    @Query("SELECT * FROM shops ORDER BY updatedAt ASC")
    fun observeShops(): Flow<List<ShopEntity>>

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

@Dao
interface ProductDao {
    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY name ASC LIMIT :limit")
    fun observeTopProducts(shopId: String, limit: Int): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY name ASC")
    fun observeAllProducts(shopId: String): Flow<List<ProductEntity>>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (:category = 'All' OR category = :category)
          AND (:q = '' OR name LIKE '%' || :q || '%' OR barcode LIKE '%' || :q || '%' OR sku LIKE '%' || :q || '%' OR extraBarcodes LIKE '%' || :q || '%')
        ORDER BY soldCount DESC, name ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchPaged(shopId: String, q: String, category: String, limit: Int, offset: Int): List<ProductEntity>

    @Query("SELECT DISTINCT category FROM products WHERE shopId = :shopId AND isDeleted = 0 ORDER BY category ASC")
    fun observeCategories(shopId: String): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM products WHERE shopId = :shopId AND isDeleted = 0")
    fun observeProductCount(shopId: String): Flow<Int>

    @Query("""
        SELECT * FROM products
        WHERE shopId = :shopId AND isDeleted = 0
          AND (barcode = :code COLLATE NOCASE OR sku = :code COLLATE NOCASE OR extraBarcodes LIKE '%' || :code || '%')
        LIMIT 5
    """)
    suspend fun findByBarcodeCandidates(shopId: String, code: String): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Query("SELECT * FROM products WHERE shopId = :shopId AND isDeleted = 0")
    suspend fun getAllNow(shopId: String): List<ProductEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(product: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(products: List<ProductEntity>)

    @Query("UPDATE products SET stockQty = stockQty + :delta, soldCount = soldCount + :soldDelta, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :productId")
    suspend fun adjustStock(productId: String, delta: Double, soldDelta: Double, now: Long)

    @Query("UPDATE products SET isDeleted = 1, updatedAt = :now, syncStatus = 'PENDING' WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)

    @Query("SELECT * FROM products WHERE shopId = :shopId AND syncStatus = 'PENDING'")
    suspend fun getPendingSync(shopId: String): List<ProductEntity>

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

    @Query("SELECT * FROM stock_transfers WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 150")
    fun observeTransfers(shopId: String): Flow<List<StockTransferEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransfer(transfer: StockTransferEntity)
}

@Dao
interface PartyDao {
    @Query("SELECT * FROM customers WHERE shopId = :shopId AND isDeleted = 0 ORDER BY name ASC")
    fun observeCustomers(shopId: String): Flow<List<CustomerEntity>>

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

    @Query("SELECT * FROM ledger_entries WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 500")
    fun observeLedger(shopId: String): Flow<List<LedgerEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLedger(entry: LedgerEntryEntity)
}

@Dao
interface SaleDao {
    @Query("SELECT * FROM sales WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 300")
    fun observeSales(shopId: String): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSale(saleId: String): SaleEntity?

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

    @Query("SELECT * FROM purchase_items WHERE purchaseId = :purchaseId")
    suspend fun getItems(purchaseId: String): List<PurchaseItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(purchase: PurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<PurchaseItemEntity>)
}

@Dao
interface ExpenseAndDrawerDao {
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
