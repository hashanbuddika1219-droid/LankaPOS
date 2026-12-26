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
    version = 4,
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

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE shops ADD COLUMN headerNote TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE shops ADD COLUMN headerAlign TEXT NOT NULL DEFAULT 'CENTER'")
                db.execSQL("ALTER TABLE shops ADD COLUMN logoSize TEXT NOT NULL DEFAULT 'MEDIUM'")
                db.execSQL("ALTER TABLE shops ADD COLUMN receiptFontSize TEXT NOT NULL DEFAULT 'NORMAL'")
                db.execSQL("ALTER TABLE shops ADD COLUMN showLogo INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showAddress INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showPhone INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showBrn INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showTin INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showDateTime INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showCashier INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showCustomer INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showDiscounts INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showPaymentBreakdown INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showBarcode INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN showAppBranding INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE shops ADD COLUMN autoSyncEnabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_prod_shop_del_name` ON `products` (`shopId`, `isDeleted`, `name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_prod_shop_del_sold` ON `products` (`shopId`, `isDeleted`, `soldCount`, `name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_prod_shop_del_cat` ON `products` (`shopId`, `isDeleted`, `category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_prod_shop_sync` ON `products` (`shopId`, `syncStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_cust_shop_sync` ON `customers` (`shopId`, `syncStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_sales_shop_sync` ON `sales` (`shopId`, `syncStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_exp_shop_sync` ON `expenses` (`shopId`, `syncStatus`)")
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_prod_shop_del_fav` ON `products` (`shopId`, `isDeleted`, `isFavorite`, `soldCount`, `name`)")
            }
        }

        fun get(context: Context): LankaPosDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LankaPosDatabase::class.java,
                    "lankapos.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
    }

    /**
     * Flushes all committed SQLite WAL journal pages cleanly into the main database file.
     * Called automatically before in-app APK upgrades and local backups for 100% data safety.
     */
    fun checkpointSafely() {
        runCatching {
            openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                c.moveToFirst()
            }
        }
    }
}
