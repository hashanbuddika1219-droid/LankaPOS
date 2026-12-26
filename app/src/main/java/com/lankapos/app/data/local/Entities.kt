package com.lankapos.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SyncStatus {
    const val PENDING = "PENDING"
    const val SYNCED = "SYNCED"
    const val ERROR = "ERROR"
}

@Entity(tableName = "shops")
data class ShopEntity(
    @PrimaryKey val id: String,
    val name: String,
    val businessType: String = "Grocery / Retail",
    val address: String = "",
    val phone: String = "",
    val brn: String = "",
    val tin: String = "",
    val currency: String = "LKR",
    val timeZone: String = "Asia/Colombo",
    val dateFormat: String = "dd/MM/yyyy",
    val invoicePrefix: String = "INV",
    val lastBillNumber: Long = 0L,
    val taxEnabled: Boolean = false,
    val taxRate: Double = 0.0,
    val defaultPaymentMethod: String = "CASH",
    val receiptFooter: String = "Thank you! Come again.",
    val paperWidthMm: Int = 0, // 0 = Auto-detect connected printer width, 58 = 58mm, 80 = 80mm
    val printerType: String = "NONE", // NONE, BLUETOOTH, BLE, WIFI, USB
    val printerName: String = "",
    val printerAddress: String = "",
    val printerPort: Int = 9100,
    val autoPrint: Boolean = false,
    val logoPath: String = "",
    // Receipt Customizer settings
    val headerNote: String = "",
    val headerAlign: String = "CENTER", // CENTER, LEFT
    val logoSize: String = "MEDIUM", // SMALL, MEDIUM, LARGE
    val receiptFontSize: String = "NORMAL", // COMPACT, NORMAL, LARGE
    val showLogo: Boolean = true,
    val showAddress: Boolean = true,
    val showPhone: Boolean = true,
    val showBrn: Boolean = true,
    val showTin: Boolean = true,
    val showDateTime: Boolean = true,
    val showCashier: Boolean = true,
    val showCustomer: Boolean = true,
    val showDiscounts: Boolean = true,
    val showPaymentBreakdown: Boolean = true,
    val showBarcode: Boolean = false,
    val showAppBranding: Boolean = true,
    val autoSyncEnabled: Boolean = true,
    val ownerUid: String = "",
    val activeBranchId: String = "main",
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "branches", indices = [Index("shopId")])
data class BranchEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val address: String = "",
    val phone: String = "",
    val isDefault: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "staff", indices = [Index("shopId")])
data class StaffEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val email: String = "",
    val role: String = "CASHIER", // OWNER, MANAGER, CASHIER, INVENTORY, CUSTOM
    val pinHash: String = "",
    val pinSalt: String = "",
    val canApplyDiscount: Boolean = true,
    val maxDiscountPercent: Double = 10.0,
    val canOverridePrice: Boolean = false,
    val canRefundCancel: Boolean = false,
    val canManageStock: Boolean = true,
    val canViewReports: Boolean = false,
    val canManageExpenses: Boolean = false,
    val canManageSettings: Boolean = false,
    val active: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["shopId", "barcode"]),
        Index(value = ["shopId", "sku"]),
        Index(value = ["shopId", "name"]),
        Index(value = ["shopId", "category"]),
        Index(value = ["shopId", "stockQty"]),
        Index(value = ["shopId", "expiryDateMillis"]),
        Index(value = ["shopId", "isDeleted", "name"], name = "idx_prod_shop_del_name"),
        Index(value = ["shopId", "isDeleted", "soldCount", "name"], name = "idx_prod_shop_del_sold"),
        Index(value = ["shopId", "isDeleted", "isFavorite", "soldCount", "name"], name = "idx_prod_shop_del_fav"),
        Index(value = ["shopId", "isDeleted", "category"], name = "idx_prod_shop_del_cat"),
        Index(value = ["shopId", "syncStatus"], name = "idx_prod_shop_sync")
    ]
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val name: String,
    val description: String = "",
    val barcode: String = "",
    val extraBarcodes: String = "", // comma-separated additional barcodes
    val sku: String = "",
    val category: String = "General",
    val brand: String = "",
    val unit: String = "pcs",
    val conversionUnit: String = "",
    val conversionFactor: Double = 1.0,
    val variant: String = "",
    val purchasePriceCents: Long = 0L,
    val sellingPriceCents: Long = 0L,
    val wholesalePriceCents: Long = 0L,
    val wholesaleMinQty: Double = 0.0,
    val specialPriceCents: Long = 0L,
    val stockQty: Double = 0.0,
    val minStock: Double = 5.0,
    val maxStock: Double = 500.0,
    val soldCount: Double = 0.0,
    val batchNumber: String = "",
    val manufacturingDateMillis: Long? = null,
    val expiryDateMillis: Long? = null,
    val supplierName: String = "",
    val imagePath: String = "",
    val isFavorite: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "product_batches", indices = [Index("shopId"), Index("productId"), Index("expiryDateMillis")])
data class ProductBatchEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val productId: String,
    val productName: String,
    val batchNumber: String,
    val qty: Double,
    val purchasePriceCents: Long,
    val manufacturingDateMillis: Long? = null,
    val expiryDateMillis: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "stock_movements", indices = [Index("shopId"), Index("productId"), Index("createdAt")])
data class StockMovementEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val productId: String,
    val productName: String,
    val type: String, // OPENING, SALE, PURCHASE, RETURN, ADJUST, CANCEL, TRANSFER_IN, TRANSFER_OUT, EXCHANGE
    val qtyDelta: Double,
    val reason: String = "",
    val referenceId: String = "",
    val actorName: String = "Owner",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "stock_transfers", indices = [Index("shopId"), Index("createdAt")])
data class StockTransferEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val fromBranchId: String,
    val fromBranchName: String,
    val toBranchId: String,
    val toBranchName: String,
    val productId: String,
    val productName: String,
    val qty: Double,
    val notes: String = "",
    val actorName: String = "Owner",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["shopId", "name"]),
        Index(value = ["shopId", "phone"]),
        Index(value = ["shopId", "syncStatus"], name = "idx_cust_shop_sync")
    ]
)
data class CustomerEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val creditLimitCents: Long = 0L,
    val discountPercent: Double = 0.0,
    val totalPurchasesCents: Long = 0L,
    val totalPaidCents: Long = 0L,
    val outstandingCents: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "suppliers", indices = [Index(value = ["shopId", "name"])])
data class SupplierEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val totalPurchasedCents: Long = 0L,
    val totalPaidCents: Long = 0L,
    val outstandingCents: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "ledger_entries", indices = [Index("shopId"), Index(value = ["partyType", "partyId"]), Index("createdAt")])
data class LedgerEntryEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val partyType: String, // CUSTOMER, SUPPLIER
    val partyId: String,
    val partyName: String,
    val entryType: String, // SALE_CREDIT, PAYMENT, RETURN, PURCHASE_CREDIT
    val amountCents: Long,
    val balanceAfterCents: Long,
    val reference: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "sales",
    indices = [
        Index(value = ["shopId", "invoiceNumber"], unique = true),
        Index(value = ["shopId", "createdAt"]),
        Index(value = ["shopId", "customerId"]),
        Index(value = ["shopId", "status"]),
        Index(value = ["shopId", "syncStatus"], name = "idx_sales_shop_sync")
    ]
)
data class SaleEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val branchName: String = "Main Branch",
    val invoiceNumber: String,
    val status: String = "COMPLETED", // COMPLETED, PARTIAL, CREDIT, PARTIAL_RETURN, RETURNED, CANCELLED
    val customerId: String = "",
    val customerName: String = "",
    val cashierName: String = "Owner",
    val subtotalCents: Long,
    val itemDiscountCents: Long,
    val billDiscountCents: Long,
    val billDiscountPercent: Double = 0.0,
    val taxCents: Long,
    val grandTotalCents: Long,
    val totalCostCents: Long,
    val profitCents: Long,
    val returnedTotalCents: Long = 0L,
    val paymentMethod: String = "CASH", // CASH, CARD, BANK, CREDIT, SPLIT
    val cashPaidCents: Long = 0L,
    val cardPaidCents: Long = 0L,
    val bankPaidCents: Long = 0L,
    val paidAmountCents: Long = 0L,
    val creditAmountCents: Long = 0L,
    val changeAmountCents: Long = 0L,
    val exchangeRefInvoiceNumber: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "sale_items", indices = [Index("saleId"), Index("productId")])
data class SaleItemEntity(
    @PrimaryKey val id: String,
    val saleId: String,
    val shopId: String,
    val productId: String,
    val name: String,
    val barcode: String = "",
    val unit: String = "pcs",
    val qty: Double,
    val returnedQty: Double = 0.0,
    val purchasePriceCents: Long,
    val unitPriceCents: Long,
    val discountCents: Long = 0L,
    val totalCents: Long
)

@Entity(tableName = "payments", indices = [Index("shopId"), Index("saleId"), Index("createdAt")])
data class PaymentEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val saleId: String = "",
    val partyType: String = "CUSTOMER",
    val partyId: String = "",
    val method: String, // CASH, CARD, BANK
    val amountCents: Long,
    val reference: String = "",
    val actorName: String = "Owner",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "held_bills", indices = [Index("shopId")])
data class HeldBillEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val label: String,
    val customerId: String = "",
    val customerName: String = "",
    val itemsJson: String,
    val billDiscountCents: Long = 0L,
    val estimatedTotalCents: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "purchases", indices = [Index("shopId"), Index("createdAt"), Index("supplierId")])
data class PurchaseEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val purchaseNumber: String,
    val supplierId: String,
    val supplierName: String,
    val status: String = "CONFIRMED", // DRAFT, ORDERED, CONFIRMED, RETURNED
    val totalCents: Long,
    val discountCents: Long = 0L,
    val paidCents: Long = 0L,
    val outstandingCents: Long = 0L,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "purchase_items", indices = [Index("purchaseId"), Index("productId")])
data class PurchaseItemEntity(
    @PrimaryKey val id: String,
    val purchaseId: String,
    val shopId: String,
    val productId: String,
    val productName: String,
    val qty: Double,
    val unitCostCents: Long,
    val totalCents: Long
)

@Entity(
    tableName = "expenses",
    indices = [
        Index("shopId"),
        Index("createdAt"),
        Index(value = ["shopId", "syncStatus"], name = "idx_exp_shop_sync")
    ]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val category: String, // RENT, UTILITIES, SALARY, TRANSPORT, SUPPLIES, MAINTENANCE, OTHER
    val description: String,
    val amountCents: Long,
    val deductFromDrawer: Boolean = true,
    val actorName: String = "Owner",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "cash_drawer_sessions", indices = [Index("shopId"), Index("openedAt")])
data class CashDrawerSessionEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val branchId: String = "main",
    val cashierName: String,
    val status: String = "OPEN", // OPEN, CLOSED
    val openingCashCents: Long,
    val cashSalesCents: Long = 0L,
    val cashInCents: Long = 0L,
    val cashOutCents: Long = 0L,
    val refundCents: Long = 0L,
    val expectedCashCents: Long? = null,
    val closingCashCents: Long? = null,
    val varianceCents: Long = 0L,
    val openedAt: Long = System.currentTimeMillis(),
    val closedAt: Long? = null,
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "cash_drawer_entries", indices = [Index("shopId"), Index("sessionId")])
data class CashDrawerEntryEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val sessionId: String,
    val type: String, // CASH_IN, CASH_OUT, EXPENSE, REFUND
    val amountCents: Long,
    val reason: String,
    val actorName: String,
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "returns", indices = [Index("shopId"), Index("saleId"), Index("createdAt")])
data class ReturnEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val saleId: String,
    val invoiceNumber: String,
    val refundCents: Long,
    val isExchange: Boolean = false,
    val reason: String = "",
    val actorName: String = "Owner",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "audit_logs", indices = [Index("shopId"), Index("createdAt")])
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val actorName: String,
    val action: String,
    val details: String,
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(tableName = "sync_records", indices = [Index("status"), Index("createdAt")])
data class SyncRecordEntity(
    @PrimaryKey val id: String,
    val collection: String,
    val docId: String,
    val operation: String, // UPSERT, DELETE
    val status: String = SyncStatus.PENDING,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

// ==================== TUITION / EDUCATION / ACADEMY ENTITIES ====================

@Entity(
    tableName = "tuition_classes",
    indices = [Index(value = ["shopId"], name = "idx_tuition_classes_shop")]
)
data class TuitionClassEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val subject: String = "General",
    val grade: String = "All Grades",
    val teacherName: String = "",
    val schedule: String = "",
    val monthlyFeeCents: Long = 0L,
    val active: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "tuition_students",
    indices = [
        Index(value = ["shopId"], name = "idx_tuition_students_shop"),
        Index(value = ["shopId", "studentCode"], name = "idx_tuition_students_code")
    ]
)
data class TuitionStudentEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val studentCode: String,
    val name: String,
    val grade: String = "",
    val phone: String = "",
    val parentName: String = "",
    val parentPhone: String = "",
    val schoolName: String = "",
    val enrolledClassIds: String = "", // comma-separated class IDs
    val feeConcessionPercent: Double = 0.0, // 0=Full, 50=Half Card, 100=Free Card
    val notes: String = "",
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "tuition_attendance",
    indices = [
        Index(value = ["shopId", "dateKey"], name = "idx_tuition_att_shop_date"),
        Index(value = ["shopId", "classId", "dateKey"], name = "idx_tuition_att_class_date"),
        Index(value = ["shopId", "studentId"], name = "idx_tuition_att_student")
    ]
)
data class TuitionAttendanceEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val classId: String,
    val className: String,
    val studentId: String,
    val studentCode: String,
    val studentName: String,
    val dateKey: String, // yyyy-MM-dd
    val status: String, // PRESENT, ABSENT, LATE
    val markedAt: Long = System.currentTimeMillis(),
    val note: String = "",
    val syncStatus: String = SyncStatus.PENDING
)

@Entity(
    tableName = "tuition_fee_payments",
    indices = [
        Index(value = ["shopId", "monthKey"], name = "idx_tuition_fee_shop_month"),
        Index(value = ["shopId", "studentId"], name = "idx_tuition_fee_student"),
        Index(value = ["shopId", "classId", "monthKey"], name = "idx_tuition_fee_class_month")
    ]
)
data class TuitionFeePaymentEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val studentId: String,
    val studentCode: String,
    val studentName: String,
    val classId: String,
    val className: String,
    val monthKey: String, // yyyy-MM
    val amountCents: Long,
    val paymentMethod: String = "CASH", // CASH, CARD, BANK
    val receiptNumber: String = "",
    val saleId: String = "",
    val note: String = "",
    val paidAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncStatus.PENDING
)
