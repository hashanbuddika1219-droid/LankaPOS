package com.lankapos.app.data

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Query
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.round

/**
 * Offline-first Room + Cloud Firestore synchronized operational repository for Manufacturing ERP.
 * Handles Setup Records, Multi-Warehouse Inventory with Atomic Stock Transactions,
 * Job Orders, Dated Material/Batch Lifecycle, Wastage/Returns, QC, Suppliers/PO, and Costing.
 */
class ErpOpsRepository(
    private val context: Context,
    private val db: LankaPosDatabase
) {
    private val opsDao: ErpOpsDao = db.erpOpsDao()
    private val erpDao: ErpDao = db.erpDao()

    fun observeSetupRecords(shopId: String): Flow<List<ErpSetupRecordEntity>> = opsDao.observeSetupRecords(shopId)
    fun observeInventoryItems(shopId: String): Flow<List<ErpInventoryItemEntity>> = opsDao.observeInventoryItems(shopId)
    fun observeStockTxns(shopId: String): Flow<List<ErpStockTxnEntity>> = opsDao.observeStockTxns(shopId)
    fun observeJobOrders(shopId: String): Flow<List<ErpJobOrderEntity>> = opsDao.observeJobOrders(shopId)
    fun observeJobLines(shopId: String): Flow<List<ErpJobLineEntity>> = opsDao.observeJobLines(shopId)

    private fun currentUid(): String = runCatching { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }.getOrDefault("")
    private fun remoteShopId(localShopId: String): String =
        Regex("^u_[A-Za-z0-9]{1,10}_(.+)$").find(localShopId)?.groupValues?.getOrNull(1) ?: localShopId

    fun todayIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    suspend fun pullAllOpsFromCloud(localShopId: String) = withContext(Dispatchers.IO) {
        val uid = currentUid()
        if (uid.isBlank()) return@withContext
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return@withContext
        val rShopId = remoteShopId(localShopId)
        val shopRef = fs.collection("users").document(uid).collection("shops").document(rShopId)

        runCatching {
            val setupSnap = shopRef.collection("erpSetupRecords").get().await()
            if (!setupSnap.isEmpty) {
                val localById = opsDao.getSetupRecords(localShopId).associateBy { it.id }
                val upserts = setupSnap.documents.mapNotNull { d ->
                    val id = d.getString("id")?.takeIf { it.isNotBlank() } ?: d.id
                    val rUpd = d.getLong("updatedAt") ?: 0L
                    if (localById[id] != null && localById[id]!!.updatedAt >= rUpd) null else ErpSetupRecordEntity(
                        id = id,
                        shopId = localShopId,
                        kind = d.getString("kind") ?: "DEPARTMENT",
                        code = d.getString("code").orEmpty(),
                        name = d.getString("name").orEmpty().ifBlank { "Record" },
                        parentId = d.getString("parentId").orEmpty(),
                        detailsJson = d.getString("detailsJson") ?: "{}",
                        isActive = d.getBoolean("isActive") ?: true,
                        isSample = d.getBoolean("isSample") ?: false,
                        createdAt = d.getLong("createdAt") ?: rUpd,
                        updatedAt = rUpd
                    )
                }
                if (upserts.isNotEmpty()) opsDao.upsertSetupRecords(upserts)
            }

            val itemSnap = shopRef.collection("erpInventoryItems").get().await()
            if (!itemSnap.isEmpty) {
                val localById = opsDao.getInventoryItems(localShopId).associateBy { it.id }
                val upserts = itemSnap.documents.mapNotNull { d ->
                    val id = d.getString("id")?.takeIf { it.isNotBlank() } ?: d.id
                    val rUpd = d.getLong("updatedAt") ?: 0L
                    if (localById[id] != null && localById[id]!!.updatedAt >= rUpd) null else ErpInventoryItemEntity(
                        id = id,
                        shopId = localShopId,
                        code = d.getString("code").orEmpty(),
                        name = d.getString("name").orEmpty().ifBlank { "Item" },
                        itemType = d.getString("itemType") ?: "Raw Material",
                        unit = d.getString("unit") ?: "pcs",
                        barcode = d.getString("barcode").orEmpty(),
                        qrCode = d.getString("qrCode").orEmpty(),
                        warehouseId = d.getString("warehouseId").orEmpty(),
                        warehouseName = d.getString("warehouseName").orEmpty(),
                        locationName = d.getString("locationName").orEmpty(),
                        batchNumber = d.getString("batchNumber").orEmpty(),
                        serialNumber = d.getString("serialNumber").orEmpty(),
                        expiryDate = d.getString("expiryDate").orEmpty(),
                        currentStock = d.getDouble("currentStock") ?: 0.0,
                        minStock = d.getDouble("minStock") ?: 0.0,
                        maxStock = d.getDouble("maxStock") ?: 0.0,
                        unitCostCents = d.getLong("unitCostCents") ?: 0L,
                        customValuesJson = d.getString("customValuesJson") ?: "{}",
                        isArchived = d.getBoolean("isArchived") ?: false,
                        isSample = d.getBoolean("isSample") ?: false,
                        createdAt = d.getLong("createdAt") ?: rUpd,
                        updatedAt = rUpd
                    )
                }
                if (upserts.isNotEmpty()) opsDao.upsertInventoryItems(upserts)
            }

            val txnSnap = shopRef.collection("erpStockTxns").orderBy("createdAt", Query.Direction.DESCENDING).limit(150).get().await()
            if (!txnSnap.isEmpty) {
                opsDao.insertStockTxns(txnSnap.documents.map { d ->
                    ErpStockTxnEntity(
                        id = d.getString("id")?.takeIf { it.isNotBlank() } ?: d.id,
                        shopId = localShopId,
                        itemId = d.getString("itemId").orEmpty(),
                        itemName = d.getString("itemName").orEmpty(),
                        warehouseId = d.getString("warehouseId").orEmpty(),
                        warehouseName = d.getString("warehouseName").orEmpty(),
                        txnType = d.getString("txnType") ?: "RECEIVE",
                        qtyDelta = d.getDouble("qtyDelta") ?: 0.0,
                        balanceAfter = d.getDouble("balanceAfter") ?: 0.0,
                        unit = d.getString("unit") ?: "pcs",
                        unitCostCents = d.getLong("unitCostCents") ?: 0L,
                        jobOrderId = d.getString("jobOrderId").orEmpty(),
                        jobNumber = d.getString("jobNumber").orEmpty(),
                        batchNumber = d.getString("batchNumber").orEmpty(),
                        txnDate = d.getString("txnDate").orEmpty(),
                        actorName = d.getString("actorName").orEmpty(),
                        notes = d.getString("notes").orEmpty(),
                        createdAt = d.getLong("createdAt") ?: 0L
                    )
                })
            }

            val jobSnap = shopRef.collection("erpJobOrders").get().await()
            if (!jobSnap.isEmpty) {
                val localById = opsDao.getJobOrders(localShopId).associateBy { it.id }
                val upserts = jobSnap.documents.mapNotNull { d ->
                    val id = d.getString("id")?.takeIf { it.isNotBlank() } ?: d.id
                    val rUpd = d.getLong("updatedAt") ?: 0L
                    if (localById[id] != null && localById[id]!!.updatedAt >= rUpd) null else ErpJobOrderEntity(
                        id = id,
                        shopId = localShopId,
                        jobNumber = d.getString("jobNumber").orEmpty().ifBlank { "JOB" },
                        orderType = d.getString("orderType") ?: "Company Order",
                        customerOrRef = d.getString("customerOrRef").orEmpty(),
                        departmentName = d.getString("departmentName").orEmpty(),
                        productionAreaName = d.getString("productionAreaName").orEmpty(),
                        supervisorName = d.getString("supervisorName").orEmpty(),
                        batchOrBlendNo = d.getString("batchOrBlendNo").orEmpty(),
                        batchOrBlendName = d.getString("batchOrBlendName").orEmpty(),
                        description = d.getString("description").orEmpty(),
                        plannedQty = d.getDouble("plannedQty") ?: 0.0,
                        unit = d.getString("unit") ?: "pcs",
                        allowancePercent = d.getDouble("allowancePercent") ?: 2.0,
                        priority = d.getString("priority") ?: "NORMAL",
                        startDate = d.getString("startDate").orEmpty(),
                        expectedDate = d.getString("expectedDate").orEmpty(),
                        completedDate = d.getString("completedDate").orEmpty(),
                        status = d.getString("status") ?: "OPEN",
                        orderRevenueCents = d.getLong("orderRevenueCents") ?: 0L,
                        labourCostCents = d.getLong("labourCostCents") ?: 0L,
                        packagingCostCents = d.getLong("packagingCostCents") ?: 0L,
                        machineCostCents = d.getLong("machineCostCents") ?: 0L,
                        electricityCostCents = d.getLong("electricityCostCents") ?: 0L,
                        otherCostCents = d.getLong("otherCostCents") ?: 0L,
                        notes = d.getString("notes").orEmpty(),
                        customValuesJson = d.getString("customValuesJson") ?: "{}",
                        isSample = d.getBoolean("isSample") ?: false,
                        createdAt = d.getLong("createdAt") ?: rUpd,
                        updatedAt = rUpd
                    )
                }
                if (upserts.isNotEmpty()) opsDao.upsertJobOrders(upserts)
            }

            val lineSnap = shopRef.collection("erpJobLines").orderBy("createdAt", Query.Direction.DESCENDING).limit(300).get().await()
            if (!lineSnap.isEmpty) {
                val localById = opsDao.getJobLines(localShopId).associateBy { it.id }
                val upserts = lineSnap.documents.mapNotNull { d ->
                    val id = d.getString("id")?.takeIf { it.isNotBlank() } ?: d.id
                    val rUpd = d.getLong("updatedAt") ?: 0L
                    if (localById[id] != null && localById[id]!!.updatedAt >= rUpd) null else ErpJobLineEntity(
                        id = id,
                        shopId = localShopId,
                        jobOrderId = d.getString("jobOrderId").orEmpty(),
                        jobNumber = d.getString("jobNumber").orEmpty(),
                        lineCategory = d.getString("lineCategory") ?: "MATERIAL",
                        stage = d.getString("stage") ?: "REQUESTED",
                        itemId = d.getString("itemId").orEmpty(),
                        itemName = d.getString("itemName").orEmpty().ifBlank { "Material" },
                        batchRef = d.getString("batchRef").orEmpty(),
                        warehouseId = d.getString("warehouseId").orEmpty(),
                        warehouseName = d.getString("warehouseName").orEmpty(),
                        unit = d.getString("unit") ?: "pcs",
                        eventDate = d.getString("eventDate").orEmpty().ifBlank { todayIso() },
                        plannedQty = d.getDouble("plannedQty") ?: 0.0,
                        qty = d.getDouble("qty") ?: 0.0,
                        allowancePercent = d.getDouble("allowancePercent") ?: 0.0,
                        sweepingLossQty = d.getDouble("sweepingLossQty") ?: 0.0,
                        processLossQty = d.getDouble("processLossQty") ?: 0.0,
                        sampleQty = d.getDouble("sampleQty") ?: 0.0,
                        damagedQty = d.getDouble("damagedQty") ?: 0.0,
                        returnQty = d.getDouble("returnQty") ?: 0.0,
                        approvedQty = d.getDouble("approvedQty") ?: 0.0,
                        rejectedQty = d.getDouble("rejectedQty") ?: 0.0,
                        unitCostCents = d.getLong("unitCostCents") ?: 0L,
                        checkedOk = d.getBoolean("checkedOk") ?: false,
                        approvalStatus = d.getString("approvalStatus") ?: "APPROVED",
                        performedBy = d.getString("performedBy").orEmpty(),
                        receivedBy = d.getString("receivedBy").orEmpty(),
                        remarks = d.getString("remarks").orEmpty(),
                        createdAt = d.getLong("createdAt") ?: rUpd,
                        updatedAt = rUpd
                    )
                }
                if (upserts.isNotEmpty()) opsDao.upsertJobLines(upserts)
            }
        }
    }

    suspend fun saveSetupRecord(
        shopId: String,
        kind: String,
        code: String,
        name: String,
        detailsJson: String = "{}",
        actorName: String
    ): ErpSetupRecordEntity = withContext(Dispatchers.IO) {
        val clean = name.trim().take(160)
        require(clean.isNotEmpty()) { "Name is required" }
        val now = System.currentTimeMillis()
        val rec = ErpSetupRecordEntity(
            id = "setup_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            kind = kind,
            code = code.trim().take(64),
            name = clean,
            detailsJson = detailsJson.take(4000),
            createdAt = now,
            updatedAt = now
        )
        opsDao.upsertSetupRecord(rec)
        pushSetupRecord(rec)
        logAudit(shopId, actorName, "${kind}_CREATE", "erpSetupRecords", rec.id, "Created $kind \"$clean\".")
        rec
    }

    suspend fun deleteSetupRecord(rec: ErpSetupRecordEntity, actorName: String) = withContext(Dispatchers.IO) {
        opsDao.deleteSetupRecord(rec.shopId, rec.id)
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context)
        if (uid.isNotBlank() && fs != null) {
            runCatching {
                fs.collection("users").document(uid).collection("shops").document(remoteShopId(rec.shopId))
                    .collection("erpSetupRecords").document(rec.id).delete().await()
            }
        }
        logAudit(rec.shopId, actorName, "${rec.kind}_DELETE", "erpSetupRecords", rec.id, "Deleted ${rec.kind} \"${rec.name}\".")
    }

    suspend fun saveInventoryItem(
        shopId: String,
        name: String,
        code: String,
        itemType: String,
        unit: String,
        warehouseId: String,
        warehouseName: String,
        batchNumber: String,
        openingStock: Double,
        minStock: Double,
        unitCostCents: Long,
        actorName: String
    ): ErpInventoryItemEntity = withContext(Dispatchers.IO) {
        val clean = name.trim().take(200)
        require(clean.isNotEmpty()) { "Item name is required" }
        val now = System.currentTimeMillis()
        val finalCode = code.trim().ifBlank { "ITM-${(1000..9999).random()}" }.take(64)
        val item = ErpInventoryItemEntity(
            id = "erpitem_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            code = finalCode,
            name = clean,
            itemType = itemType.ifBlank { "Raw Material" }.take(64),
            unit = unit.ifBlank { "pcs" }.take(32),
            barcode = finalCode,
            qrCode = "ERP:$finalCode",
            warehouseId = warehouseId.take(128),
            warehouseName = warehouseName.take(160),
            batchNumber = batchNumber.trim().take(100),
            currentStock = openingStock,
            minStock = minStock.coerceAtLeast(0.0),
            unitCostCents = unitCostCents.coerceAtLeast(0L),
            createdAt = now,
            updatedAt = now
        )
        opsDao.upsertInventoryItem(item)
        pushInventoryItem(item)
        logAudit(shopId, actorName, "ITEM_CREATE", "erpInventoryItems", item.id, "Added ${item.itemType} \"$clean\" ($openingStock ${item.unit}).")
        item
    }

    suspend fun recordAtomicStockTxn(
        shopId: String,
        itemId: String,
        txnType: String,
        qtyDelta: Double,
        txnDate: String,
        jobOrderId: String = "",
        jobNumber: String = "",
        notes: String = "",
        allowNegativeStock: Boolean = false,
        actorName: String
    ): ErpStockTxnEntity = withContext(Dispatchers.IO) {
        val item = opsDao.getInventoryItem(shopId, itemId) ?: error("Inventory item not found")
        val nextBal = round((item.currentStock + qtyDelta) * 1000.0) / 1000.0
        if (!allowNegativeStock && nextBal < -0.0001) {
            error("Insufficient stock for \"${item.name}\" (Available: ${item.currentStock} ${item.unit}).")
        }
        val now = System.currentTimeMillis()
        val updatedItem = item.copy(currentStock = nextBal, updatedAt = maxOf(now, item.createdAt))
        val txn = ErpStockTxnEntity(
            id = "stx_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            itemId = item.id,
            itemName = item.name.take(200),
            warehouseId = item.warehouseId,
            warehouseName = item.warehouseName,
            txnType = txnType,
            qtyDelta = round(qtyDelta * 1000.0) / 1000.0,
            balanceAfter = nextBal,
            unit = item.unit,
            unitCostCents = item.unitCostCents,
            jobOrderId = jobOrderId.take(128),
            jobNumber = jobNumber.take(64),
            batchNumber = item.batchNumber,
            txnDate = txnDate.ifBlank { todayIso() }.take(32),
            actorName = actorName.take(120),
            notes = notes.trim().take(500),
            createdAt = now
        )
        opsDao.applyAtomicStockTxn(updatedItem, txn)
        pushInventoryItem(updatedItem)
        pushStockTxn(txn)
        logAudit(shopId, actorName, "STOCK_$txnType", "erpStockTxns", txn.id, "$txnType ${txn.qtyDelta} ${txn.unit} of \"${item.name}\" (Bal: $nextBal).")
        txn
    }

    suspend fun saveJobOrder(
        shopId: String,
        existing: ErpJobOrderEntity?,
        jobNumber: String,
        orderType: String,
        plannedQty: Double,
        unit: String,
        allowancePercent: Double,
        batchOrBlendNo: String,
        batchOrBlendName: String,
        productionAreaName: String,
        startDate: String,
        status: String = existing?.status ?: "OPEN",
        actorName: String
    ): ErpJobOrderEntity = withContext(Dispatchers.IO) {
        val cleanNo = jobNumber.trim().ifBlank { "JOB-${1001 + opsDao.getJobOrders(shopId).size}" }.take(64)
        val now = System.currentTimeMillis()
        val job = (existing ?: ErpJobOrderEntity(
            id = "job_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            jobNumber = cleanNo,
            createdAt = now
        )).copy(
            jobNumber = cleanNo,
            orderType = orderType.ifBlank { "Company Order" }.take(80),
            plannedQty = plannedQty.coerceAtLeast(0.0),
            unit = unit.ifBlank { "pcs" }.take(32),
            allowancePercent = allowancePercent.coerceIn(0.0, 100.0),
            batchOrBlendNo = batchOrBlendNo.trim().take(100),
            batchOrBlendName = batchOrBlendName.trim().take(160),
            productionAreaName = productionAreaName.trim().take(120),
            startDate = startDate.ifBlank { todayIso() }.take(32),
            completedDate = if (status == "COMPLETED" || status == "PCN_CLOSED") todayIso() else existing?.completedDate.orEmpty(),
            status = status,
            updatedAt = maxOf(now, existing?.createdAt ?: now)
        )
        opsDao.upsertJobOrder(job)
        pushJobOrder(job)
        logAudit(shopId, actorName, if (existing == null) "JOB_CREATE" else "JOB_UPDATE", "erpJobOrders", job.id, "${if (existing == null) "Created" else "Updated"} Job #$cleanNo ($status).")
        job
    }

    suspend fun saveJobCosts(
        job: ErpJobOrderEntity,
        revenueCents: Long,
        labourCents: Long,
        packagingCents: Long,
        machineCents: Long,
        electricityCents: Long,
        otherCents: Long,
        actorName: String
    ) = withContext(Dispatchers.IO) {
        val updated = job.copy(
            orderRevenueCents = revenueCents.coerceAtLeast(0L),
            labourCostCents = labourCents.coerceAtLeast(0L),
            packagingCostCents = packagingCents.coerceAtLeast(0L),
            machineCostCents = machineCents.coerceAtLeast(0L),
            electricityCostCents = electricityCents.coerceAtLeast(0L),
            otherCostCents = otherCents.coerceAtLeast(0L),
            updatedAt = maxOf(System.currentTimeMillis(), job.createdAt)
        )
        opsDao.upsertJobOrder(updated)
        pushJobOrder(updated)
        logAudit(job.shopId, actorName, "JOB_COST_UPDATE", "erpJobOrders", job.id, "Updated cost & revenue sheet for Job #${job.jobNumber}.")
    }

    suspend fun recordJobLine(
        shopId: String,
        jobOrderId: String,
        jobNumber: String,
        lineCategory: String,
        stage: String,
        itemId: String,
        itemName: String,
        batchRef: String,
        warehouseName: String,
        unit: String,
        eventDate: String,
        qty: Double,
        sweepingLossQty: Double = 0.0,
        processLossQty: Double = 0.0,
        sampleQty: Double = 0.0,
        damagedQty: Double = 0.0,
        returnQty: Double = 0.0,
        approvedQty: Double = 0.0,
        rejectedQty: Double = 0.0,
        unitCostCents: Long = 0L,
        checkedOk: Boolean = false,
        remarks: String = "",
        syncStock: Boolean = true,
        allowNegativeStock: Boolean = false,
        actorName: String
    ): ErpJobLineEntity = withContext(Dispatchers.IO) {
        val cleanName = itemName.trim().take(200)
        require(cleanName.isNotEmpty()) { "Material / Item name is required" }
        val cleanDate = eventDate.trim().ifBlank { todayIso() }.take(32)

        if (syncStock && itemId.isNotBlank()) {
            when (stage) {
                "ISSUED", "EXTRA_REQUEST" -> if (qty > 0.0) {
                    recordAtomicStockTxn(shopId, itemId, "ISSUE", -qty, cleanDate, jobOrderId, jobNumber, "$stage Job #$jobNumber $remarks", allowNegativeStock, actorName)
                }
                "RETURN_TO_WAREHOUSE" -> {
                    val ret = if (returnQty > 0.0) returnQty else qty
                    if (ret > 0.0) recordAtomicStockTxn(shopId, itemId, "RETURN", ret, cleanDate, jobOrderId, jobNumber, "Return Job #$jobNumber $remarks", true, actorName)
                }
                "RECEIVED", "PO_ORDER", "PRODUCTION_RUN" -> if (qty > 0.0) {
                    recordAtomicStockTxn(shopId, itemId, "RECEIVE", qty, cleanDate, jobOrderId, jobNumber, "$stage Job #$jobNumber $remarks", true, actorName)
                }
            }
        }

        val now = System.currentTimeMillis()
        val line = ErpJobLineEntity(
            id = "jline_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            jobOrderId = jobOrderId.take(128),
            jobNumber = jobNumber.take(64),
            lineCategory = lineCategory,
            stage = stage,
            itemId = itemId.take(128),
            itemName = cleanName,
            batchRef = batchRef.trim().take(120),
            warehouseName = warehouseName.trim().take(160),
            unit = unit.ifBlank { "pcs" }.take(32),
            eventDate = cleanDate,
            qty = qty.coerceAtLeast(0.0),
            sweepingLossQty = sweepingLossQty.coerceAtLeast(0.0),
            processLossQty = processLossQty.coerceAtLeast(0.0),
            sampleQty = sampleQty.coerceAtLeast(0.0),
            damagedQty = damagedQty.coerceAtLeast(0.0),
            returnQty = returnQty.coerceAtLeast(0.0),
            approvedQty = approvedQty.coerceAtLeast(0.0),
            rejectedQty = rejectedQty.coerceAtLeast(0.0),
            unitCostCents = unitCostCents.coerceAtLeast(0L),
            checkedOk = checkedOk,
            approvalStatus = if (stage == "REQUESTED" || stage == "EXTRA_REQUEST") "PENDING" else "APPROVED",
            performedBy = actorName.take(120),
            remarks = remarks.trim().take(1000),
            createdAt = now,
            updatedAt = now
        )
        opsDao.upsertJobLine(line)
        pushJobLine(line)
        logAudit(shopId, actorName, "JOB_$stage", "erpJobLines", line.id, "$stage ($cleanDate): $cleanName [Job #$jobNumber].")
        line
    }

    suspend fun approveOrRejectLine(line: ErpJobLineEntity, status: String, actorName: String) = withContext(Dispatchers.IO) {
        val updated = line.copy(
            approvalStatus = status,
            checkedOk = status == "APPROVED",
            approvedQty = if (status == "APPROVED") line.qty else 0.0,
            updatedAt = maxOf(System.currentTimeMillis(), line.createdAt)
        )
        opsDao.upsertJobLine(updated)
        pushJobLine(updated)
        logAudit(line.shopId, actorName, "LINE_$status", "erpJobLines", line.id, "$status ${line.stage} for \"${line.itemName}\".")
    }

    suspend fun updateSettingsWorkflow(
        shopId: String,
        orderTypesCsv: String,
        stagesCsv: String,
        unitsCsv: String,
        allowNegativeStock: Boolean,
        actorName: String
    ) = withContext(Dispatchers.IO) {
        val existing = erpDao.getSettings(shopId) ?: ErpSettingsEntity(shopId = shopId)
        val next = existing.copy(
            orderTypesCsv = orderTypesCsv,
            productionStagesCsv = stagesCsv,
            measurementUnitsCsv = unitsCsv,
            allowNegativeStock = allowNegativeStock,
            updatedAt = System.currentTimeMillis()
        )
        erpDao.upsertSettings(next)
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context)
        if (uid.isNotBlank() && fs != null) {
            val rShopId = remoteShopId(shopId)
            val map = mapOf(
                "id" to "default",
                "shopId" to rShopId,
                "ownerUid" to uid,
                "companyLogoUrl" to next.companyLogoUrl,
                "registrationDetails" to next.registrationDetails,
                "currency" to next.currency,
                "timeZone" to next.timeZone,
                "dateFormat" to next.dateFormat,
                "language" to next.language,
                "measurementUnits" to next.measurementUnitsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "allowNegativeStock" to next.allowNegativeStock,
                "orderTypes" to next.orderTypesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "orderStatuses" to next.orderStatusesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "productionStages" to next.productionStagesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "inventoryTypes" to next.inventoryTypesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "dashboardWidgets" to next.dashboardWidgetsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
                "sampleInitialized" to next.sampleInitialized,
                "updatedAt" to next.updatedAt
            )
            runCatching {
                fs.collection("users").document(uid).collection("shops").document(rShopId)
                    .collection("erpSettings").document("default").set(map).await()
            }
        }
        logAudit(shopId, actorName, "SETTINGS_UPDATE", "erpSettings", "default", "Updated ERP workflow policies & units.")
    }

    private suspend fun logAudit(shopId: String, actorName: String, action: String, entityType: String, entityId: String, summary: String) {
        val uid = currentUid()
        val log = ErpAuditLogEntity(
            id = "erplog_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            actorUid = uid,
            actorName = actorName.ifBlank { "Company Admin" }.take(120),
            actorRole = "Company Owner",
            action = action.take(64),
            entityType = entityType.take(64),
            entityId = entityId.take(128),
            summary = summary.take(500),
            createdAt = System.currentTimeMillis()
        )
        erpDao.insertAuditLog(log)
        val fs = FirebaseBootstrap.firestoreOrNull(context)
        if (uid.isNotBlank() && fs != null) {
            val rShopId = remoteShopId(shopId)
            runCatching {
                fs.collection("users").document(uid).collection("shops").document(rShopId)
                    .collection("erpAuditLogs").document(log.id).set(
                        mapOf(
                            "id" to log.id, "shopId" to rShopId, "ownerUid" to uid, "actorUid" to uid,
                            "actorName" to log.actorName, "actorRole" to log.actorRole,
                            "action" to log.action, "entityType" to log.entityType, "entityId" to log.entityId,
                            "summary" to log.summary, "createdAt" to log.createdAt
                        )
                    ).await()
            }
        }
    }

    private suspend fun pushSetupRecord(r: ErpSetupRecordEntity) {
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        if (uid.isBlank()) return
        val rShopId = remoteShopId(r.shopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpSetupRecords").document(r.id).set(
                    mapOf(
                        "id" to r.id, "shopId" to rShopId, "ownerUid" to uid, "kind" to r.kind,
                        "code" to r.code, "name" to r.name, "parentId" to r.parentId,
                        "detailsJson" to r.detailsJson, "isActive" to r.isActive, "isSample" to r.isSample,
                        "createdAt" to r.createdAt, "updatedAt" to r.updatedAt
                    )
                ).await()
        }
    }

    private suspend fun pushInventoryItem(i: ErpInventoryItemEntity) {
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        if (uid.isBlank()) return
        val rShopId = remoteShopId(i.shopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpInventoryItems").document(i.id).set(
                    mapOf(
                        "id" to i.id, "shopId" to rShopId, "ownerUid" to uid, "code" to i.code,
                        "name" to i.name, "itemType" to i.itemType, "unit" to i.unit,
                        "barcode" to i.barcode, "qrCode" to i.qrCode, "warehouseId" to i.warehouseId,
                        "warehouseName" to i.warehouseName, "locationName" to i.locationName,
                        "batchNumber" to i.batchNumber, "serialNumber" to i.serialNumber, "expiryDate" to i.expiryDate,
                        "currentStock" to i.currentStock, "minStock" to i.minStock, "maxStock" to i.maxStock,
                        "unitCostCents" to i.unitCostCents, "customValuesJson" to i.customValuesJson,
                        "isArchived" to i.isArchived, "isSample" to i.isSample,
                        "createdAt" to i.createdAt, "updatedAt" to i.updatedAt
                    )
                ).await()
        }
    }

    private suspend fun pushStockTxn(t: ErpStockTxnEntity) {
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        if (uid.isBlank()) return
        val rShopId = remoteShopId(t.shopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpStockTxns").document(t.id).set(
                    mapOf(
                        "id" to t.id, "shopId" to rShopId, "ownerUid" to uid, "itemId" to t.itemId,
                        "itemName" to t.itemName, "warehouseId" to t.warehouseId, "warehouseName" to t.warehouseName,
                        "txnType" to t.txnType, "qtyDelta" to t.qtyDelta, "balanceAfter" to t.balanceAfter,
                        "unit" to t.unit, "unitCostCents" to t.unitCostCents, "jobOrderId" to t.jobOrderId,
                        "jobNumber" to t.jobNumber, "batchNumber" to t.batchNumber, "txnDate" to t.txnDate,
                        "actorName" to t.actorName, "notes" to t.notes, "createdAt" to t.createdAt
                    )
                ).await()
        }
    }

    private suspend fun pushJobOrder(j: ErpJobOrderEntity) {
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        if (uid.isBlank()) return
        val rShopId = remoteShopId(j.shopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpJobOrders").document(j.id).set(
                    mapOf(
                        "id" to j.id, "shopId" to rShopId, "ownerUid" to uid, "jobNumber" to j.jobNumber,
                        "orderType" to j.orderType, "customerOrRef" to j.customerOrRef,
                        "departmentName" to j.departmentName, "productionAreaName" to j.productionAreaName,
                        "supervisorName" to j.supervisorName, "batchOrBlendNo" to j.batchOrBlendNo,
                        "batchOrBlendName" to j.batchOrBlendName, "description" to j.description,
                        "plannedQty" to j.plannedQty, "unit" to j.unit, "allowancePercent" to j.allowancePercent,
                        "priority" to j.priority, "startDate" to j.startDate, "expectedDate" to j.expectedDate,
                        "completedDate" to j.completedDate, "status" to j.status,
                        "orderRevenueCents" to j.orderRevenueCents, "labourCostCents" to j.labourCostCents,
                        "packagingCostCents" to j.packagingCostCents, "machineCostCents" to j.machineCostCents,
                        "electricityCostCents" to j.electricityCostCents, "otherCostCents" to j.otherCostCents,
                        "notes" to j.notes, "customValuesJson" to j.customValuesJson, "isSample" to j.isSample,
                        "createdAt" to j.createdAt, "updatedAt" to j.updatedAt
                    )
                ).await()
        }
    }

    private suspend fun pushJobLine(l: ErpJobLineEntity) {
        val uid = currentUid()
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        if (uid.isBlank()) return
        val rShopId = remoteShopId(l.shopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpJobLines").document(l.id).set(
                    mapOf(
                        "id" to l.id, "shopId" to rShopId, "ownerUid" to uid, "jobOrderId" to l.jobOrderId,
                        "jobNumber" to l.jobNumber, "lineCategory" to l.lineCategory, "stage" to l.stage,
                        "itemId" to l.itemId, "itemName" to l.itemName, "batchRef" to l.batchRef,
                        "warehouseId" to l.warehouseId, "warehouseName" to l.warehouseName, "unit" to l.unit,
                        "eventDate" to l.eventDate, "plannedQty" to l.plannedQty, "qty" to l.qty,
                        "allowancePercent" to l.allowancePercent, "sweepingLossQty" to l.sweepingLossQty,
                        "processLossQty" to l.processLossQty, "sampleQty" to l.sampleQty,
                        "damagedQty" to l.damagedQty, "returnQty" to l.returnQty,
                        "approvedQty" to l.approvedQty, "rejectedQty" to l.rejectedQty,
                        "unitCostCents" to l.unitCostCents, "checkedOk" to l.checkedOk,
                        "approvalStatus" to l.approvalStatus, "performedBy" to l.performedBy,
                        "receivedBy" to l.receivedBy, "remarks" to l.remarks,
                        "createdAt" to l.createdAt, "updatedAt" to l.updatedAt
                    )
                ).await()
        }
    }
}
