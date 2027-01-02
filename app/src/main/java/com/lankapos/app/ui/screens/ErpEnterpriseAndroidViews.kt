package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.theme.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun isoToday(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

@Composable
fun ErpProductionAndBomAndroidView(
    setupRecords: List<ErpSetupRecordEntity>,
    jobOrders: List<ErpJobOrderEntity>,
    jobLines: List<ErpJobLineEntity>,
    ops: ErpOpsCallbacks
) {
    var tab by remember { mutableStateOf("ORDERS") } // ORDERS | BOM | MACHINES
    val boms = remember(setupRecords) { setupRecords.filter { it.kind == "BOM" && it.isActive } }
    val machines = remember(setupRecords) { setupRecords.filter { (it.kind == "MACHINE" || it.kind == "PRODUCTION_AREA") && it.isActive } }
    var showAddBom by remember { mutableStateOf(false) }
    var showAddMach by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { PosChip("Production (${jobOrders.size})", tab == "ORDERS", { tab = "ORDERS" }) }
            item { PosChip("BOM Formulas (${boms.size})", tab == "BOM", { tab = "BOM" }) }
            item { PosChip("Lines & Machines (${machines.size})", tab == "MACHINES", { tab = "MACHINES" }) }
        }

        when (tab) {
            "ORDERS" -> {
                if (jobOrders.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No production orders yet. Create an order in the Orders tab to track Planned vs Actual progress.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
                    }
                } else {
                    jobOrders.forEach { j ->
                        val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
                        val rem = (j.plannedQty - v.producedQty).coerceAtLeast(0.0)
                        val ratio = if (j.plannedQty > 0.0) (v.producedQty / j.plannedQty).toFloat().coerceIn(0f, 1f) else 0f
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Order #${j.jobNumber}", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                                    Text("${ErpVarianceCalculator.formatOrderStatus(j.status)} • ${(ratio * 100).toInt()}%", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                }
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    color = if (ratio >= 1f) EmeraldPay else BrandBlue,
                                    trackColor = BrandBlue.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth().height(7.dp)
                                )
                                Text(
                                    "Planned: ${Money.formatQty(j.plannedQty)} ${j.unit} • Produced: ${Money.formatQty(v.producedQty)} • Remaining: ${Money.formatQty(rem)}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            "BOM" -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Bill of Materials (${boms.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Button(onClick = { showAddBom = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("+ Add BOM", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (boms.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Define standard materials per finished unit (BOM) so the system compares Standard vs Actual consumption.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
                    }
                } else {
                    boms.forEach { b ->
                        val summaryText = remember(b.detailsJson) {
                            runCatching {
                                val obj = JSONObject(b.detailsJson)
                                val arr = obj.optJSONArray("materials") ?: JSONArray()
                                val parts = mutableListOf<String>()
                                for (i in 0 until arr.length()) {
                                    val m = arr.getJSONObject(i)
                                    parts.add("${m.optString("materialName")}: ${Money.formatQty(m.optDouble("qtyPerUnit"))} ${m.optString("unit", "kg")} (${m.optDouble("expectedWastagePct")}% waste)")
                                }
                                parts.joinToString(" • ")
                            }.getOrDefault("")
                        }
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(b.name, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                    if (summaryText.isNotBlank()) Text(summaryText, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { ops.onDeleteSetupRecord(b) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Production Lines & Machines (${machines.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    Button(onClick = { showAddMach = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("+ Add Line/Machine", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (machines.isEmpty()) {
                    PosCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Register your machines, workstations or production lines here.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
                    }
                } else {
                    machines.forEach { m ->
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${if (m.code.isNotBlank()) "[${m.code}] " else ""}${m.name}", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                IconButton(onClick = { ops.onDeleteSetupRecord(m) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBom) {
        var prod by remember { mutableStateOf("") }
        var mat by remember { mutableStateOf("") }
        var qtyPer by remember { mutableStateOf("1") }
        var unit by remember { mutableStateOf("kg") }
        var waste by remember { mutableStateOf("2") }
        AlertDialog(
            onDismissRequest = { showAddBom = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add BOM Formula", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = prod, onValueChange = { prod = it }, label = { Text("Finished Product Name *") }, singleLine = true)
                    OutlinedTextField(value = mat, onValueChange = { mat = it }, label = { Text("Required Material *") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = qtyPer, onValueChange = { qtyPer = it }, label = { Text("Qty/Unit") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.weight(0.8f))
                        OutlinedTextField(value = waste, onValueChange = { waste = it }, label = { Text("Waste %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(0.8f))
                    }
                }
            },
            confirmButton = {
                Button(enabled = prod.isNotBlank() && mat.isNotBlank(), onClick = {
                    val matObj = JSONObject().apply {
                        put("materialName", mat.trim())
                        put("qtyPerUnit", qtyPer.toDoubleOrNull() ?: 1.0)
                        put("unit", unit.trim().ifBlank { "kg" })
                        put("expectedWastagePct", waste.toDoubleOrNull() ?: 2.0)
                    }
                    val details = JSONObject().apply {
                        put("outputUnit", "pcs")
                        put("materials", JSONArray().put(matObj))
                    }.toString()
                    ops.onSaveSetupRecord("BOM", prod.trim().take(10).uppercase(Locale.US), prod.trim(), details)
                    showAddBom = false
                }) { Text("Save BOM", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddBom = false }) { Text("Cancel") } }
        )
    }

    if (showAddMach) {
        var code by remember { mutableStateOf("") }
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddMach = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Line / Machine", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code (e.g. LINE-01)") }, singleLine = true)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Machine / Line Name *") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    ops.onSaveSetupRecord("MACHINE", code.trim(), name.trim(), "{}")
                    showAddMach = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddMach = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ErpPurchasingPipelineAndroidView(
    cur: String,
    setupRecords: List<ErpSetupRecordEntity>,
    items: List<ErpInventoryItemEntity>,
    jobLines: List<ErpJobLineEntity>,
    ops: ErpOpsCallbacks
) {
    val suppliers = remember(setupRecords) { setupRecords.filter { it.kind == "SUPPLIER" } }
    val pos = remember(jobLines) { jobLines.filter { it.lineCategory == "PURCHASE_ORDER" } }
    var stageFilter by remember { mutableStateOf("ALL") }
    var showAddPo by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Purchasing Pipeline (${pos.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Button(onClick = { showAddPo = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Text("+ New Purchase", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { PosChip("All (${pos.size})", stageFilter == "ALL", { stageFilter = "ALL" }) }
            items(ErpVarianceCalculator.PURCHASE_STAGES) { st ->
                val cnt = pos.count { it.stage == st.first }
                PosChip("${st.second} ($cnt)", stageFilter == st.first, { stageFilter = st.first })
            }
        }
        val visible = if (stageFilter == "ALL") pos else pos.filter { it.stage == stageFilter }
        if (visible.isEmpty()) {
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Text("Track Purchase Request → Approval → PO → Goods Received → Inspection → Supplier Invoice.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            }
        } else {
            visible.forEach { p ->
                val stLabel = ErpVarianceCalculator.PURCHASE_STAGES.firstOrNull { it.first == p.stage }?.second ?: p.stage
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${p.itemName} (${Money.formatQty(p.qty)} ${p.unit})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                            Text("$stLabel • ${p.eventDate} • ${p.remarks}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(Money.format((p.qty * p.unitCostCents).toLong(), cur), fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                    }
                }
            }
        }
    }

    if (showAddPo) {
        var stage by remember { mutableStateOf("PO_REQUEST") }
        var sup by remember { mutableStateOf(suppliers.firstOrNull()?.name.orEmpty()) }
        var item by remember { mutableStateOf(items.firstOrNull()?.name.orEmpty()) }
        var qty by remember { mutableStateOf("") }
        var unit by remember { mutableStateOf(items.firstOrNull()?.unit?.ifBlank { "pcs" } ?: "pcs") }
        var cost by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPo = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("New Purchase Entry", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PosDropdownField(
                        label = "Stage",
                        selectedLabel = ErpVarianceCalculator.PURCHASE_STAGES.firstOrNull { it.first == stage }?.second ?: stage,
                        options = ErpVarianceCalculator.PURCHASE_STAGES.map { PosDropdownOption(it.first, it.second) },
                        onSelect = { stage = it.value },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = sup, onValueChange = { sup = it }, label = { Text("Supplier") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = item, onValueChange = { item = it }, label = { Text("Material / Item *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Qty *") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.weight(0.8f))
                    }
                    OutlinedTextField(value = cost, onValueChange = { cost = it }, label = { Text("Unit Price ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(enabled = item.isNotBlank(), onClick = {
                    val matched = items.firstOrNull { it.name.equals(item.trim(), true) }
                    ops.onRecordJobLine(
                        "", "", "PURCHASE_ORDER", stage, matched?.id.orEmpty(), item.trim(), "",
                        matched?.warehouseName.orEmpty(), unit.ifBlank { "pcs" }, isoToday(),
                        qty.toDoubleOrNull() ?: 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                        Money.parseToCents(cost), stage == "PO_INSPECTED" || stage == "PO_INVOICED",
                        if (sup.isNotBlank()) "Supplier: $sup" else "", matched != null && (stage == "PO_RECEIVED" || stage == "PO_ORDER")
                    )
                    showAddPo = false
                }) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddPo = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ErpCustomersAndroidView(
    cur: String,
    setupRecords: List<ErpSetupRecordEntity>,
    jobOrders: List<ErpJobOrderEntity>,
    ops: ErpOpsCallbacks
) {
    val customers = remember(setupRecords) { setupRecords.filter { it.kind == "CUSTOMER" && it.isActive } }
    var showAdd by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Customers (${customers.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
            Button(onClick = { showAdd = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Text("+ Add Customer", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (customers.isEmpty()) {
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Text("Register customers here to link production orders and track total order value.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(14.dp))
            }
        } else {
            customers.forEach { c ->
                val linked = jobOrders.filter { it.customerOrRef.equals(c.name, true) }
                val totalRev = linked.sumOf { it.orderRevenueCents }
                PosCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                            Text(
                                "${if (c.code.isNotBlank()) "${c.code} • " else ""}${linked.size} order(s)" + if (totalRev > 0L) " • ${Money.format(totalRev, cur)}" else "",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { ops.onDeleteSetupRecord(c) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Customer", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Customer / Company Name *") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Contact Phone") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    ops.onSaveSetupRecord("CUSTOMER", phone.trim(), name.trim(), "{}")
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ErpOrderCloseChecklistDialog(
    orderNo: String,
    checks: List<ErpVarianceCalculator.CloseCheckItem>,
    onConfirmClose: () -> Unit,
    onDismiss: () -> Unit
) {
    val canClose = checks.filter { it.required }.all { it.passed }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Close Order #$orderNo — Checklist", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Verify materials, approvals, output, returns, quality & costing before closing.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                checks.forEach { c ->
                    val bg = if (c.passed) EmeraldBg else if (c.required) RoseBg else AmberBg
                    val fg = if (c.passed) EmeraldPay else if (c.required) RoseDanger else AmberWarn
                    Surface(color = bg, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (c.passed) Icons.Default.CheckCircle else Icons.Default.Warning, null, tint = fg, modifier = Modifier.size(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${c.label}${if (c.required) " *" else ""}", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text(c.detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canClose,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F172A), contentColor = Color.White),
                onClick = onConfirmClose
            ) { Text("Confirm Close", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
