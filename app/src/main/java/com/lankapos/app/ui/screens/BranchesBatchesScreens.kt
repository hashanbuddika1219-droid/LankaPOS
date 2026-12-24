package com.lankapos.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun BranchesScreen(
    shop: ShopEntity,
    branches: List<BranchEntity>,
    products: List<ProductEntity>,
    transfers: List<StockTransferEntity>,
    onBack: () -> Unit,
    onSelectBranch: (String) -> Unit,
    onSaveBranch: (String, String, String, Boolean, String) -> Unit,
    onDeleteBranch: (String) -> Unit,
    onTransfer: (BranchEntity, BranchEntity, ProductEntity, Double, String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var editingBranch by remember { mutableStateOf<BranchEntity?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var deleteBranchTarget by remember { mutableStateOf<BranchEntity?>(null) }
    var showTr by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Branches & Transfers", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosChip("Branches (${branches.size})", tab == 0, { tab = 0 })
                PosChip("Transfers (${transfers.size})", tab == 1, { tab = 1 })
            }
            if (tab == 0) {
                LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(branches, key = { it.id }) { b ->
                        PosCard(onClick = { onSelectBranch(b.id) }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(b.name, fontWeight = FontWeight.Bold)
                                    Text(listOf(b.address, b.phone).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Tap to set active" }, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (shop.activeBranchId == b.id) StatusBadge("Active", EmeraldPay, EmeraldBg)
                                    IconButton(onClick = { editingBranch = b; showAdd = true }) { Icon(Icons.Default.Edit, "Edit") }
                                    if (!b.isDefault && shop.activeBranchId != b.id) {
                                        IconButton(onClick = { deleteBranchTarget = b }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (transfers.isEmpty()) EmptyBox(Icons.Default.Store, "No transfers yet", "Add 2 branches then transfer stock.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(transfers, key = { it.id }) { t ->
                        PosCard {
                            Column(Modifier.padding(14.dp)) {
                                Text("${t.productName} ×${Money.formatQty(t.qty)}", fontWeight = FontWeight.Bold)
                                Text("${t.fromBranchName} → ${t.toBranchName}", color = BrandBlue, style = MaterialTheme.typography.bodySmall)
                                Text("${t.actorName} • ${Money.formatDateTime(t.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { if (tab == 0) { editingBranch = null; showAdd = true } else showTr = true },
            containerColor = BrandBlue, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) { Icon(Icons.Default.Add, "Add") }
    }

    if (showAdd) {
        var name by remember(editingBranch?.id) { mutableStateOf(editingBranch?.name.orEmpty()) }
        var addr by remember(editingBranch?.id) { mutableStateOf(editingBranch?.address.orEmpty()) }
        var phone by remember(editingBranch?.id) { mutableStateOf(editingBranch?.phone.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showAdd = false }, title = { Text(if (editingBranch == null) "Add Branch" else "Edit Branch") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Branch Name*") }, singleLine = true)
                OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") })
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
            } },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    onSaveBranch(name, addr, phone, editingBranch?.isDefault ?: branches.isEmpty(), editingBranch?.id.orEmpty())
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    deleteBranchTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteBranchTarget = null },
            title = { Text("Delete ${b.name}?") },
            text = { Text("Remove this branch from the list?") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White), onClick = { onDeleteBranch(b.id); deleteBranchTarget = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteBranchTarget = null }) { Text("Cancel") } }
        )
    }

    if (showTr) {
        var fromB by remember { mutableStateOf(branches.firstOrNull()) }
        var toB by remember { mutableStateOf(branches.getOrNull(1)) }
        var prod by remember { mutableStateOf(products.firstOrNull()) }
        var qtyStr by remember { mutableStateOf("1") }
        val branchOpts = remember(branches) { branches.map { PosDropdownOption(it.id, it.name, it.address) } }
        val prodOpts = remember(products) { products.map { PosDropdownOption(it.id, it.name, "${Money.formatQty(it.stockQty)} ${it.unit}") } }
        AlertDialog(
            onDismissRequest = { showTr = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Transfer Stock") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (branches.size < 2 || products.isEmpty()) Text("Need at least 2 branches and 1 product.", color = RoseDanger)
                else {
                    PosDropdownField("From Branch*", fromB?.name.orEmpty(), branchOpts, { opt -> fromB = branches.firstOrNull { it.id == opt.value } }, modifier = Modifier.fillMaxWidth())
                    PosDropdownField("To Branch*", toB?.name.orEmpty(), branchOpts, { opt -> toB = branches.firstOrNull { it.id == opt.value } }, modifier = Modifier.fillMaxWidth())
                    PosDropdownField("Product*", prod?.name.orEmpty(), prodOpts, { opt -> prod = products.firstOrNull { it.id == opt.value } }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = qtyStr, onValueChange = { qtyStr = it }, label = { Text("Qty (${prod?.unit ?: "pcs"})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            } },
            confirmButton = {
                Button(enabled = fromB != null && toB != null && fromB?.id != toB?.id && prod != null && (qtyStr.toDoubleOrNull() ?: 0.0) > 0, onClick = {
                    onTransfer(fromB!!, toB!!, prod!!, qtyStr.toDoubleOrNull() ?: 1.0, "Branch transfer")
                    showTr = false
                }) { Text("Transfer") }
            },
            dismissButton = { TextButton(onClick = { showTr = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun BatchesScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    batches: List<ProductBatchEntity>,
    onBack: () -> Unit,
    onSaveBatch: (ProductEntity, String, Double, Long, Long?, Long?) -> Unit,
    onDeleteBatch: (String) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var deleteBatchTarget by remember { mutableStateOf<ProductBatchEntity?>(null) }
    val now = remember { System.currentTimeMillis() }
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Batches & Expiry", onBack)
            if (batches.isEmpty()) EmptyBox(Icons.Default.Inventory, "No batches yet", "Track batch numbers, MFG & expiry dates.")
            else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(batches, key = { it.id }) { b ->
                    val expired = b.expiryDateMillis != null && b.expiryDateMillis in 1 until now
                    val soon = b.expiryDateMillis != null && b.expiryDateMillis in now..(now + 30L * 86_400_000L)
                    PosCard {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${b.productName} • ${b.batchNumber}", fontWeight = FontWeight.Bold)
                                Text("Qty: ${Money.formatQty(b.qty)} • Exp: ${Money.formatDate(b.expiryDateMillis)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusBadge(if (expired) "Expired" else if (soon) "Soon" else "OK", if (expired) RoseDanger else if (soon) AmberWarn else EmeraldPay, if (expired) RoseBg else if (soon) AmberBg else EmeraldBg)
                                IconButton(onClick = { deleteBatchTarget = b }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(onClick = { showAdd = true }, containerColor = BrandBlue, contentColor = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Default.Add, "Add Batch")
        }
    }

    if (showAdd) {
        var prod by remember { mutableStateOf(products.firstOrNull()) }
        var batchNo by remember { mutableStateOf("") }
        var qtyStr by remember { mutableStateOf("10") }
        var expStr by remember { mutableStateOf("") }
        val prodOpts = remember(products) { products.map { PosDropdownOption(it.id, it.name, "${Money.formatQty(it.stockQty)} ${it.unit}") } }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Batch") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (products.isEmpty()) {
                    Text("Add at least 1 product in Inventory first.", color = RoseDanger)
                } else {
                    PosDropdownField("Product*", prod?.name.orEmpty(), prodOpts, { opt -> prod = products.firstOrNull { it.id == opt.value } }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = batchNo, onValueChange = { batchNo = it }, label = { Text("Batch #*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = qtyStr, onValueChange = { qtyStr = it }, label = { Text("Qty (${prod?.unit ?: "pcs"})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = expStr, onValueChange = { expStr = it }, label = { Text("EXP Date (DD/MM/YYYY)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            } },
            confirmButton = {
                Button(enabled = prod != null && batchNo.isNotBlank(), onClick = {
                    val exp = if (expStr.isBlank()) null else runCatching { df.parse(expStr.trim())?.time }.getOrNull()
                    onSaveBatch(prod!!, batchNo, qtyStr.toDoubleOrNull() ?: 0.0, prod!!.purchasePriceCents, null, exp)
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    deleteBatchTarget?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteBatchTarget = null },
            title = { Text("Delete Batch ${b.batchNumber}?") },
            text = { Text("Remove batch record for ${b.productName}?") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White), onClick = { onDeleteBatch(b.id); deleteBatchTarget = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteBatchTarget = null }) { Text("Cancel") } }
        )
    }
}
