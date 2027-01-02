package com.lankapos.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ErpOpsDao {
    // Setup Records
    @Query("SELECT * FROM erp_setup_records WHERE shopId = :shopId ORDER BY createdAt DESC")
    fun observeSetupRecords(shopId: String): Flow<List<ErpSetupRecordEntity>>

    @Query("SELECT * FROM erp_setup_records WHERE shopId = :shopId")
    suspend fun getSetupRecords(shopId: String): List<ErpSetupRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetupRecord(record: ErpSetupRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetupRecords(records: List<ErpSetupRecordEntity>)

    @Query("DELETE FROM erp_setup_records WHERE shopId = :shopId AND id = :id")
    suspend fun deleteSetupRecord(shopId: String, id: String)

    // Inventory Items
    @Query("SELECT * FROM erp_inventory_items WHERE shopId = :shopId ORDER BY updatedAt DESC")
    fun observeInventoryItems(shopId: String): Flow<List<ErpInventoryItemEntity>>

    @Query("SELECT * FROM erp_inventory_items WHERE shopId = :shopId")
    suspend fun getInventoryItems(shopId: String): List<ErpInventoryItemEntity>

    @Query("SELECT * FROM erp_inventory_items WHERE shopId = :shopId AND id = :id LIMIT 1")
    suspend fun getInventoryItem(shopId: String, id: String): ErpInventoryItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInventoryItem(item: ErpInventoryItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInventoryItems(items: List<ErpInventoryItemEntity>)

    // Append-Only Stock Transactions
    @Query("SELECT * FROM erp_stock_txns WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 200")
    fun observeStockTxns(shopId: String): Flow<List<ErpStockTxnEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStockTxn(txn: ErpStockTxnEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertStockTxns(txns: List<ErpStockTxnEntity>)

    @Transaction
    suspend fun applyAtomicStockTxn(item: ErpInventoryItemEntity, txn: ErpStockTxnEntity) {
        upsertInventoryItem(item)
        insertStockTxn(txn)
    }

    // Job Orders
    @Query("SELECT * FROM erp_job_orders WHERE shopId = :shopId ORDER BY createdAt DESC")
    fun observeJobOrders(shopId: String): Flow<List<ErpJobOrderEntity>>

    @Query("SELECT * FROM erp_job_orders WHERE shopId = :shopId")
    suspend fun getJobOrders(shopId: String): List<ErpJobOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJobOrder(job: ErpJobOrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJobOrders(jobs: List<ErpJobOrderEntity>)

    // Job Lines (Requests, Receives, Issues, Extra, Wastage, Returns, Production, QC, PO)
    @Query("SELECT * FROM erp_job_lines WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 400")
    fun observeJobLines(shopId: String): Flow<List<ErpJobLineEntity>>

    @Query("SELECT * FROM erp_job_lines WHERE shopId = :shopId")
    suspend fun getJobLines(shopId: String): List<ErpJobLineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJobLine(line: ErpJobLineEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJobLines(lines: List<ErpJobLineEntity>)

    @Query("DELETE FROM erp_job_lines WHERE shopId = :shopId AND id = :id")
    suspend fun deleteJobLine(shopId: String, id: String)
}
