package com.lankapos.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.math.abs
import kotlin.math.round

/**
 * Manufacturing ERP Operational Entities (Room v7 — strictly additive MIGRATION_6_7).
 * Mirrors the exact 5 Firestore subcollections under `/users/{uid}/shops/{shopId}/`:
 * `erpSetupRecords`, `erpInventoryItems`, `erpStockTxns`, `erpJobOrders`, `erpJobLines`.
 */

@Entity(
    tableName = "erp_setup_records",
    indices = [Index(value = ["shopId", "kind"], name = "idx_erp_setup_shop_kind")]
)
data class ErpSetupRecordEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val kind: String, // DEPARTMENT|WAREHOUSE|PRODUCTION_AREA|STORAGE_LOCATION|ROLE|EMPLOYEE|CUSTOM_FIELD|SUPPLIER
    val code: String = "",
    val name: String,
    val parentId: String = "",
    val detailsJson: String = "{}",
    val isActive: Boolean = true,
    val isSample: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_inventory_items",
    indices = [Index(value = ["shopId", "itemType"], name = "idx_erp_items_shop_type")]
)
data class ErpInventoryItemEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val code: String = "",
    val name: String,
    val itemType: String = "Raw Material",
    val unit: String = "pcs",
    val barcode: String = "",
    val qrCode: String = "",
    val warehouseId: String = "",
    val warehouseName: String = "",
    val locationName: String = "",
    val batchNumber: String = "",
    val serialNumber: String = "",
    val expiryDate: String = "",
    val currentStock: Double = 0.0,
    val minStock: Double = 0.0,
    val maxStock: Double = 0.0,
    val unitCostCents: Long = 0L,
    val customValuesJson: String = "{}",
    val isArchived: Boolean = false,
    val isSample: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_stock_txns",
    indices = [Index(value = ["shopId", "createdAt"], name = "idx_erp_stx_shop_time")]
)
data class ErpStockTxnEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val itemId: String,
    val itemName: String,
    val warehouseId: String = "",
    val warehouseName: String = "",
    val txnType: String, // RECEIVE|ISSUE|RETURN|TRANSFER|ADJUSTMENT
    val qtyDelta: Double,
    val balanceAfter: Double,
    val unit: String = "pcs",
    val unitCostCents: Long = 0L,
    val jobOrderId: String = "",
    val jobNumber: String = "",
    val batchNumber: String = "",
    val txnDate: String = "",
    val actorName: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_job_orders",
    indices = [Index(value = ["shopId", "status"], name = "idx_erp_jobs_shop_status")]
)
data class ErpJobOrderEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val jobNumber: String,
    val orderType: String = "Company Order",
    val customerOrRef: String = "",
    val departmentName: String = "",
    val productionAreaName: String = "",
    val supervisorName: String = "",
    val batchOrBlendNo: String = "",
    val batchOrBlendName: String = "",
    val description: String = "",
    val plannedQty: Double = 0.0,
    val unit: String = "pcs",
    val allowancePercent: Double = 2.0,
    val priority: String = "NORMAL",
    val startDate: String = "",
    val expectedDate: String = "",
    val completedDate: String = "",
    val status: String = "OPEN", // OPEN|REQUESTED|RECEIVED|IN_PRODUCTION|COMPLETED|PCN_CLOSED
    val orderRevenueCents: Long = 0L,
    val labourCostCents: Long = 0L,
    val packagingCostCents: Long = 0L,
    val machineCostCents: Long = 0L,
    val electricityCostCents: Long = 0L,
    val otherCostCents: Long = 0L,
    val notes: String = "",
    val customValuesJson: String = "{}",
    val isSample: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_job_lines",
    indices = [
        Index(value = ["shopId", "jobOrderId"], name = "idx_erp_jlines_shop_job"),
        Index(value = ["shopId", "createdAt"], name = "idx_erp_jlines_shop_time")
    ]
)
data class ErpJobLineEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val jobOrderId: String = "",
    val jobNumber: String = "",
    val lineCategory: String = "MATERIAL", // MATERIAL|BATCH_INPUT|PRODUCTION_OUTPUT|QUALITY_CHECK|PURCHASE_ORDER
    val stage: String = "REQUESTED", // REQUESTED|RECEIVED|ISSUED|EXTRA_REQUEST|WASTAGE_LOG|RETURN_TO_WAREHOUSE|QC_INSPECTION|PRODUCTION_RUN|PO_ORDER
    val itemId: String = "",
    val itemName: String,
    val batchRef: String = "",
    val warehouseId: String = "",
    val warehouseName: String = "",
    val unit: String = "pcs",
    val eventDate: String,
    val plannedQty: Double = 0.0,
    val qty: Double = 0.0,
    val allowancePercent: Double = 0.0,
    val sweepingLossQty: Double = 0.0,
    val processLossQty: Double = 0.0,
    val sampleQty: Double = 0.0,
    val damagedQty: Double = 0.0,
    val returnQty: Double = 0.0,
    val approvedQty: Double = 0.0,
    val rejectedQty: Double = 0.0,
    val unitCostCents: Long = 0L,
    val checkedOk: Boolean = false,
    val approvalStatus: String = "APPROVED", // PENDING|APPROVED|REJECTED
    val performedBy: String = "",
    val receivedBy: String = "",
    val remarks: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class ErpJobVarianceSummary(
    val baseQty: Double,
    val allowancePercent: Double,
    val allowedMaxQty: Double,
    val requestedQty: Double,
    val receivedQty: Double,
    val issuedQty: Double,
    val extraRequestedQty: Double,
    val sweepingLossQty: Double,
    val processLossQty: Double,
    val sampleQty: Double,
    val damagedQty: Double,
    val totalWastageAndSamplesQty: Double,
    val returnedToWarehouseQty: Double,
    val netConsumedQty: Double,
    val extraUsedPercent: Double,
    val statusColor: String, // GREEN | RED | NEUTRAL
    val indicatorLabel: String, // WITHIN_ALLOWANCE | SAVINGS | EXCESS_USAGE | NO_USAGE
    val materialCostCents: Long,
    val totalCostCents: Long,
    val producedQty: Double,
    val efficiencyPercent: Double,
    val costPerUnitCents: Long,
    val profitOrLossCents: Long?
)

/**
 * Pure Kotlin (JVM unit-testable) order-wise variance & costing engine matching Web `computeJobVarianceSummary` 1:1.
 * GREEN = usage within configured allowance % (e.g. <= 2%) or savings; RED = excess usage > allowance %.
 */
object ErpVarianceCalculator {
    fun compute(
        job: ErpJobOrderEntity,
        lines: List<ErpJobLineEntity>,
        categoryFilter: String? = null
    ): ErpJobVarianceSummary {
        val relevant = lines.filter { l ->
            if (categoryFilter != null) l.lineCategory == categoryFilter
            else l.lineCategory == "MATERIAL" || l.lineCategory == "BATCH_INPUT"
        }
        val prodLines = lines.filter { it.lineCategory == "PRODUCTION_OUTPUT" }

        var requestedQty = 0.0
        var receivedQty = 0.0
        var issuedQty = 0.0
        var extraRequestedQty = 0.0
        var sweepingLossQty = 0.0
        var processLossQty = 0.0
        var sampleQty = 0.0
        var damagedQty = 0.0
        var returnedToWarehouseQty = 0.0
        var materialCostCents = 0L
        var plannedFromLines = 0.0

        for (l in relevant) {
            if (l.plannedQty > 0.0) plannedFromLines += l.plannedQty
            when (l.stage) {
                "REQUESTED" -> requestedQty += l.qty
                "RECEIVED" -> receivedQty += l.qty
                "ISSUED" -> {
                    issuedQty += l.qty
                    materialCostCents += round(l.qty * l.unitCostCents).toLong()
                }
                "EXTRA_REQUEST" -> {
                    extraRequestedQty += l.qty
                    materialCostCents += round(l.qty * l.unitCostCents).toLong()
                }
                "WASTAGE_LOG" -> {
                    sweepingLossQty += l.sweepingLossQty
                    processLossQty += l.processLossQty
                    sampleQty += l.sampleQty
                    damagedQty += l.damagedQty
                    if (l.returnQty > 0.0) returnedToWarehouseQty += l.returnQty
                }
                "RETURN_TO_WAREHOUSE" -> {
                    val ret = if (l.returnQty > 0.0) l.returnQty else l.qty
                    returnedToWarehouseQty += ret
                    materialCostCents -= round(ret * l.unitCostCents).toLong()
                }
            }
        }
        materialCostCents = materialCostCents.coerceAtLeast(0L)
        val totalWastage = sweepingLossQty + processLossQty + sampleQty + damagedQty
        val totalGrossIssued = issuedQty + extraRequestedQty
        val netConsumed = (totalGrossIssued - returnedToWarehouseQty).coerceAtLeast(0.0)

        val baseQty = when {
            job.plannedQty > 0.0 -> job.plannedQty
            plannedFromLines > 0.0 -> plannedFromLines
            receivedQty > 0.0 -> receivedQty
            else -> requestedQty
        }
        val allowance = job.allowancePercent.coerceAtLeast(0.0)
        val allowedMax = baseQty * (1.0 + allowance / 100.0)
        val extraPct = if (baseQty > 0.0) round(((netConsumed - baseQty) / baseQty) * 10000.0) / 100.0 else 0.0

        val (statusColor, indicator) = when {
            totalGrossIssued <= 0.0 && totalWastage <= 0.0 -> "NEUTRAL" to "NO_USAGE"
            baseQty > 0.0 && netConsumed > allowedMax + 0.0001 -> "RED" to "EXCESS_USAGE"
            baseQty > 0.0 && netConsumed < baseQty - 0.0001 -> "GREEN" to "SAVINGS"
            else -> "GREEN" to "WITHIN_ALLOWANCE"
        }

        val producedQty = prodLines.sumOf { it.qty }
        val efficiencyPct = if (job.plannedQty > 0.0 && producedQty > 0.0) {
            round((producedQty / job.plannedQty) * 1000.0) / 10.0
        } else 0.0

        val totalCost = materialCostCents +
            job.labourCostCents.coerceAtLeast(0L) +
            job.packagingCostCents.coerceAtLeast(0L) +
            job.machineCostCents.coerceAtLeast(0L) +
            job.electricityCostCents.coerceAtLeast(0L) +
            job.otherCostCents.coerceAtLeast(0L)

        val basis = if (producedQty > 0.0) producedQty else job.plannedQty
        val costPerUnit = if (basis > 0.0) round(totalCost / basis).toLong() else 0L
        val pnl = if (job.orderRevenueCents > 0L && totalCost > 0L) job.orderRevenueCents - totalCost else null

        return ErpJobVarianceSummary(
            baseQty = baseQty,
            allowancePercent = allowance,
            allowedMaxQty = allowedMax,
            requestedQty = requestedQty,
            receivedQty = receivedQty,
            issuedQty = issuedQty,
            extraRequestedQty = extraRequestedQty,
            sweepingLossQty = sweepingLossQty,
            processLossQty = processLossQty,
            sampleQty = sampleQty,
            damagedQty = damagedQty,
            totalWastageAndSamplesQty = totalWastage,
            returnedToWarehouseQty = returnedToWarehouseQty,
            netConsumedQty = netConsumed,
            extraUsedPercent = extraPct,
            statusColor = statusColor,
            indicatorLabel = indicator,
            materialCostCents = materialCostCents,
            totalCostCents = totalCost,
            producedQty = producedQty,
            efficiencyPercent = efficiencyPct,
            costPerUnitCents = costPerUnit,
            profitOrLossCents = pnl
        )
    }

    val ORDER_STATUS_LIST = listOf(
        "DRAFT" to "Draft",
        "PENDING_APPROVAL" to "Pending Approval",
        "APPROVED" to "Approved",
        "MATERIALS_PENDING" to "Materials Pending",
        "READY_FOR_PRODUCTION" to "Ready for Production",
        "IN_PRODUCTION" to "In Production",
        "QUALITY_CHECKING" to "Quality Checking",
        "COMPLETED" to "Completed",
        "DELIVERED" to "Delivered",
        "CLOSED" to "Closed",
        "CANCELLED" to "Cancelled"
    )

    fun isOrderClosed(status: String): Boolean =
        status == "CLOSED" || status == "PCN_CLOSED" || status == "CANCELLED"

    fun formatOrderStatus(status: String): String = when (status) {
        "PCN_CLOSED" -> "Closed"
        "OPEN" -> "Approved"
        "REQUESTED" -> "Materials Pending"
        "RECEIVED" -> "Ready for Production"
        else -> ORDER_STATUS_LIST.firstOrNull { it.first == status }?.second ?: status.replace("_", " ")
    }

    val PURCHASE_STAGES = listOf(
        "PO_REQUEST" to "1. Purchase Request",
        "PO_APPROVED" to "2. Approved",
        "PO_ORDER" to "3. Purchase Order",
        "PO_RECEIVED" to "4. Goods Received",
        "PO_INSPECTED" to "5. Inspected",
        "PO_INVOICED" to "6. Supplier Invoice"
    )

    data class CloseCheckItem(
        val key: String,
        val label: String,
        val passed: Boolean,
        val detail: String,
        val required: Boolean
    )

    fun computeCloseChecklist(
        job: ErpJobOrderEntity,
        lines: List<ErpJobLineEntity>,
        summary: ErpJobVarianceSummary
    ): List<CloseCheckItem> {
        val qcLines = lines.filter { it.lineCategory == "QUALITY_CHECK" }
        val qcPassed = qcLines.any { it.checkedOk || it.approvalStatus == "APPROVED" }
        val qcFailed = qcLines.any { it.approvalStatus == "REJECTED" }
        val pendingApprovals = lines.count { it.approvalStatus == "PENDING" }
        return listOf(
            CloseCheckItem(
                "materials", "Material consumption recorded",
                summary.issuedQty + summary.extraRequestedQty > 0.0,
                if (summary.issuedQty + summary.extraRequestedQty > 0.0) "Net used: ${summary.netConsumedQty} ${job.unit}" else "No materials issued yet",
                true
            ),
            CloseCheckItem(
                "approvals", "Pending approvals resolved",
                pendingApprovals == 0,
                if (pendingApprovals == 0) "Zero pending requests" else "$pendingApprovals pending request(s)",
                true
            ),
            CloseCheckItem(
                "production", "Production output recorded",
                summary.producedQty > 0.0 || job.status == "COMPLETED" || job.status == "DELIVERED",
                if (summary.producedQty > 0.0) "Produced: ${summary.producedQty} / ${job.plannedQty} ${job.unit}" else "Log finished output",
                false
            ),
            CloseCheckItem(
                "returns", "Remaining material & returns checked",
                summary.returnedToWarehouseQty > 0.0 || summary.statusColor != "RED",
                if (summary.returnedToWarehouseQty > 0.0) "Returned: ${summary.returnedToWarehouseQty} ${job.unit}"
                else if (summary.statusColor == "RED") "Over limit (+${summary.extraUsedPercent}%) — verify return or note"
                else "Within expected limit",
                false
            ),
            CloseCheckItem(
                "quality", "Quality inspection passed",
                qcPassed && !qcFailed,
                if (qcPassed) "${qcLines.size} inspection(s) recorded" else if (qcFailed) "Failed QC needs rework" else "No QC check yet",
                false
            ),
            CloseCheckItem(
                "costing", "Final costing reviewed",
                summary.totalCostCents > 0L,
                if (summary.totalCostCents > 0L) "Production costs calculated" else "Enter material or labour costs",
                false
            )
        )
    }
}

