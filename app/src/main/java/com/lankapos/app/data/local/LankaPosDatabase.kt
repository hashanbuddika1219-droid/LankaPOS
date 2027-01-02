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
        SyncRecordEntity::class,
        TuitionClassEntity::class,
        TuitionStudentEntity::class,
        TuitionAttendanceEntity::class,
        TuitionFeePaymentEntity::class,
        ErpSettingsEntity::class,
        ErpMenuEntity::class,
        ErpModuleEntity::class,
        ErpAuditLogEntity::class,
        ErpSetupRecordEntity::class,
        ErpInventoryItemEntity::class,
        ErpStockTxnEntity::class,
        ErpJobOrderEntity::class,
        ErpJobLineEntity::class
    ],
    version = 7,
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
    abstract fun tuitionDao(): TuitionDao
    abstract fun erpDao(): ErpDao
    abstract fun erpOpsDao(): ErpOpsDao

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

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tuition_classes` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `grade` TEXT NOT NULL,
                        `teacherName` TEXT NOT NULL,
                        `schedule` TEXT NOT NULL,
                        `monthlyFeeCents` INTEGER NOT NULL,
                        `active` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_classes_shop` ON `tuition_classes` (`shopId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tuition_students` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `studentCode` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `grade` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `parentName` TEXT NOT NULL,
                        `parentPhone` TEXT NOT NULL,
                        `schoolName` TEXT NOT NULL,
                        `enrolledClassIds` TEXT NOT NULL,
                        `feeConcessionPercent` REAL NOT NULL,
                        `notes` TEXT NOT NULL,
                        `active` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_students_shop` ON `tuition_students` (`shopId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_students_code` ON `tuition_students` (`shopId`, `studentCode`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tuition_attendance` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `classId` TEXT NOT NULL,
                        `className` TEXT NOT NULL,
                        `studentId` TEXT NOT NULL,
                        `studentCode` TEXT NOT NULL,
                        `studentName` TEXT NOT NULL,
                        `dateKey` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `markedAt` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_att_shop_date` ON `tuition_attendance` (`shopId`, `dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_att_class_date` ON `tuition_attendance` (`shopId`, `classId`, `dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_att_student` ON `tuition_attendance` (`shopId`, `studentId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tuition_fee_payments` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `studentId` TEXT NOT NULL,
                        `studentCode` TEXT NOT NULL,
                        `studentName` TEXT NOT NULL,
                        `classId` TEXT NOT NULL,
                        `className` TEXT NOT NULL,
                        `monthKey` TEXT NOT NULL,
                        `amountCents` INTEGER NOT NULL,
                        `paymentMethod` TEXT NOT NULL,
                        `receiptNumber` TEXT NOT NULL,
                        `saleId` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `paidAt` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_fee_shop_month` ON `tuition_fee_payments` (`shopId`, `monthKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_fee_student` ON `tuition_fee_payments` (`shopId`, `studentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_tuition_fee_class_month` ON `tuition_fee_payments` (`shopId`, `classId`, `monthKey`)")
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_settings` (
                        `shopId` TEXT NOT NULL,
                        `companyLogoUrl` TEXT NOT NULL,
                        `registrationDetails` TEXT NOT NULL,
                        `currency` TEXT NOT NULL,
                        `timeZone` TEXT NOT NULL,
                        `dateFormat` TEXT NOT NULL,
                        `language` TEXT NOT NULL,
                        `measurementUnitsCsv` TEXT NOT NULL,
                        `allowNegativeStock` INTEGER NOT NULL,
                        `orderTypesCsv` TEXT NOT NULL,
                        `orderStatusesCsv` TEXT NOT NULL,
                        `productionStagesCsv` TEXT NOT NULL,
                        `inventoryTypesCsv` TEXT NOT NULL,
                        `dashboardWidgetsCsv` TEXT NOT NULL,
                        `sampleInitialized` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`shopId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_menus` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `icon` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `displayOrder` INTEGER NOT NULL,
                        `parentMenuId` TEXT NOT NULL,
                        `moduleKey` TEXT NOT NULL,
                        `allowedRoleIdsCsv` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `isArchived` INTEGER NOT NULL,
                        `isSample` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_menus_shop_order` ON `erp_menus` (`shopId`, `displayOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_menus_shop_parent` ON `erp_menus` (`shopId`, `parentMenuId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_modules` (
                        `shopId` TEXT NOT NULL,
                        `moduleKey` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `configJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`shopId`, `moduleKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_modules_shop` ON `erp_modules` (`shopId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_audit_logs` (
                        `id` TEXT NOT NULL,
                        `shopId` TEXT NOT NULL,
                        `actorUid` TEXT NOT NULL,
                        `actorName` TEXT NOT NULL,
                        `actorRole` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_audit_shop_time` ON `erp_audit_logs` (`shopId`, `createdAt`)")
            }
        }

        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_setup_records` (
                        `id` TEXT NOT NULL, `shopId` TEXT NOT NULL, `kind` TEXT NOT NULL,
                        `code` TEXT NOT NULL, `name` TEXT NOT NULL, `parentId` TEXT NOT NULL,
                        `detailsJson` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `isSample` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_setup_shop_kind` ON `erp_setup_records` (`shopId`, `kind`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_inventory_items` (
                        `id` TEXT NOT NULL, `shopId` TEXT NOT NULL, `code` TEXT NOT NULL,
                        `name` TEXT NOT NULL, `itemType` TEXT NOT NULL, `unit` TEXT NOT NULL,
                        `barcode` TEXT NOT NULL, `qrCode` TEXT NOT NULL, `warehouseId` TEXT NOT NULL,
                        `warehouseName` TEXT NOT NULL, `locationName` TEXT NOT NULL, `batchNumber` TEXT NOT NULL,
                        `serialNumber` TEXT NOT NULL, `expiryDate` TEXT NOT NULL,
                        `currentStock` REAL NOT NULL, `minStock` REAL NOT NULL, `maxStock` REAL NOT NULL,
                        `unitCostCents` INTEGER NOT NULL, `customValuesJson` TEXT NOT NULL,
                        `isArchived` INTEGER NOT NULL, `isSample` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_items_shop_type` ON `erp_inventory_items` (`shopId`, `itemType`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_stock_txns` (
                        `id` TEXT NOT NULL, `shopId` TEXT NOT NULL, `itemId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL, `warehouseId` TEXT NOT NULL, `warehouseName` TEXT NOT NULL,
                        `txnType` TEXT NOT NULL, `qtyDelta` REAL NOT NULL, `balanceAfter` REAL NOT NULL,
                        `unit` TEXT NOT NULL, `unitCostCents` INTEGER NOT NULL,
                        `jobOrderId` TEXT NOT NULL, `jobNumber` TEXT NOT NULL, `batchNumber` TEXT NOT NULL,
                        `txnDate` TEXT NOT NULL, `actorName` TEXT NOT NULL, `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_stx_shop_time` ON `erp_stock_txns` (`shopId`, `createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_job_orders` (
                        `id` TEXT NOT NULL, `shopId` TEXT NOT NULL, `jobNumber` TEXT NOT NULL,
                        `orderType` TEXT NOT NULL, `customerOrRef` TEXT NOT NULL, `departmentName` TEXT NOT NULL,
                        `productionAreaName` TEXT NOT NULL, `supervisorName` TEXT NOT NULL,
                        `batchOrBlendNo` TEXT NOT NULL, `batchOrBlendName` TEXT NOT NULL, `description` TEXT NOT NULL,
                        `plannedQty` REAL NOT NULL, `unit` TEXT NOT NULL, `allowancePercent` REAL NOT NULL,
                        `priority` TEXT NOT NULL, `startDate` TEXT NOT NULL, `expectedDate` TEXT NOT NULL,
                        `completedDate` TEXT NOT NULL, `status` TEXT NOT NULL,
                        `orderRevenueCents` INTEGER NOT NULL, `labourCostCents` INTEGER NOT NULL,
                        `packagingCostCents` INTEGER NOT NULL, `machineCostCents` INTEGER NOT NULL,
                        `electricityCostCents` INTEGER NOT NULL, `otherCostCents` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL, `customValuesJson` TEXT NOT NULL, `isSample` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_jobs_shop_status` ON `erp_job_orders` (`shopId`, `status`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `erp_job_lines` (
                        `id` TEXT NOT NULL, `shopId` TEXT NOT NULL, `jobOrderId` TEXT NOT NULL,
                        `jobNumber` TEXT NOT NULL, `lineCategory` TEXT NOT NULL, `stage` TEXT NOT NULL,
                        `itemId` TEXT NOT NULL, `itemName` TEXT NOT NULL, `batchRef` TEXT NOT NULL,
                        `warehouseId` TEXT NOT NULL, `warehouseName` TEXT NOT NULL, `unit` TEXT NOT NULL,
                        `eventDate` TEXT NOT NULL, `plannedQty` REAL NOT NULL, `qty` REAL NOT NULL,
                        `allowancePercent` REAL NOT NULL, `sweepingLossQty` REAL NOT NULL,
                        `processLossQty` REAL NOT NULL, `sampleQty` REAL NOT NULL, `damagedQty` REAL NOT NULL,
                        `returnQty` REAL NOT NULL, `approvedQty` REAL NOT NULL, `rejectedQty` REAL NOT NULL,
                        `unitCostCents` INTEGER NOT NULL, `checkedOk` INTEGER NOT NULL,
                        `approvalStatus` TEXT NOT NULL, `performedBy` TEXT NOT NULL, `receivedBy` TEXT NOT NULL,
                        `remarks` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_jlines_shop_job` ON `erp_job_lines` (`shopId`, `jobOrderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_erp_jlines_shop_time` ON `erp_job_lines` (`shopId`, `createdAt`)")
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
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
