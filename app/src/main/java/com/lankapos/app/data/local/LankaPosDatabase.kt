package com.lankapos.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ShopEntity::class,
        BranchEntity::class,
        StaffEntity::class,
        ProductEntity::class,
        ProductBatchEntity::class,
        StockMovementEntity::class,
        StockTransferEntity::class,
        CustomerEntity::class,
        SupplierEntity::class,
        LedgerEntryEntity::class,
        SaleEntity::class,
        SaleItemEntity::class,
        PaymentEntity::class,
        HeldBillEntity::class,
        PurchaseEntity::class,
        PurchaseItemEntity::class,
        ExpenseEntity::class,
        CashDrawerSessionEntity::class,
        CashDrawerEntryEntity::class,
        ReturnEntity::class,
        AuditLogEntity::class,
        SyncRecordEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class LankaPosDatabase : RoomDatabase() {
    abstract fun shopDao(): ShopDao
    abstract fun branchDao(): BranchDao
    abstract fun staffDao(): StaffDao
    abstract fun productDao(): ProductDao
    abstract fun batchDao(): BatchDao
    abstract fun stockDao(): StockDao
    abstract fun partyDao(): PartyDao
    abstract fun saleDao(): SaleDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun expenseAndDrawerDao(): ExpenseAndDrawerDao
    abstract fun auditAndSyncDao(): AuditAndSyncDao

    companion object {
        @Volatile
        private var INSTANCE: LankaPosDatabase? = null

        fun get(context: Context): LankaPosDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LankaPosDatabase::class.java,
                    "lankapos.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
