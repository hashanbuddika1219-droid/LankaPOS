package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import com.lankapos.app.export.ErpReportExporter
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ErpOpsCallbacks(
    val onSaveSetupRecord: (kind: String, code: String, name: String, detailsJson: String) -> Unit,
    val onDeleteSetupRecord: (ErpSetupRecordEntity) -> Unit,
    val onSaveInventoryItem: (
        name: String, code: String, itemType: String, unit: String,
        warehouseId: String, warehouseName: String, batchNumber: String,
        openingStock: Double, minStock: Double, unitCostCents: Long
    ) -> Unit,
    val onRecordStockTxn: (
        itemId: String, txnType: String, qtyDelta: Double, txnDate: String, jobNumber: String, notes: String
    ) -> Unit,
    val onSaveJobOrder: (
        existing: ErpJobOrderEntity?, jobNumber: String, orderType: String, plannedQty: Double,
        unit: String, allowancePercent: Double, batchOrBlendNo: String, batchOrBlendName: String,
        productionAreaName: String, startDate: String, status: String
    ) -> Unit,
    val onSaveJobCosts: (
        job: ErpJobOrderEntity, revenueCents: Long, labourCents: Long, packagingCents: Long,
        machineCents: Long, electricityCents: Long, otherCents: Long
    ) -> Unit,
    val onRecordJobLine: (
        jobOrderId: String, jobNumber: String, lineCategory: String, stage: String,
        itemId: String, itemName: String, batchRef: String, warehouseName: String, unit: String,
        eventDate: String, qty: Double, sweepingLossQty: Double, processLossQty: Double,
        sampleQty: Double, damagedQty: Double, returnQty: Double, approvedQty: Double,
        rejectedQty: Double, unitCostCents: Long, checkedOk: Boolean, remarks: String, syncStock: Boolean
    ) -> Unit,
    val onApproveOrRejectLine: (ErpJobLineEntity, String) -> Unit,
    val onUpdateWorkflowSettings: (orderTypesCsv: String, stagesCsv: String, unitsCsv: String, allowNegativeStock: Boolean) -> Unit
)

private fun todayDateIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

private val STANDARD_ERP_UNITS = listOf(
    "pcs", "kg", "g", "mg", "ton",
    "L", "ml",
    "m", "cm", "mm", "ft",
    "box", "carton", "pack", "bag", "roll", "sheet", "bundle", "bottle", "jar", "drum", "tray",
    "set", "pair", "dozen", "pallet", "unit"
)

@Composable
private fun ErpUnitDropdown(
    value: String,
    onValueChange: (String) -> Unit,
    companyUnitsCsv: String?,
    label: String = "Unit",
    modifier: Modifier = Modifier
) {
    val options = remember(companyUnitsCsv, value) {
        val merged = linkedMapOf<String, String>()
        fun addUnit(raw: String) {
            val clean = raw.trim()
            if (clean.isNotBlank()) {
                merged.putIfAbsent(clean.lowercase(Locale.US), clean)
            }
        }
        companyUnitsCsv?.split(",")?.forEach(::addUnit)
        STANDARD_ERP_UNITS.forEach(::addUnit)
        if (value.isNotBlank()) addUnit(value)
        merged.values.map { PosDropdownOption(it, it) }
    }
    PosDropdownField(
        label = label,
        selectedLabel = value.ifBlank { "pcs" },
        options = options,
        allowCustom = true,
        onSelect = { onValueChange(it.value) },
        modifier = modifier
    )
}

@Composable
fun ManufacturingErpLiveModuleBody(
    shop: ShopEntity,
    moduleKey: String,
    settings: ErpSettingsEntity?,
    setupRecords: List<ErpSetupRecordEntity>,
    items: List<ErpInventoryItemEntity>,
    stockTxns: List<ErpStockTxnEntity>,
    jobOrders: List<ErpJobOrderEntity>,
    jobLines: List<ErpJobLineEntity>,
    ops: ErpOpsCallbacks
) {
    val cur = settings?.currency?.ifBlank { shop.currency } ?: shop.currency
    when (moduleKey) {
        "job_orders", "material_requests", "material_receiving", "material_issuing", "material_returns", "wastage" ->
            ErpJobOrdersAndroidView(shop.name, cur, moduleKey, settings, setupRecords, items, jobOrders, jobLines, ops)
        "production" ->
            ErpProductionAndBomAndroidView(setupRecords, jobOrders, jobLines, ops)
        "inventory", "warehouses", "materials", "products" ->
            ErpInventoryAndroidView(cur, moduleKey, settings, setupRecords, items, stockTxns, ops)
        "quality_control" ->
            ErpQualityAndroidView(jobOrders, jobLines, ops)
        "purchases" ->
            ErpPurchasingPipelineAndroidView(cur, setupRecords, items, jobLines, ops)
        "suppliers" ->
            ErpSuppliersAndPoAndroidView(cur, settings, setupRecords, items, jobLines, ops)
        "customers" ->
            ErpCustomersAndroidView(cur, setupRecords, jobOrders, ops)
        "costing" ->
            ErpCostingAndroidView(cur, jobOrders, jobLines)
        "settings", "employees" ->
            ErpSetupAndCustomFieldsAndroidView(moduleKey, settings, setupRecords, ops)
        "reports" ->
            ErpReportsAndroidView(shop.name, cur, jobOrders, jobLines, items)
    }
}


private val ERP_QUICK_STAGES = listOf(
    "ISSUED" to "Issue Material",
    "REQUESTED" to "Request",
    "RECEIVED" to "Receive OK",
    "EXTRA_REQUEST" to "Extra Need",
    "WASTAGE_LOG" to "Log Loss",
    "RETURN_TO_WAREHOUSE" to "Return Stock",
    "PRODUCTION_RUN" to "Output"
)

private fun erpStageLabel(stage: String): String = when (stage) {
    "REQUESTED" -> "Request"
    "RECEIVED" -> "Receive & Check"
    "ISSUED" -> "Issue Material"
    "EXTRA_REQUEST" -> "Extra Request"
    "WASTAGE_LOG" -> "Loss & Samples"
    "RETURN_TO_WAREHOUSE" -> "Return Stock"
    "PRODUCTION_RUN" -> "Production Output"
    "QC_INSPECTION" -> "Quality Check"
    "PO_ORDER" -> "Purchase Order"
    else -> stage.replace("_", " ")
}

private fun erpStageColor(stage: String): Color = when (stage) {
    "ISSUED" -> BrandBlue
    "RECEIVED" -> EmeraldPay
    "RETURN_TO_WAREHOUSE" -> Color(0xFF0D9488)
    "EXTRA_REQUEST" -> RoseDanger
    "WASTAGE_LOG" -> AmberWarn
    "PRODUCTION_RUN" -> Color(0xFF7C3AED)
    else -> Color(0xFF475569)
}

@Composable
private fun ErpStatBox(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                value,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (valueColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ErpJobStepCard(
    num: String,
    title: String,
    desc: String,
    count: Int,
    accent: Color,
    actions: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (count > 0) EmeraldPay else accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                if (count > 0) {
                    Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
                } else {
                    Text(num, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = accent)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                Text(desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (count > 0) {
                Surface(color = EmeraldBg, shape = RoundedCornerShape(50)) {
                    Text("$count", fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = EmeraldPay, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
        }
        Box(modifier = Modifier.padding(start = 36.dp)) {
            actions()
        }
    }
}

@Composable
private fun ErpJobOrdersAndroidView(
    companyName: String,
    cur: String,
    moduleKey: String,
    settings: ErpSettingsEntity?,
    setupRecords: List<ErpSetupRecordEntity>,
    items: List<ErpInventoryItemEntity>,
    jobOrders: List<ErpJobOrderEntity>,
    jobLines: List<ErpJobLineEntity>,
    ops: ErpOpsCallbacks
) {
    var selectedJobId by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var activeStage by remember { mutableStateOf<String?>(null) }
    var showCostDialog by remember { mutableStateOf(false) }
    var showCloseChecklist by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf("ALL") }

    val selectedJob = jobOrders.firstOrNull { it.id == selectedJobId }
    val warehouses = remember(setupRecords) { setupRecords.filter { it.kind == "WAREHOUSE" && it.isActive } }
    val orderTypes = remember(settings) {
        val list = settings?.orderTypesCsv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        (list + listOf("Customer Order", "Internal Order", "Company Order", "Contract Packing")).distinct()
    }

    if (selectedJob != null) {
        val lines = remember(jobLines, selectedJob.id) { jobLines.filter { it.jobOrderId == selectedJob.id }.sortedByDescending { it.createdAt } }
        val summary = remember(selectedJob, lines) { ErpVarianceCalculator.compute(selectedJob, lines) }
        val isClosed = ErpVarianceCalculator.isOrderClosed(selectedJob.status)
        val bannerBg = when (summary.statusColor) {
            "RED" -> RoseBg
            "GREEN" -> EmeraldBg
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
        val bannerInk = when (summary.statusColor) {
            "RED" -> RoseDanger
            "GREEN" -> EmeraldPay
            else -> MaterialTheme.colorScheme.onSurface
        }

        val ctx = LocalContext.current
        val reqRecCount = lines.count { it.stage == "REQUESTED" || it.stage == "RECEIVED" }
        val issuedCount = lines.count { it.stage == "ISSUED" }
        val extraLossCount = lines.count { it.stage == "EXTRA_REQUEST" || it.stage == "WASTAGE_LOG" }
        val returnCount = lines.count { it.stage == "RETURN_TO_WAREHOUSE" }
        val outputCount = lines.count { it.stage == "PRODUCTION_RUN" }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            // Top bar: Back + Excel + PDF + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { selectedJobId = null }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("← All Jobs", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            val res = ErpReportExporter.exportSingleJobExcel(ctx, companyName, cur, selectedJob, lines)
                            Toast.makeText(ctx, res.getOrElse { "Export failed: ${it.message}" }, Toast.LENGTH_LONG).show()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.TableChart, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Excel", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val res = ErpReportExporter.exportSingleJobPdf(ctx, companyName, cur, selectedJob, lines)
                            Toast.makeText(ctx, res.getOrElse { "Export failed: ${it.message}" }, Toast.LENGTH_LONG).show()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!isClosed) {
                        Button(
                            onClick = { showCloseChecklist = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A), contentColor = Color.White)
                        ) { Text("Close", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // Compact GREEN / RED Job Summary
            Surface(
                color = bannerBg,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, bannerInk.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Job #${selectedJob.jobNumber}", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                listOf(selectedJob.orderType, selectedJob.batchOrBlendNo.takeIf { it.isNotBlank() }?.let { "Batch $it" }, selectedJob.startDate.takeIf { it.isNotBlank() })
                                    .filterNotNull().joinToString(" • "),
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(color = bannerInk, shape = RoundedCornerShape(50)) {
                            Text(
                                when (summary.statusColor) {
                                    "RED" -> "OVER +${summary.extraUsedPercent}%"
                                    "GREEN" -> if (summary.indicatorLabel == "SAVINGS") "SAVED ${summary.extraUsedPercent}%" else "OK ${summary.extraUsedPercent}%"
                                    else -> if (isClosed) "CLOSED" else "OPEN"
                                },
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        ErpStatBox("Planned", "${Money.formatQty(summary.baseQty)} ${selectedJob.unit}", Modifier.weight(1f))
                        ErpStatBox("Issued", Money.formatQty(summary.issuedQty + summary.extraRequestedQty), Modifier.weight(1f))
                        ErpStatBox("Returned", Money.formatQty(summary.returnedToWarehouseQty), Modifier.weight(1f))
                        ErpStatBox("Net Used", Money.formatQty(summary.netConsumedQty), Modifier.weight(1f), bannerInk)
                    }
                    if (summary.baseQty > 0.0) {
                        val limit = summary.baseQty * (1.0 + summary.allowancePercent / 100.0)
                        val ratio = if (limit > 0.0) (summary.netConsumedQty / limit).toFloat().coerceIn(0f, 1f) else 0f
                        LinearProgressIndicator(
                            progress = { ratio },
                            color = bannerInk,
                            trackColor = bannerInk.copy(alpha = 0.15f),
                            modifier = Modifier.fillMaxWidth().height(8.dp)
                        )
                        Text(
                            "Allowed up to ${Money.formatQty(limit)} ${selectedJob.unit} (${summary.allowancePercent}% allowance)" +
                                if (summary.totalWastageAndSamplesQty > 0.0) " • Loss/Samples: ${Money.formatQty(summary.totalWastageAndSamplesQty)}" else "",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.totalCostCents > 0L || summary.profitOrLossCents != null) {
                        Text(
                            "Cost: ${Money.format(summary.totalCostCents, cur)}" +
                                (summary.profitOrLossCents?.let { pnl -> "  •  ${if (pnl >= 0) "Profit" else "Loss"}: ${Money.format(kotlin.math.abs(pnl), cur)}" } ?: ""),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = BrandBlue
                        )
                    }
                }
            }

            // Numbered Step-by-Step Job Workflow (Clear Order 1 → 5)
            if (!isClosed) {
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Follow Steps in Order (1 → 5)", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)

                        // Step 1: Request / Receive (optional)
                        ErpJobStepCard(
                            num = "1",
                            title = "Request or Receive Materials",
                            desc = "Optional: Request from store or tick Received OK",
                            count = reqRecCount,
                            accent = EmeraldPay
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { activeStage = "REQUESTED" },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp)
                                ) { Text("+ Request", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = { activeStage = "RECEIVED" },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp)
                                ) { Text("+ Receive OK", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = EmeraldPay) }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                        // Step 2: Issue Material (main action)
                        ErpJobStepCard(
                            num = "2",
                            title = "Issue Material to Job",
                            desc = "Give raw materials / packaging to production (reduces stock)",
                            count = issuedCount,
                            accent = BrandBlue
                        ) {
                            Button(
                                onClick = { activeStage = "ISSUED" },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(9.dp)
                            ) { Text("+ Issue Material", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                        // Step 3: Extra Need / Loss & Samples
                        ErpJobStepCard(
                            num = "3",
                            title = "Extra Material or Loss / Samples",
                            desc = "Record extra needed, floor/process loss, damaged or samples",
                            count = extraLossCount,
                            accent = AmberWarn
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { activeStage = "EXTRA_REQUEST" },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.6f))
                                ) { Text("+ Extra Need", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = RoseDanger) }
                                OutlinedButton(
                                    onClick = { activeStage = "WASTAGE_LOG" },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f))
                                ) { Text("+ Log Loss", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AmberWarn) }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                        // Step 4: Return Unused Balance
                        ErpJobStepCard(
                            num = "4",
                            title = "Return Leftover to Store",
                            desc = "Return unused materials back to warehouse (adds back to stock)",
                            count = returnCount,
                            accent = Color(0xFF0D9488)
                        ) {
                            OutlinedButton(
                                onClick = { activeStage = "RETURN_TO_WAREHOUSE" },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, Color(0xFF0D9488).copy(alpha = 0.6f))
                            ) { Text("+ Return Stock", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0D9488)) }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                        // Step 5: Finished Output & Costs
                        ErpJobStepCard(
                            num = "5",
                            title = "Finished Output & Costs",
                            desc = "Log finished good/rejected qty, add costs & Close Job when done",
                            count = outputCount,
                            accent = Color(0xFF7C3AED)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { activeStage = "PRODUCTION_RUN" },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(1.dp, Color(0xFF7C3AED).copy(alpha = 0.6f))
                                ) { Text("+ Output", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7C3AED)) }
                                OutlinedButton(
                                    onClick = { showCostDialog = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp)
                                ) { Text("Costs & Profit", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }

            Text("History (${lines.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            if (lines.isEmpty()) {
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No entries yet. Use Quick Entry above — e.g. tap \"+ Issue Material\" when you give material to production.",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                lines.forEach { l ->
                    val tagColor = erpStageColor(l.stage)
                    PosCard(
                        borderColor = if (l.stage == "EXTRA_REQUEST") RoseDanger else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = tagColor.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
                                    Text(erpStageLabel(l.stage), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = tagColor, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                }
                                Text(
                                    if (l.approvalStatus == "APPROVED") l.eventDate else "${l.eventDate} • ${l.approvalStatus}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (l.approvalStatus == "REJECTED") RoseDanger else if (l.approvalStatus == "PENDING") AmberWarn else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(l.itemName, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val mainQty = when {
                                    l.returnQty > 0.0 -> l.returnQty
                                    l.qty > 0.0 -> l.qty
                                    else -> l.sweepingLossQty + l.processLossQty + l.sampleQty + l.damagedQty
                                }
                                if (mainQty > 0.0) Text("${Money.formatQty(mainQty)} ${l.unit}", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = tagColor)
                            }
                            val detail = buildString {
                                if (l.sweepingLossQty > 0.0) append("Floor: ${Money.formatQty(l.sweepingLossQty)}  ")
                                if (l.processLossQty > 0.0) append("Process: ${Money.formatQty(l.processLossQty)}  ")
                                if (l.sampleQty > 0.0) append("Sample: ${Money.formatQty(l.sampleQty)}  ")
                                if (l.damagedQty > 0.0) append("Damaged: ${Money.formatQty(l.damagedQty)}  ")
                                if (l.rejectedQty > 0.0) append("Rejected: ${Money.formatQty(l.rejectedQty)}  ")
                                if (l.warehouseName.isNotBlank()) append("${l.warehouseName}  ")
                                if (l.checkedOk && l.stage == "RECEIVED") append("Checked ✓  ")
                                if (l.remarks.isNotBlank()) append(l.remarks)
                            }
                            if (detail.isNotBlank()) {
                                Text(detail.trim(), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (l.approvalStatus == "PENDING") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { ops.onApproveOrRejectLine(l, "APPROVED") }) { Text("Approve", color = EmeraldPay, fontWeight = FontWeight.Bold) }
                                    TextButton(onClick = { ops.onApproveOrRejectLine(l, "REJECTED") }) { Text("Reject", color = RoseDanger, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Focused Quick Entry Dialog (only fields needed for the chosen step)
        val stageNow = activeStage
        if (stageNow != null) {
            var pickedItemId by remember(stageNow) { mutableStateOf("") }
            var itemName by remember(stageNow) { mutableStateOf(if (stageNow == "PRODUCTION_RUN") selectedJob.batchOrBlendName.ifBlank { "Job #${selectedJob.jobNumber} Output" } else "") }
            var lineUnit by remember(stageNow) { mutableStateOf(selectedJob.unit.ifBlank { "pcs" }) }
            var whName by remember(stageNow) { mutableStateOf(warehouses.firstOrNull()?.name.orEmpty()) }
            var eventDate by remember(stageNow) { mutableStateOf(todayDateIso()) }
            var qtyTxt by remember(stageNow) { mutableStateOf("") }
            var rejectedTxt by remember(stageNow) { mutableStateOf("") }
            var sweepingTxt by remember(stageNow) { mutableStateOf("") }
            var processTxt by remember(stageNow) { mutableStateOf("") }
            var sampleTxt by remember(stageNow) { mutableStateOf("") }
            var damagedTxt by remember(stageNow) { mutableStateOf("") }
            var costTxt by remember(stageNow) { mutableStateOf("") }
            var checkedOk by remember(stageNow) { mutableStateOf(true) }
            var syncStock by remember(stageNow) { mutableStateOf(true) }
            var remarks by remember(stageNow) { mutableStateOf("") }
            var showMore by remember(stageNow) { mutableStateOf(false) }

            val isLoss = stageNow == "WASTAGE_LOG"
            val isReturn = stageNow == "RETURN_TO_WAREHOUSE"
            val isOutput = stageNow == "PRODUCTION_RUN"
            val lossTotal = (sweepingTxt.toDoubleOrNull() ?: 0.0) + (processTxt.toDoubleOrNull() ?: 0.0) +
                (sampleTxt.toDoubleOrNull() ?: 0.0) + (damagedTxt.toDoubleOrNull() ?: 0.0)
            val mainQty = qtyTxt.toDoubleOrNull() ?: 0.0
            val canSave = itemName.isNotBlank() && (if (isLoss) lossTotal > 0.0 else mainQty > 0.0)
            val decimalKb = KeyboardOptions(keyboardType = KeyboardType.Decimal)

            AlertDialog(
                onDismissRequest = { activeStage = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = {
                    Column {
                        Text(erpStageLabel(stageNow), fontWeight = FontWeight.ExtraBold, color = erpStageColor(stageNow))
                        Text("Job #${selectedJob.jobNumber}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (items.isNotEmpty() && !isOutput) {
                            PosDropdownField(
                                label = "Pick from Stock",
                                selectedLabel = items.firstOrNull { it.id == pickedItemId }?.name ?: "Type a name below",
                                options = listOf(PosDropdownOption("", "Type a name below")) + items.map { PosDropdownOption(it.id, "${it.name} (${Money.formatQty(it.currentStock)} ${it.unit})") },
                                onSelect = { opt ->
                                    pickedItemId = opt.value
                                    items.firstOrNull { it.id == opt.value }?.let { itm ->
                                        itemName = itm.name
                                        if (itm.unit.isNotBlank()) lineUnit = itm.unit
                                        if (itm.warehouseName.isNotBlank()) whName = itm.warehouseName
                                        if (itm.unitCostCents > 0L) costTxt = Money.formatPlain(itm.unitCostCents)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = itemName,
                            onValueChange = { itemName = it },
                            label = { Text(if (isOutput) "Product Name *" else "Material Name *") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (isLoss) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = sweepingTxt, onValueChange = { sweepingTxt = it }, label = { Text("Floor Loss") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = processTxt, onValueChange = { processTxt = it }, label = { Text("Process Loss") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = sampleTxt, onValueChange = { sampleTxt = it }, label = { Text("Samples") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = damagedTxt, onValueChange = { damagedTxt = it }, label = { Text("Damaged") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            ErpUnitDropdown(value = lineUnit, onValueChange = { lineUnit = it }, companyUnitsCsv = settings?.measurementUnitsCsv, modifier = Modifier.fillMaxWidth())
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = qtyTxt,
                                    onValueChange = { qtyTxt = it },
                                    label = { Text(if (isReturn) "Return Qty *" else if (isOutput) "Good Qty *" else "Quantity *") },
                                    keyboardOptions = decimalKb,
                                    singleLine = true,
                                    modifier = Modifier.weight(1.2f)
                                )
                                ErpUnitDropdown(value = lineUnit, onValueChange = { lineUnit = it }, companyUnitsCsv = settings?.measurementUnitsCsv, modifier = Modifier.weight(1f))
                            }
                            if (isOutput) {
                                OutlinedTextField(value = rejectedTxt, onValueChange = { rejectedTxt = it }, label = { Text("Rejected Qty (optional)") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        OutlinedTextField(value = eventDate, onValueChange = { eventDate = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (stageNow == "RECEIVED") {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { checkedOk = !checkedOk }) {
                                Checkbox(checked = checkedOk, onCheckedChange = { checkedOk = it })
                                Text("Checked OK ✓", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (pickedItemId.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { syncStock = !syncStock }) {
                                Checkbox(checked = syncStock, onCheckedChange = { syncStock = it })
                                Text("Update stock automatically", fontSize = 13.sp)
                            }
                        }
                        TextButton(onClick = { showMore = !showMore }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (showMore) "− Hide extra details" else "+ Warehouse, Cost & Note", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        if (showMore) {
                            OutlinedTextField(value = whName, onValueChange = { whName = it }, label = { Text("Warehouse / Store") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = costTxt, onValueChange = { costTxt = it }, label = { Text("Unit Cost ($cur)") }, keyboardOptions = decimalKb, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = remarks, onValueChange = { remarks = it }, label = { Text("Note / Reason") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = canSave,
                        onClick = {
                            ops.onRecordJobLine(
                                selectedJob.id, selectedJob.jobNumber,
                                if (isOutput) "PRODUCTION_OUTPUT" else "MATERIAL",
                                stageNow, pickedItemId, itemName.trim(), selectedJob.batchOrBlendNo, whName,
                                lineUnit, eventDate.ifBlank { todayDateIso() },
                                if (isReturn || isLoss) 0.0 else mainQty,
                                sweepingTxt.toDoubleOrNull() ?: 0.0, processTxt.toDoubleOrNull() ?: 0.0,
                                sampleTxt.toDoubleOrNull() ?: 0.0, damagedTxt.toDoubleOrNull() ?: 0.0,
                                if (isReturn) mainQty else 0.0,
                                if (isOutput) mainQty else 0.0,
                                if (isOutput) (rejectedTxt.toDoubleOrNull() ?: 0.0) else 0.0,
                                Money.parseToCents(costTxt), checkedOk, remarks.trim(), syncStock
                            )
                            activeStage = null
                        }
                    ) { Text("Save", fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { activeStage = null }) { Text("Cancel") } }
            )
        }

        if (showCloseChecklist) {
            ErpOrderCloseChecklistDialog(
                orderNo = selectedJob.jobNumber,
                checks = ErpVarianceCalculator.computeCloseChecklist(selectedJob, lines, summary),
                onConfirmClose = {
                    ops.onSaveJobOrder(
                        selectedJob, selectedJob.jobNumber, selectedJob.orderType, selectedJob.plannedQty,
                        selectedJob.unit, selectedJob.allowancePercent, selectedJob.batchOrBlendNo,
                        selectedJob.batchOrBlendName, selectedJob.productionAreaName, selectedJob.startDate, "CLOSED"
                    )
                    showCloseChecklist = false
                },
                onDismiss = { showCloseChecklist = false }
            )
        }

        // Cost & P&L Dialog
        if (showCostDialog) {
            var rev by remember { mutableStateOf(if (selectedJob.orderRevenueCents > 0L) Money.formatPlain(selectedJob.orderRevenueCents) else "") }
            var lab by remember { mutableStateOf(if (selectedJob.labourCostCents > 0L) Money.formatPlain(selectedJob.labourCostCents) else "") }
            var pkg by remember { mutableStateOf(if (selectedJob.packagingCostCents > 0L) Money.formatPlain(selectedJob.packagingCostCents) else "") }
            var mach by remember { mutableStateOf(if (selectedJob.machineCostCents > 0L) Money.formatPlain(selectedJob.machineCostCents) else "") }
            var elec by remember { mutableStateOf(if (selectedJob.electricityCostCents > 0L) Money.formatPlain(selectedJob.electricityCostCents) else "") }
            var oth by remember { mutableStateOf(if (selectedJob.otherCostCents > 0L) Money.formatPlain(selectedJob.otherCostCents) else "") }
            AlertDialog(
                onDismissRequest = { showCostDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("Job #${selectedJob.jobNumber} Cost & P&L ($cur)", fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = rev, onValueChange = { rev = it }, label = { Text("Order Revenue (Optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = lab, onValueChange = { lab = it }, label = { Text("Labour Cost") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = pkg, onValueChange = { pkg = it }, label = { Text("Packaging Cost") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = mach, onValueChange = { mach = it }, label = { Text("Machine Cost") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = elec, onValueChange = { elec = it }, label = { Text("Electricity Cost") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = oth, onValueChange = { oth = it }, label = { Text("Other Expenses") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        ops.onSaveJobCosts(selectedJob, Money.parseToCents(rev), Money.parseToCents(lab), Money.parseToCents(pkg), Money.parseToCents(mach), Money.parseToCents(elec), Money.parseToCents(oth))
                        showCostDialog = false
                    }) { Text("Save Costs", fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { showCostDialog = false }) { Text("Cancel") } }
            )
        }
        return
    }

    // Job Orders List
    val filtered = remember(jobOrders, statusFilter) {
        if (statusFilter == "ALL") jobOrders else jobOrders.filter { it.status == statusFilter }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Job Orders (${jobOrders.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
            Button(onClick = { showCreateDialog = true }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Job Order", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("ALL", "OPEN", "REQUESTED", "RECEIVED", "IN_PRODUCTION", "COMPLETED", "PCN_CLOSED")) { st ->
                PosChip(st.replace("_", " "), statusFilter == st, { statusFilter = st })
            }
        }
        if (filtered.isEmpty()) {
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "No job orders yet. Tap New Job Order to track Job No, Material Request/Receive/Issue, Extra Usage (Green/Red %), Loss/Samples, Returns & PCN Close.",
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            filtered.forEach { j ->
                val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
                PosCard(onClick = { selectedJobId = j.id }, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("#${j.jobNumber} • ${j.orderType}", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                            Surface(
                                color = when (v.statusColor) {
                                    "RED" -> RoseDanger
                                    "GREEN" -> EmeraldPay
                                    else -> BrandBlueSoft
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    when (v.statusColor) {
                                        "RED" -> "RED +${v.extraUsedPercent}%"
                                        "GREEN" -> "GREEN ${v.extraUsedPercent}%"
                                        else -> j.status.replace("_", " ")
                                    },
                                    color = if (v.statusColor == "NEUTRAL") BrandBlueDark else Color.White,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            "Ship: ${Money.formatQty(j.plannedQty)} ${j.unit} (${j.allowancePercent}% allow) • Issued: ${Money.formatQty(v.issuedQty + v.extraRequestedQty)} • Return: ${Money.formatQty(v.returnedToWarehouseQty)}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var jobNo by remember { mutableStateOf("") }
        var oType by remember { mutableStateOf(orderTypes.firstOrNull() ?: "Customer Order") }
        var qty by remember { mutableStateOf("") }
        var u by remember { mutableStateOf("pcs") }
        var allow by remember { mutableStateOf("2") }
        var bNo by remember { mutableStateOf("") }
        var bName by remember { mutableStateOf("") }
        var area by remember { mutableStateOf("") }
        var sDate by remember { mutableStateOf(todayDateIso()) }
        var showMore by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("New Job Order", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = jobNo, onValueChange = { jobNo = it }, label = { Text("Job No (auto if blank)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = "Order Type",
                        selectedLabel = oType,
                        options = orderTypes.map { PosDropdownOption(it, it) },
                        allowCustom = true,
                        onSelect = { oType = it.value },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Planned Qty *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1.1f))
                        ErpUnitDropdown(
                            value = u,
                            onValueChange = { u = it },
                            companyUnitsCsv = settings?.measurementUnitsCsv,
                            label = "Unit",
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = allow, onValueChange = { allow = it }, label = { Text("Allowance %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sDate, onValueChange = { sDate = it }, label = { Text("Start Date") }, singleLine = true, modifier = Modifier.weight(1.2f))
                    }
                    TextButton(onClick = { showMore = !showMore }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (showMore) "− Hide extra options" else "+ Batch & Production Area (Optional)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    if (showMore) {
                        OutlinedTextField(value = bNo, onValueChange = { bNo = it }, label = { Text("Batch / Ref No") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Product / Batch Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = area, onValueChange = { area = it }, label = { Text("Production Area / Line") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    ops.onSaveJobOrder(null, jobNo, oType, qty.toDoubleOrNull() ?: 0.0, u, allow.toDoubleOrNull() ?: 2.0, bNo, bName, area, sDate, "OPEN")
                    showCreateDialog = false
                }) { Text("Create Job", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ErpInventoryAndroidView(
    cur: String,
    moduleKey: String,
    settings: ErpSettingsEntity?,
    setupRecords: List<ErpSetupRecordEntity>,
    items: List<ErpInventoryItemEntity>,
    stockTxns: List<ErpStockTxnEntity>,
    ops: ErpOpsCallbacks
) {
    val warehouses = remember(setupRecords) { setupRecords.filter { it.kind == "WAREHOUSE" } }
    var showAddItem by remember { mutableStateOf(false) }
    var showAddWh by remember { mutableStateOf(false) }
    var txnTarget by remember { mutableStateOf<ErpInventoryItemEntity?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Inventory (${items.size}) • WH (${warehouses.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showAddWh = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+ WH", fontSize = 12.sp) }
                Button(onClick = { showAddItem = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+ Item", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (items.isEmpty()) {
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Text("No inventory items yet. Tap + WH to register warehouses (e.g. P-03 Warehouse) and + Item to add raw materials, packaging, or finished products.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            }
        } else {
            items.forEach { itm ->
                val low = itm.minStock > 0.0 && itm.currentStock <= itm.minStock
                PosCard(borderColor = if (low) RoseDanger else null, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${itm.name} (${itm.code})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                            Text("${itm.itemType} • Stock: ${Money.formatQty(itm.currentStock)} ${itm.unit} • ${Money.format(itm.unitCostCents, cur)}", fontSize = 12.sp, color = if (low) RoseDanger else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (itm.warehouseName.isNotBlank()) Text("WH: ${itm.warehouseName}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { txnTarget = itm }) { Text("Stock ±", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        if (stockTxns.isNotEmpty()) {
            Text("Recent Atomic Stock Ledger (${stockTxns.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            stockTxns.take(8).forEach { t ->
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${t.txnType}: ${t.itemName} (${if (t.qtyDelta >= 0) "+" else ""}${Money.formatQty(t.qtyDelta)} → ${Money.formatQty(t.balanceAfter)})", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(t.txnDate, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    if (showAddWh) {
        var whCode by remember { mutableStateOf("") }
        var whName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddWh = false },
            title = { Text("Add Warehouse", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = whCode, onValueChange = { whCode = it }, label = { Text("Code (e.g. P-03)") }, singleLine = true)
                    OutlinedTextField(value = whName, onValueChange = { whName = it }, label = { Text("Warehouse Name *") }, singleLine = true)
                }
            },
            confirmButton = { Button(enabled = whName.isNotBlank(), onClick = { ops.onSaveSetupRecord("WAREHOUSE", whCode, whName, "{}"); showAddWh = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddWh = false }) { Text("Cancel") } }
        )
    }

    if (showAddItem) {
        var name by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(if (moduleKey == "products") "Finished Product" else "Raw Material") }
        var unit by remember { mutableStateOf("pcs") }
        var whName by remember { mutableStateOf(warehouses.firstOrNull()?.name.orEmpty()) }
        var batch by remember { mutableStateOf("") }
        var stock by remember { mutableStateOf("") }
        var minSt by remember { mutableStateOf("") }
        var cost by remember { mutableStateOf("") }
        var showMore by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddItem = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Stock Item", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = "Category",
                        selectedLabel = type,
                        options = listOf("Raw Material", "Packaging Material", "Semi-Finished Product", "Finished Product", "Consumable", "Spare Parts", "Custom").map { PosDropdownOption(it, it) },
                        onSelect = { type = it.value },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = stock, onValueChange = { stock = it }, label = { Text("Opening Stock") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1.1f))
                        ErpUnitDropdown(
                            value = unit,
                            onValueChange = { unit = it },
                            companyUnitsCsv = settings?.measurementUnitsCsv,
                            label = "Unit",
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    TextButton(onClick = { showMore = !showMore }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (showMore) "− Hide extra details" else "+ Min Level, Cost, Store & Code", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    if (showMore) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = minSt, onValueChange = { minSt = it }, label = { Text("Low Stock Alert") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = cost, onValueChange = { cost = it }, label = { Text("Unit Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = whName, onValueChange = { whName = it }, label = { Text("Warehouse / Store") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code (Auto)") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = batch, onValueChange = { batch = it }, label = { Text("Batch / Lot") }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val whId = warehouses.firstOrNull { it.name == whName }?.id.orEmpty()
                    ops.onSaveInventoryItem(name.trim(), code.trim(), type, unit, whId, whName.trim(), batch.trim(), stock.toDoubleOrNull() ?: 0.0, minSt.toDoubleOrNull() ?: 0.0, Money.parseToCents(cost))
                    showAddItem = false
                }) { Text("Save Item", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddItem = false }) { Text("Cancel") } }
        )
    }

    txnTarget?.let { itm ->
        var tType by remember { mutableStateOf("RECEIVE") }
        var qtyTxt by remember { mutableStateOf("") }
        var dateTxt by remember { mutableStateOf(todayDateIso()) }
        var jobTxt by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { txnTarget = null },
            title = { Text("${itm.name} (${Money.formatQty(itm.currentStock)} ${itm.unit})", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("RECEIVE", "ISSUE", "RETURN", "ADJUSTMENT")) { t -> PosChip(t, tType == t, { tType = t }) }
                    }
                    OutlinedTextField(value = qtyTxt, onValueChange = { qtyTxt = it }, label = { Text("Quantity (${itm.unit}) *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = dateTxt, onValueChange = { dateTxt = it }, label = { Text("Date") }, singleLine = true)
                    OutlinedTextField(value = jobTxt, onValueChange = { jobTxt = it }, label = { Text("Job No (Optional)") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val q = qtyTxt.toDoubleOrNull() ?: 0.0
                    val delta = if (tType == "ISSUE") -kotlin.math.abs(q) else if (tType == "ADJUSTMENT") q else kotlin.math.abs(q)
                    ops.onRecordStockTxn(itm.id, tType, delta, dateTxt, jobTxt, notes)
                    txnTarget = null
                }) { Text("Commit $tType") }
            },
            dismissButton = { TextButton(onClick = { txnTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ErpQualityAndroidView(jobOrders: List<ErpJobOrderEntity>, jobLines: List<ErpJobLineEntity>, ops: ErpOpsCallbacks) {
    val qcLogs = remember(jobLines) { jobLines.filter { it.lineCategory == "QUALITY_CHECK" } }
    var showAdd by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Quality Control (${qcLogs.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
            Button(onClick = { showAdd = true }) { Text("+ Log Inspection", fontSize = 12.sp) }
        }
        qcLogs.forEach { l ->
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("${l.itemName} (${l.eventDate})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Approved: ${Money.formatQty(l.approvedQty)} • Rejected: ${Money.formatQty(l.rejectedQty)} ${l.remarks}", fontSize = 12.sp, color = if (l.rejectedQty > 0) RoseDanger else EmeraldPay)
                }
            }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var appQty by remember { mutableStateOf("") }
        var rejQty by remember { mutableStateOf("0") }
        var notes by remember { mutableStateOf("") }
        var jobNo by remember { mutableStateOf(jobOrders.firstOrNull()?.jobNumber.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Log Quality Inspection", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Material / Product *") }, singleLine = true)
                    OutlinedTextField(value = jobNo, onValueChange = { jobNo = it }, label = { Text("Job Number (Optional)") }, singleLine = true)
                    OutlinedTextField(value = appQty, onValueChange = { appQty = it }, label = { Text("Approved Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = rejQty, onValueChange = { rejQty = it }, label = { Text("Rejected Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Quality Notes") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val app = appQty.toDoubleOrNull() ?: 0.0
                    val rej = rejQty.toDoubleOrNull() ?: 0.0
                    ops.onRecordJobLine("", jobNo, "QUALITY_CHECK", "QC_INSPECTION", "", name, "", "", "pcs", todayDateIso(), app + rej, 0.0, 0.0, 0.0, 0.0, 0.0, app, rej, 0L, rej == 0.0, notes, false)
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ErpSuppliersAndPoAndroidView(
    cur: String,
    settings: ErpSettingsEntity?,
    setupRecords: List<ErpSetupRecordEntity>,
    items: List<ErpInventoryItemEntity>,
    jobLines: List<ErpJobLineEntity>,
    ops: ErpOpsCallbacks
) {
    val suppliers = remember(setupRecords) { setupRecords.filter { it.kind == "SUPPLIER" } }
    val pos = remember(jobLines) { jobLines.filter { it.lineCategory == "PURCHASE_ORDER" } }
    var showAddSup by remember { mutableStateOf(false) }
    var showAddPo by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Suppliers (${suppliers.size}) & POs (${pos.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showAddSup = true }) { Text("+ Supplier", fontSize = 12.sp) }
                Button(onClick = { showAddPo = true }) { Text("+ PO", fontSize = 12.sp) }
            }
        }
        pos.forEach { p ->
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${p.itemName} (${Money.formatQty(p.qty)} ${p.unit})", fontWeight = FontWeight.Bold)
                        Text("${p.eventDate} • ${p.remarks}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(Money.format((p.qty * p.unitCostCents).toLong(), cur), fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                }
            }
        }
    }
    if (showAddSup) {
        var sName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddSup = false },
            title = { Text("Register Supplier") },
            text = { OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("Supplier Name *") }, singleLine = true) },
            confirmButton = { Button(enabled = sName.isNotBlank(), onClick = { ops.onSaveSetupRecord("SUPPLIER", "", sName, "{}"); showAddSup = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddSup = false }) { Text("Cancel") } }
        )
    }
    if (showAddPo) {
        var pItem by remember { mutableStateOf(items.firstOrNull()?.name.orEmpty()) }
        var pUnit by remember { mutableStateOf(items.firstOrNull()?.unit?.ifBlank { "pcs" } ?: "pcs") }
        var pQty by remember { mutableStateOf("") }
        var pCost by remember { mutableStateOf("") }
        var pSup by remember { mutableStateOf(suppliers.firstOrNull()?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showAddPo = false },
            title = { Text("Record Purchase Order & Receive") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pSup, onValueChange = { pSup = it }, label = { Text("Supplier") }, singleLine = true)
                    OutlinedTextField(value = pItem, onValueChange = { pItem = it }, label = { Text("Item Name *") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = pQty, onValueChange = { pQty = it }, label = { Text("Qty *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1.1f))
                        ErpUnitDropdown(
                            value = pUnit,
                            onValueChange = { pUnit = it },
                            companyUnitsCsv = settings?.measurementUnitsCsv,
                            label = "Unit",
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    OutlinedTextField(value = pCost, onValueChange = { pCost = it }, label = { Text("Unit Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = pItem.isNotBlank(), onClick = {
                    val matched = items.firstOrNull { it.name.equals(pItem.trim(), true) }
                    ops.onRecordJobLine("", "", "PURCHASE_ORDER", "PO_ORDER", matched?.id.orEmpty(), pItem, "", matched?.warehouseName.orEmpty(), pUnit.ifBlank { matched?.unit ?: "pcs" }, todayDateIso(), pQty.toDoubleOrNull() ?: 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, Money.parseToCents(pCost), true, "Supplier: $pSup", matched != null)
                    showAddPo = false
                }) { Text("Save PO") }
            },
            dismissButton = { TextButton(onClick = { showAddPo = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ErpCostingAndroidView(cur: String, jobOrders: List<ErpJobOrderEntity>, jobLines: List<ErpJobLineEntity>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text("Job-Wise Cost Management (${jobOrders.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
        jobOrders.forEach { j ->
            val s = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Job #${j.jobNumber}", fontWeight = FontWeight.ExtraBold)
                        Text(Money.format(s.totalCostCents, cur), fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                    }
                    Text("Mat: ${Money.format(s.materialCostCents, cur)} • Lab: ${Money.format(j.labourCostCents, cur)} • Pkg: ${Money.format(j.packagingCostCents, cur)}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.profitOrLossCents?.let { pnl ->
                        Text("${if (pnl >= 0) "Net Profit" else "Net Loss"}: ${Money.format(kotlin.math.abs(pnl), cur)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (pnl >= 0) EmeraldPay else RoseDanger)
                    }
                }
            }
        }
    }
}

@Composable
private fun ErpSetupAndCustomFieldsAndroidView(
    moduleKey: String,
    settings: ErpSettingsEntity?,
    setupRecords: List<ErpSetupRecordEntity>,
    ops: ErpOpsCallbacks
) {
    var kind by remember { mutableStateOf(if (moduleKey == "employees") "EMPLOYEE" else "DEPARTMENT") }
    var codeTxt by remember { mutableStateOf("") }
    var nameTxt by remember { mutableStateOf("") }
    var orderTypes by remember(settings?.orderTypesCsv) { mutableStateOf(settings?.orderTypesCsv ?: "Company Order,Contract Packing") }
    var stages by remember(settings?.productionStagesCsv) { mutableStateOf(settings?.productionStagesCsv.orEmpty()) }
    var units by remember(settings?.measurementUnitsCsv) { mutableStateOf(settings?.measurementUnitsCsv ?: "pcs,kg,g,L,box") }
    var allowNeg by remember(settings?.allowNegativeStock) { mutableStateOf(settings?.allowNegativeStock ?: false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text("Company Setup, Roles & Custom Fields", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf("DEPARTMENT", "WAREHOUSE", "PRODUCTION_AREA", "ROLE", "EMPLOYEE", "CUSTOM_FIELD")) { k ->
                PosChip(k.replace("_", " "), kind == k, { kind = k })
            }
        }
        PosCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = codeTxt, onValueChange = { codeTxt = it }, label = { Text("Code / Target") }, singleLine = true, modifier = Modifier.weight(0.9f))
                    OutlinedTextField(value = nameTxt, onValueChange = { nameTxt = it }, label = { Text("${kind.replace("_", " ")} Name *") }, singleLine = true, modifier = Modifier.weight(1.4f))
                }
                Button(enabled = nameTxt.isNotBlank(), onClick = { ops.onSaveSetupRecord(kind, codeTxt, nameTxt, "{}"); codeTxt = ""; nameTxt = "" }) {
                    Text("Add ${kind.replace("_", " ")}", fontWeight = FontWeight.Bold)
                }
                setupRecords.filter { it.kind == kind }.forEach { r ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${if (r.code.isNotBlank()) "[${r.code}] " else ""}${r.name}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = { ops.onDeleteSetupRecord(r) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        PosCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Order Types, Stages & Negative Stock Policy", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                OutlinedTextField(value = orderTypes, onValueChange = { orderTypes = it }, label = { Text("Order Types (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = stages, onValueChange = { stages = it }, label = { Text("Production Stages") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = units, onValueChange = { units = it }, label = { Text("Units") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowNeg, onCheckedChange = { allowNeg = it })
                    Text("Authorize Negative Stock", fontSize = 12.5.sp)
                }
                Button(onClick = { ops.onUpdateWorkflowSettings(orderTypes, stages, units, allowNeg) }) { Text("Save Policies", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun ErpReportTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    sub: String? = null
) {
    Surface(
        color = accent.copy(alpha = 0.09f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) {
                Text(sub, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ErpReportsAndroidView(
    companyName: String,
    cur: String,
    jobOrders: List<ErpJobOrderEntity>,
    jobLines: List<ErpJobLineEntity>,
    items: List<ErpInventoryItemEntity>
) {
    val ctx = LocalContext.current
    var reportTab by remember { mutableStateOf("ORDERS") } // ORDERS | INVENTORY | MATERIALS | PRODUCTION | QUALITY | WASTAGE | FINANCE
    var jobFilter by remember { mutableStateOf("ALL") }
    var lowStockOnly by remember { mutableStateOf(false) }

    val activeItems = remember(items) { items.filter { !it.isArchived } }
    val jobSummaries = remember(jobOrders, jobLines) {
        jobOrders.map { j ->
            val jLines = jobLines.filter { it.jobOrderId == j.id }
            Triple(j, jLines, ErpVarianceCalculator.compute(j, jLines))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        // Prominent Enterprise Excel (.xlsx) & PDF Download / Share Bar
        PosCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Export Enterprise Excel (.xlsx) & PDF", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                Text("Includes frozen headers, auto-filters, =SUM() formulas & summary sheet", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val res = ErpReportExporter.exportReportExcel(ctx, companyName, cur, reportTab, jobOrders, jobLines, items)
                            Toast.makeText(ctx, res.getOrElse { "Export failed: ${it.message}" }, Toast.LENGTH_LONG).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Excel (.xlsx)", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Button(
                        onClick = {
                            val res = ErpReportExporter.exportReportExcel(ctx, companyName, cur, "ALL", jobOrders, jobLines, items)
                            Toast.makeText(ctx, res.getOrElse { "Export failed: ${it.message}" }, Toast.LENGTH_LONG).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("All 7 Excel", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    OutlinedButton(
                        onClick = {
                            val res = ErpReportExporter.exportReportPdf(ctx, companyName, cur, reportTab, jobOrders, jobLines, items)
                            Toast.makeText(ctx, res.getOrElse { "Export failed: ${it.message}" }, Toast.LENGTH_LONG).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp), tint = RoseDanger)
                        Spacer(Modifier.width(4.dp))
                        Text("PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 7 Separate Report Categories (A–G)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            items(
                listOf(
                    "ORDERS" to "A. Orders",
                    "INVENTORY" to "B. Inventory",
                    "MATERIALS" to "C. Materials",
                    "PRODUCTION" to "D. Production",
                    "QUALITY" to "E. Quality",
                    "WASTAGE" to "F. Wastage",
                    "FINANCE" to "G. Finance"
                )
            ) { tab ->
                PosChip(tab.second, reportTab == tab.first, { reportTab = tab.first })
            }
        }

        when (reportTab) {
            "ORDERS" -> {
                val redCount = jobSummaries.count { it.third.statusColor == "RED" }
                val greenCount = jobSummaries.count { it.third.statusColor == "GREEN" }
                val closedCount = jobOrders.count { ErpVarianceCalculator.isOrderClosed(it.status) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Total Orders", "${jobOrders.size}", BrandBlue, Modifier.weight(1f), "$closedCount closed")
                    ErpReportTile("On Target", "$greenCount", EmeraldPay, Modifier.weight(1f), "Green")
                    ErpReportTile("Over Limit", "$redCount", if (redCount > 0) RoseDanger else EmeraldPay, Modifier.weight(1f), "Red")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("ALL" to "All", "RED" to "Over Limit", "GREEN" to "On Target", "CLOSED" to "Closed")) { f ->
                        PosChip(f.second, jobFilter == f.first, { jobFilter = f.first })
                    }
                }
                val visibleJobs = jobSummaries.filter { (j, _, s) ->
                    when (jobFilter) {
                        "RED" -> s.statusColor == "RED"
                        "GREEN" -> s.statusColor == "GREEN"
                        "CLOSED" -> ErpVarianceCalculator.isOrderClosed(j.status)
                        else -> true
                    }
                }
                if (visibleJobs.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No orders match this filter.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    visibleJobs.forEach { (j, _, v) ->
                        val ink = when (v.statusColor) {
                            "RED" -> RoseDanger
                            "GREEN" -> EmeraldPay
                            else -> BrandBlue
                        }
                        val limit = v.baseQty * (1.0 + v.allowancePercent / 100.0)
                        val ratio = if (limit > 0.0) (v.netConsumedQty / limit).toFloat().coerceIn(0f, 1f) else 0f
                        PosCard(borderColor = if (v.statusColor == "RED") RoseDanger else null, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Order #${j.jobNumber}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                        Text("${j.orderType} • ${ErpVarianceCalculator.formatOrderStatus(j.status)} • ${j.startDate}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Surface(color = ink, shape = RoundedCornerShape(50)) {
                                        Text(
                                            when (v.statusColor) {
                                                "RED" -> "OVER +${v.extraUsedPercent}%"
                                                "GREEN" -> "OK ${v.extraUsedPercent}%"
                                                else -> "PENDING"
                                            },
                                            color = Color.White,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                if (v.baseQty > 0.0) {
                                    LinearProgressIndicator(progress = { ratio }, color = ink, trackColor = ink.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth().height(7.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    ErpStatBox("Planned", "${Money.formatQty(v.baseQty)} ${j.unit}", Modifier.weight(1f))
                                    ErpStatBox("Issued", Money.formatQty(v.issuedQty + v.extraRequestedQty), Modifier.weight(1f))
                                    ErpStatBox("Return", Money.formatQty(v.returnedToWarehouseQty), Modifier.weight(1f))
                                    ErpStatBox("Net Used", Money.formatQty(v.netConsumedQty), Modifier.weight(1f), ink)
                                }
                            }
                        }
                    }
                }
            }

            "INVENTORY" -> {
                val lowItems = activeItems.filter { it.minStock > 0.0 && it.currentStock <= it.minStock }
                val totalValCents = activeItems.sumOf { (it.currentStock * it.unitCostCents).toLong().coerceAtLeast(0L) }
                val byWarehouse = activeItems.groupBy { it.warehouseName.ifBlank { "General Warehouse" } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Stock Items", "${activeItems.size}", BrandBlue, Modifier.weight(1f), "${byWarehouse.size} warehouses")
                    ErpReportTile("Low Stock", "${lowItems.size}", if (lowItems.isNotEmpty()) RoseDanger else EmeraldPay, Modifier.weight(1f), if (lowItems.isNotEmpty()) "Needs restock" else "All healthy")
                }
                ErpReportTile("Total Stock Valuation", Money.format(totalValCents, cur), Color(0xFF0F766E), Modifier.fillMaxWidth(), "Based on unit costs")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PosChip("All Items (${activeItems.size})", !lowStockOnly, { lowStockOnly = false })
                    PosChip("Low Stock (${lowItems.size})", lowStockOnly, { lowStockOnly = true })
                }
                val visibleItems = if (lowStockOnly) lowItems else activeItems
                if (visibleItems.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text(if (lowStockOnly) "No low-stock items right now." else "No stock items added yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    visibleItems.forEach { itm ->
                        val low = itm.minStock > 0.0 && itm.currentStock <= itm.minStock
                        val ink = if (low) RoseDanger else EmeraldPay
                        val itemVal = (itm.currentStock * itm.unitCostCents).toLong().coerceAtLeast(0L)
                        PosCard(borderColor = if (low) RoseDanger else null, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(itm.name, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                        Text("${itm.itemType} • ${itm.warehouseName.ifBlank { "General Warehouse" }}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("${Money.formatQty(itm.currentStock)} ${itm.unit}", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, color = ink)
                                        if (itemVal > 0L) Text(Money.format(itemVal, cur), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "MATERIALS" -> {
                val matLines = jobLines.filter { it.lineCategory == "MATERIAL" || it.lineCategory == "BATCH_INPUT" }.sortedByDescending { it.eventDate }
                val issuedSum = matLines.filter { it.stage == "ISSUED" }.sumOf { it.qty }
                val extraSum = matLines.filter { it.stage == "EXTRA_REQUEST" }.sumOf { it.qty }
                val returnSum = matLines.filter { it.stage == "RETURN_TO_WAREHOUSE" }.sumOf { if (it.returnQty > 0.0) it.returnQty else it.qty }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Transactions", "${matLines.size}", BrandBlue, Modifier.weight(1f))
                    ErpReportTile("Issued", Money.formatQty(issuedSum), EmeraldPay, Modifier.weight(1f))
                    ErpReportTile("Extra / Ret", "${Money.formatQty(extraSum)} / ${Money.formatQty(returnSum)}", AmberWarn, Modifier.weight(1f))
                }
                if (matLines.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No material transactions recorded yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    matLines.take(25).forEach { l ->
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${l.itemName} (${erpStageLabel(l.stage)})", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text("Order #${l.jobNumber.ifBlank { "-" }} • ${l.eventDate} • ${l.warehouseName.ifBlank { "Store" }}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("${Money.formatQty(if (l.returnQty > 0.0) l.returnQty else l.qty)} ${l.unit}", fontWeight = FontWeight.ExtraBold, color = erpStageColor(l.stage))
                            }
                        }
                    }
                }
            }

            "PRODUCTION" -> {
                val totPlan = jobOrders.sumOf { it.plannedQty }
                val totProd = jobSummaries.sumOf { it.third.producedQty }
                val totRej = jobLines.filter { it.lineCategory == "PRODUCTION_OUTPUT" }.sumOf { it.rejectedQty + it.damagedQty }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Planned", Money.formatQty(totPlan), BrandBlue, Modifier.weight(1f))
                    ErpReportTile("Good Output", Money.formatQty(totProd), EmeraldPay, Modifier.weight(1f))
                    ErpReportTile("Rejected", Money.formatQty(totRej), if (totRej > 0.0) RoseDanger else EmeraldPay, Modifier.weight(1f))
                }
                jobSummaries.forEach { (j, lns, v) ->
                    val rej = lns.filter { it.lineCategory == "PRODUCTION_OUTPUT" }.sumOf { it.rejectedQty + it.damagedQty }
                    val ratio = if (j.plannedQty > 0.0) (v.producedQty / j.plannedQty).toFloat().coerceIn(0f, 1f) else 0f
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Order #${j.jobNumber}", fontWeight = FontWeight.ExtraBold)
                                Text("${(ratio * 100).toInt()}% Efficiency", fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 12.sp)
                            }
                            LinearProgressIndicator(progress = { ratio }, color = if (ratio >= 1f) EmeraldPay else BrandBlue, trackColor = BrandBlue.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth().height(6.dp))
                            Text("Planned: ${Money.formatQty(j.plannedQty)} • Produced: ${Money.formatQty(v.producedQty)} • Rejected: ${Money.formatQty(rej)} ${j.unit}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            "QUALITY" -> {
                val qcLines = jobLines.filter { it.lineCategory == "QUALITY_CHECK" }.sortedByDescending { it.eventDate }
                val appSum = qcLines.sumOf { it.approvedQty }
                val rejSum = qcLines.sumOf { it.rejectedQty }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Inspections", "${qcLines.size}", BrandBlue, Modifier.weight(1f))
                    ErpReportTile("Approved", Money.formatQty(appSum), EmeraldPay, Modifier.weight(1f))
                    ErpReportTile("Rejected", Money.formatQty(rejSum), if (rejSum > 0.0) RoseDanger else EmeraldPay, Modifier.weight(1f))
                }
                if (qcLines.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No quality inspections recorded yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    qcLines.forEach { l ->
                        val failed = l.rejectedQty > 0.0 || l.approvalStatus == "REJECTED"
                        PosCard(borderColor = if (failed) RoseDanger else null, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${l.itemName} (${l.eventDate})", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(if (failed) "FAILED" else "PASSED", fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, color = if (failed) RoseDanger else EmeraldPay)
                                }
                                Text("Order #${l.jobNumber.ifBlank { "-" }} • Approved: ${Money.formatQty(l.approvedQty)} • Rejected: ${Money.formatQty(l.rejectedQty)} ${l.remarks}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            "WASTAGE" -> {
                val floorTotal = jobLines.sumOf { it.sweepingLossQty }
                val processTotal = jobLines.sumOf { it.processLossQty }
                val sampleTotal = jobLines.sumOf { it.sampleQty }
                val damagedTotal = jobLines.sumOf { it.damagedQty }
                val grandLoss = floorTotal + processTotal + sampleTotal + damagedTotal
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Total Loss", Money.formatQty(grandLoss), if (grandLoss > 0.0) AmberWarn else EmeraldPay, Modifier.weight(1f), "All orders")
                    ErpReportTile("Floor Loss", Money.formatQty(floorTotal), Color(0xFFD97706), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Process Loss", Money.formatQty(processTotal), RoseDanger, Modifier.weight(1f))
                    ErpReportTile("Samples & Dmg", Money.formatQty(sampleTotal + damagedTotal), Color(0xFF7C3AED), Modifier.weight(1f))
                }
                val jobsWithLoss = jobSummaries.filter { (_, lns, _) ->
                    lns.any { (it.sweepingLossQty + it.processLossQty + it.sampleQty + it.damagedQty) > 0.0 }
                }
                if (jobsWithLoss.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No wastage, samples, or damage recorded yet.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                } else {
                    jobsWithLoss.forEach { (j, lns, _) ->
                        val fl = lns.sumOf { it.sweepingLossQty }; val pr = lns.sumOf { it.processLossQty }
                        val sm = lns.sumOf { it.sampleQty }; val dm = lns.sumOf { it.damagedQty }
                        val tot = fl + pr + sm + dm
                        val pct = if (j.plannedQty > 0.0) (tot / j.plannedQty) * 100.0 else 0.0
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Order #${j.jobNumber}", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                                    Text("${Money.formatQty(tot)} ${j.unit} (${String.format(Locale.US, "%.1f", pct)}%)", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = AmberWarn)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    ErpStatBox("Floor", Money.formatQty(fl), Modifier.weight(1f))
                                    ErpStatBox("Process", Money.formatQty(pr), Modifier.weight(1f))
                                    ErpStatBox("Samples", Money.formatQty(sm), Modifier.weight(1f))
                                    ErpStatBox("Damaged", Money.formatQty(dm), Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            else -> { // FINANCE
                val totalCost = jobSummaries.sumOf { it.third.totalCostCents }
                val totalRevenue = jobOrders.sumOf { it.orderRevenueCents }
                val pricedJobs = jobSummaries.filter { it.first.orderRevenueCents > 0L }
                val netPnl = pricedJobs.sumOf { it.first.orderRevenueCents - it.third.totalCostCents }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ErpReportTile("Production Cost", Money.format(totalCost, cur), BrandBlue, Modifier.weight(1f), "${jobOrders.size} orders")
                    ErpReportTile("Sales Value", Money.format(totalRevenue, cur), Color(0xFF0F766E), Modifier.weight(1f), "${pricedJobs.size} priced")
                }
                if (pricedJobs.isNotEmpty()) {
                    ErpReportTile(
                        if (netPnl >= 0L) "Gross Profit" else "Gross Loss",
                        Money.format(kotlin.math.abs(netPnl), cur),
                        if (netPnl >= 0L) EmeraldPay else RoseDanger,
                        Modifier.fillMaxWidth(),
                        "Calculated strictly on orders with Sales Value entered"
                    )
                }
                jobSummaries.forEach { (j, _, s) ->
                    val overhead = j.labourCostCents + j.packagingCostCents + j.machineCostCents + j.electricityCostCents + j.otherCostCents
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Order #${j.jobNumber}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                Text(Money.format(s.totalCostCents, cur), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = BrandBlue)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                ErpStatBox("Material", Money.format(s.materialCostCents, cur), Modifier.weight(1f))
                                ErpStatBox("Overheads", Money.format(overhead, cur), Modifier.weight(1f))
                                ErpStatBox("Cost / ${j.unit}", Money.format(s.costPerUnitCents, cur), Modifier.weight(1f))
                            }
                            s.profitOrLossCents?.let { pnl ->
                                Surface(color = if (pnl >= 0L) EmeraldBg else RoseBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Sales: ${Money.format(j.orderRevenueCents, cur)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${if (pnl >= 0L) "Profit" else "Loss"}: ${Money.format(kotlin.math.abs(pnl), cur)}", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = if (pnl >= 0L) EmeraldPay else RoseDanger)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
