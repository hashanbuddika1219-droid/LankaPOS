package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
        "job_orders", "material_requests", "material_receiving", "material_issuing", "material_returns", "production", "wastage" ->
            ErpJobOrdersAndroidView(cur, moduleKey, settings, setupRecords, items, jobOrders, jobLines, ops)
        "inventory", "warehouses", "materials", "products" ->
            ErpInventoryAndroidView(cur, moduleKey, settings, setupRecords, items, stockTxns, ops)
        "quality_control" ->
            ErpQualityAndroidView(jobOrders, jobLines, ops)
        "suppliers", "purchases" ->
            ErpSuppliersAndPoAndroidView(cur, settings, setupRecords, items, jobLines, ops)
        "costing" ->
            ErpCostingAndroidView(cur, jobOrders, jobLines)
        "settings", "employees" ->
            ErpSetupAndCustomFieldsAndroidView(moduleKey, settings, setupRecords, ops)
        "reports" ->
            ErpReportsAndroidView(cur, jobOrders, jobLines, items)
    }
}

@Composable
private fun ErpJobOrdersAndroidView(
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
    var showLineDialog by remember { mutableStateOf(false) }
    var showCostDialog by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf("ALL") }

    val selectedJob = jobOrders.firstOrNull { it.id == selectedJobId }
    val warehouses = remember(setupRecords) { setupRecords.filter { it.kind == "WAREHOUSE" && it.isActive } }
    val orderTypes = remember(settings) {
        val list = settings?.orderTypesCsv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        (list + listOf("Company Order", "Contract Packing", "Customer Order", "Internal Order")).distinct()
    }

    if (selectedJob != null) {
        val lines = remember(jobLines, selectedJob.id) { jobLines.filter { it.jobOrderId == selectedJob.id } }
        val summary = remember(selectedJob, lines) { ErpVarianceCalculator.compute(selectedJob, lines) }
        val isClosed = selectedJob.status == "PCN_CLOSED"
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

        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { selectedJobId = null }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("← All Jobs", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { showCostDialog = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("Cost / P&L", fontSize = 12.sp)
                    }
                    if (!isClosed) {
                        Button(
                            onClick = {
                                ops.onSaveJobOrder(
                                    selectedJob, selectedJob.jobNumber, selectedJob.orderType, selectedJob.plannedQty,
                                    selectedJob.unit, selectedJob.allowancePercent, selectedJob.batchOrBlendNo,
                                    selectedJob.batchOrBlendName, selectedJob.productionAreaName, selectedJob.startDate, "PCN_CLOSED"
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A), contentColor = Color.White)
                        ) { Text("PCN Close", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }

            // Order-Wise GREEN / RED Variance Banner
            Surface(
                color = bannerBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, bannerInk.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Job #${selectedJob.jobNumber} • ${selectedJob.orderType}", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, color = bannerInk)
                        Text(selectedJob.status.replace("_", " "), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = bannerInk)
                    }
                    Text(
                        when (summary.statusColor) {
                            "RED" -> "EXCESS USAGE (+${summary.extraUsedPercent}%) — RED ALERT (Over ${summary.allowancePercent}% allowance)"
                            "GREEN" -> if (summary.indicatorLabel == "SAVINGS") "MATERIAL SAVINGS (${summary.extraUsedPercent}%) — GREEN" else "WITHIN ${summary.allowancePercent}% ALLOWANCE (${summary.extraUsedPercent}%) — GREEN"
                            else -> "Ship/Planned: ${Money.formatQty(summary.baseQty)} ${selectedJob.unit} • Allowance: ${summary.allowancePercent}%"
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = bannerInk
                    )
                    Text(
                        "Issued: ${Money.formatQty(summary.issuedQty)} • Extra: ${Money.formatQty(summary.extraRequestedQty)} • Loss/Samples: ${Money.formatQty(summary.totalWastageAndSamplesQty)} • Return: ${Money.formatQty(summary.returnedToWarehouseQty)} • Net: ${Money.formatQty(summary.netConsumedQty)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (selectedJob.batchOrBlendNo.isNotBlank()) {
                        Text("Batch / Blend: ${selectedJob.batchOrBlendNo} ${selectedJob.batchOrBlendName}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        "Total Cost: ${Money.format(summary.totalCostCents, cur)}" +
                            (summary.profitOrLossCents?.let { pnl -> "  •  ${if (pnl >= 0) "Profit" else "Loss"}: ${Money.format(kotlin.math.abs(pnl), cur)}" } ?: ""),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue
                    )
                }
            }

            if (!isClosed) {
                Button(
                    onClick = { showLineDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Request / Receive / Issue / Extra / Loss / Return", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }

            Text("Dated Movements (${lines.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            if (lines.isEmpty()) {
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No entries yet. Tap the button above to record 01/ Request, 02/ Receive & Check, 03/ Issue, 04/ Extra, 05/ Loss & Samples, or 06/ Return Balance.",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                lines.forEach { l ->
                    PosCard(
                        borderColor = if (l.stage == "EXTRA_REQUEST") RoseDanger else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${l.stage.replace("_", " ")} • ${l.eventDate}", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                Text(l.approvalStatus, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = if (l.approvalStatus == "APPROVED") EmeraldPay else AmberWarn)
                            }
                            Text(l.itemName, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            val detail = buildString {
                                if (l.qty > 0.0) append("Qty: ${Money.formatQty(l.qty)} ${l.unit}  ")
                                if (l.returnQty > 0.0) append("Return: ${Money.formatQty(l.returnQty)} ${l.unit}  ")
                                if (l.sweepingLossQty > 0.0) append("Sweeping: ${Money.formatQty(l.sweepingLossQty)}  ")
                                if (l.processLossQty > 0.0) append("Fluff/Loss: ${Money.formatQty(l.processLossQty)}  ")
                                if (l.sampleQty > 0.0) append("Sample: ${Money.formatQty(l.sampleQty)}  ")
                                if (l.warehouseName.isNotBlank()) append("WH: ${l.warehouseName}  ")
                                if (l.checkedOk && l.stage == "RECEIVED") append("Checked ✓  ")
                                if (l.remarks.isNotBlank()) append(l.remarks)
                            }
                            if (detail.isNotBlank()) {
                                Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        // Record Dated Step Dialog
        if (showLineDialog) {
            val stages = listOf(
                "REQUESTED" to "01/ Request Materials",
                "RECEIVED" to "02/ Receive & Check",
                "ISSUED" to "03/ Issue to Production",
                "EXTRA_REQUEST" to "04/ Extra Request (Damage/Extra)",
                "WASTAGE_LOG" to "05/ Floor, Fluff & Sample Loss",
                "RETURN_TO_WAREHOUSE" to "06/ Return Balance to Warehouse",
                "PRODUCTION_RUN" to "07/ Production Output"
            )
            var stage by remember { mutableStateOf(when (moduleKey) {
                "material_receiving" -> "RECEIVED"
                "material_issuing" -> "ISSUED"
                "material_returns" -> "RETURN_TO_WAREHOUSE"
                "wastage" -> "WASTAGE_LOG"
                "production" -> "PRODUCTION_RUN"
                else -> "REQUESTED"
            }) }
            var category by remember { mutableStateOf("MATERIAL") }
            var pickedItemId by remember { mutableStateOf("") }
            var itemName by remember { mutableStateOf("") }
            var lineUnit by remember { mutableStateOf(selectedJob.unit.ifBlank { "kg" }) }
            var whName by remember { mutableStateOf(warehouses.firstOrNull()?.name.orEmpty()) }
            var eventDate by remember { mutableStateOf(todayDateIso()) }
            var qtyTxt by remember { mutableStateOf("") }
            var sweepingTxt by remember { mutableStateOf("") }
            var processTxt by remember { mutableStateOf("") }
            var sampleTxt by remember { mutableStateOf("") }
            var damagedTxt by remember { mutableStateOf("") }
            var returnTxt by remember { mutableStateOf("") }
            var costTxt by remember { mutableStateOf("") }
            var checkedOk by remember { mutableStateOf(true) }
            var syncStock by remember { mutableStateOf(true) }
            var remarks by remember { mutableStateOf("") }

            AlertDialog(
                onDismissRequest = { showLineDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("Job #${selectedJob.jobNumber} — Log Step", fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosDropdownField(
                            label = "Workflow Step",
                            selectedLabel = stages.firstOrNull { it.first == stage }?.second ?: stage,
                            options = stages.map { PosDropdownOption(it.first, it.second) },
                            onSelect = { stage = it.value },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (stage != "PRODUCTION_RUN") {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                PosChip("Materials", category == "MATERIAL", { category = "MATERIAL" }, modifier = Modifier.weight(1f))
                                PosChip("Batch / Blend", category == "BATCH_INPUT", { category = "BATCH_INPUT" }, modifier = Modifier.weight(1f))
                            }
                        }
                        if (items.isNotEmpty()) {
                            PosDropdownField(
                                label = "Inventory Item (Optional)",
                                selectedLabel = items.firstOrNull { it.id == pickedItemId }?.name ?: "Custom / Unlisted",
                                options = listOf(PosDropdownOption("", "Custom / Unlisted")) + items.map { PosDropdownOption(it.id, "${it.name} (${Money.formatQty(it.currentStock)} ${it.unit})") },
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
                        OutlinedTextField(value = itemName, onValueChange = { itemName = it }, label = { Text("Material / Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = eventDate, onValueChange = { eventDate = it }, label = { Text("Date (YYYY-MM-DD) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = whName, onValueChange = { whName = it }, label = { Text("Warehouse (e.g. P-03 Warehouse)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        ErpUnitDropdown(
                            value = lineUnit,
                            onValueChange = { lineUnit = it },
                            companyUnitsCsv = settings?.measurementUnitsCsv,
                            label = "Unit (pcs, kg, g, L, box...)",
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (stage != "WASTAGE_LOG" && stage != "RETURN_TO_WAREHOUSE") {
                            OutlinedTextField(value = qtyTxt, onValueChange = { qtyTxt = it }, label = { Text("Quantity ($lineUnit) *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (stage == "RETURN_TO_WAREHOUSE") {
                            OutlinedTextField(value = returnTxt, onValueChange = { returnTxt = it }, label = { Text("Return Balance Qty ($lineUnit) *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (stage == "WASTAGE_LOG") {
                            OutlinedTextField(value = sweepingTxt, onValueChange = { sweepingTxt = it }, label = { Text("Floor / Sweeping Loss ($lineUnit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = processTxt, onValueChange = { processTxt = it }, label = { Text("Process / Fluff / Trim Loss ($lineUnit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = sampleTxt, onValueChange = { sampleTxt = it }, label = { Text("Sample Qty ($lineUnit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = damagedTxt, onValueChange = { damagedTxt = it }, label = { Text("Damaged Qty ($lineUnit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        OutlinedTextField(value = costTxt, onValueChange = { costTxt = it }, label = { Text("Unit Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = remarks, onValueChange = { remarks = it }, label = { Text("Remarks / Reason") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        if (stage == "RECEIVED") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = checkedOk, onCheckedChange = { checkedOk = it })
                                Text("Materials Checked OK ✓", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (pickedItemId.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = syncStock, onCheckedChange = { syncStock = it })
                                Text("Auto-Update Warehouse Stock", fontSize = 13.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = itemName.isNotBlank(),
                        onClick = {
                            ops.onRecordJobLine(
                                selectedJob.id, selectedJob.jobNumber,
                                if (stage == "PRODUCTION_RUN") "PRODUCTION_OUTPUT" else category,
                                stage, pickedItemId, itemName, selectedJob.batchOrBlendNo, whName,
                                lineUnit, eventDate, qtyTxt.toDoubleOrNull() ?: 0.0,
                                sweepingTxt.toDoubleOrNull() ?: 0.0, processTxt.toDoubleOrNull() ?: 0.0,
                                sampleTxt.toDoubleOrNull() ?: 0.0, damagedTxt.toDoubleOrNull() ?: 0.0,
                                returnTxt.toDoubleOrNull() ?: 0.0, 0.0, 0.0,
                                Money.parseToCents(costTxt), checkedOk, remarks, syncStock
                            )
                            showLineDialog = false
                        }
                    ) { Text("Save Entry", fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = { showLineDialog = false }) { Text("Cancel") } }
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
        var oType by remember { mutableStateOf(orderTypes.firstOrNull() ?: "Company Order") }
        var qty by remember { mutableStateOf("") }
        var u by remember { mutableStateOf("pcs") }
        var allow by remember { mutableStateOf("2") }
        var bNo by remember { mutableStateOf("") }
        var bName by remember { mutableStateOf("") }
        var area by remember { mutableStateOf("") }
        var sDate by remember { mutableStateOf(todayDateIso()) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Create Job Order", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = jobNo, onValueChange = { jobNo = it }, label = { Text("Job Number (e.g. HPJO 390, auto if blank)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    PosDropdownField(
                        label = "Order Type",
                        selectedLabel = oType,
                        options = orderTypes.map { PosDropdownOption(it, it) },
                        allowCustom = true,
                        onSelect = { oType = it.value },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Ship / Planned Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1.1f))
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
                    OutlinedTextField(value = bNo, onValueChange = { bNo = it }, label = { Text("Batch / Blend No (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Batch / Blend Name (Optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = area, onValueChange = { area = it }, label = { Text("Production Unit / Area") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
        var unit by remember { mutableStateOf("kg") }
        var whName by remember { mutableStateOf(warehouses.firstOrNull()?.name.orEmpty()) }
        var batch by remember { mutableStateOf("") }
        var stock by remember { mutableStateOf("") }
        var minSt by remember { mutableStateOf("") }
        var cost by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddItem = false },
            title = { Text("Add Inventory Item", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code / Barcode (Auto)") }, singleLine = true)
                    PosDropdownField(
                        label = "Inventory Type",
                        selectedLabel = type,
                        options = listOf("Raw Material", "Packaging Material", "Semi-Finished Product", "Finished Product", "Consumable", "Custom").map { PosDropdownOption(it, it) },
                        onSelect = { type = it.value }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ErpUnitDropdown(
                            value = unit,
                            onValueChange = { unit = it },
                            companyUnitsCsv = settings?.measurementUnitsCsv,
                            label = "Unit",
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(value = stock, onValueChange = { stock = it }, label = { Text("Opening Stock") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = minSt, onValueChange = { minSt = it }, label = { Text("Min Reorder") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cost, onValueChange = { cost = it }, label = { Text("Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = whName, onValueChange = { whName = it }, label = { Text("Warehouse") }, singleLine = true)
                    OutlinedTextField(value = batch, onValueChange = { batch = it }, label = { Text("Batch / Lot No") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val whId = warehouses.firstOrNull { it.name == whName }?.id.orEmpty()
                    ops.onSaveInventoryItem(name, code, type, unit, whId, whName, batch, stock.toDoubleOrNull() ?: 0.0, minSt.toDoubleOrNull() ?: 0.0, Money.parseToCents(cost))
                    showAddItem = false
                }) { Text("Save Item") }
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
private fun ErpReportsAndroidView(cur: String, jobOrders: List<ErpJobOrderEntity>, jobLines: List<ErpJobLineEntity>, items: List<ErpInventoryItemEntity>) {
    val redCount = remember(jobOrders, jobLines) { jobOrders.count { ErpVarianceCalculator.compute(it, jobLines.filter { l -> l.jobOrderId == it.id }).statusColor == "RED" } }
    val lowStock = remember(items) { items.count { it.minStock > 0.0 && it.currentStock <= it.minStock } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text("ERP Reports & Variance Summary", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
        PosCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Total Jobs: ${jobOrders.size} • Over Allowance (RED): $redCount", fontWeight = FontWeight.Bold, color = if (redCount > 0) RoseDanger else EmeraldPay)
                Text("Inventory Items: ${items.size} • Low Stock Alerts: $lowStock", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        jobOrders.forEach { j ->
            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("#${j.jobNumber} (${j.status.replace("_", " ")})", fontWeight = FontWeight.Bold)
                        Text("${v.statusColor} (${v.extraUsedPercent}%)", fontWeight = FontWeight.ExtraBold, color = if (v.statusColor == "RED") RoseDanger else EmeraldPay)
                    }
                    Text("Net: ${Money.formatQty(v.netConsumedQty)} / ${Money.formatQty(v.baseQty)} ${j.unit} • Loss: ${Money.formatQty(v.totalWastageAndSamplesQty)} • Cost: ${Money.format(v.totalCostCents, cur)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
