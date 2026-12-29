package com.lankapos.app.ui.screens

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.NeutralBadge
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import java.util.Calendar

private data class PoDraftLine(
    val product: ProductEntity,
    val qty: Double,
    val unitCostCents: Long
) {
    val lineTotalCents: Long get() = Money.multiplyQtyCents(qty, unitCostCents)
}

@Composable
fun SuppliersAndPurchasesScreen(
    shop: ShopEntity,
    suppliers: List<SupplierEntity>,
    purchases: List<PurchaseEntity>,
    products: List<ProductEntity>,
    onBack: () -> Unit,
    onSaveSupplier: (SupplierEntity) -> Unit,
    onDeleteSupplier: (String) -> Unit,
    onPaySupplier: (SupplierEntity, Long, String, String) -> Unit,
    onCreatePurchase: (SupplierEntity, List<Pair<ProductEntity, Pair<Double, Long>>>, Long, Boolean, String, Long) -> Unit,
    onReceivePo: (PurchaseEntity) -> Unit
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val cur = shop.currency
    var tab by remember { mutableIntStateOf(0) }
    var editingSup by remember { mutableStateOf<SupplierEntity?>(null) }
    var showSupDialog by remember { mutableStateOf(false) }
    var payingSup by remember { mutableStateOf<SupplierEntity?>(null) }
    var deleteSupTarget by remember { mutableStateOf<SupplierEntity?>(null) }
    var showAddPo by remember { mutableStateOf(false) }

    // Full-screen Multi-Item Purchase Order Builder
    if (showAddPo) {
        BackHandler { showAddPo = false }
        var selectedSupplier by remember { mutableStateOf(suppliers.firstOrNull()) }
        var selectedProduct by remember { mutableStateOf(products.firstOrNull()) }
        var qtyStr by remember { mutableStateOf("1") }
        var costStr by remember { mutableStateOf(selectedProduct?.let { Money.formatInput(it.purchasePriceCents) }.orEmpty()) }
        var purchaseDateMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var receiveNow by remember { mutableStateOf(true) }
        var paidStr by remember { mutableStateOf("") }
        var paidEditedManually by remember { mutableStateOf(false) }
        var notes by remember { mutableStateOf("") }
        val draftItems = remember { mutableStateListOf<PoDraftLine>() }

        val orderTotalCents = draftItems.sumOf { it.lineTotalCents }
        LaunchedEffect(orderTotalCents, receiveNow) {
            if (!paidEditedManually) {
                paidStr = if (receiveNow && orderTotalCents > 0L) Money.formatInput(orderTotalCents) else "0"
            }
        }

        val supOpts = remember(suppliers) { suppliers.map { PosDropdownOption(it.id, it.name, it.phone) } }
        val prodOpts = remember(products, cur) {
            products.map {
                PosDropdownOption(
                    it.id,
                    it.name,
                    "${Money.formatQty(it.stockQty)} ${it.unit} • Cost ${Money.format(it.purchasePriceCents, cur)}"
                )
            }
        }

        fun pickDate() {
            val cal = Calendar.getInstance().apply { timeInMillis = purchaseDateMs }
            DatePickerDialog(
                context,
                { _, y, m, d ->
                    purchaseDateMs = Calendar.getInstance().apply {
                        set(Calendar.YEAR, y)
                        set(Calendar.MONTH, m)
                        set(Calendar.DAY_OF_MONTH, d)
                    }.timeInMillis
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        fun addDraftLine() {
            val p = selectedProduct ?: return
            val q = qtyStr.toDoubleOrNull() ?: 0.0
            if (q <= 0.0) return
            val c = Money.parseToCents(costStr).coerceAtLeast(0L)
            val existingIdx = draftItems.indexOfFirst { it.product.id == p.id && it.unitCostCents == c }
            if (existingIdx >= 0) {
                val prev = draftItems[existingIdx]
                draftItems[existingIdx] = prev.copy(qty = prev.qty + q)
            } else {
                draftItems.add(0, PoDraftLine(p, q, c))
            }
            qtyStr = "1"
        }

        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            TopBarHeader(s.newPurchaseOrder, onBack = { showAddPo = false })
            if (suppliers.isEmpty() || products.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    EmptyBox(Icons.Default.ShoppingCart, s.newPurchaseOrder, "Add at least 1 supplier and 1 product first.")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Supplier & Purchase Date Card
                    item {
                        PosCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                PosDropdownField(
                                    label = "${s.selectSupplier}*",
                                    selectedLabel = selectedSupplier?.name.orEmpty(),
                                    options = supOpts,
                                    onSelect = { opt -> selectedSupplier = suppliers.firstOrNull { it.id == opt.value } },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = { pickDate() },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).height(46.dp)
                                    ) {
                                        Icon(Icons.Default.CalendarMonth, null, modifier = Modifier.size(17.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("${s.purchaseDate}: ${Money.formatDate(purchaseDateMs)}", fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                OutlinedTextField(
                                    value = notes,
                                    onValueChange = { notes = it },
                                    label = { Text("${s.notes} / Supplier Invoice #") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // 2. Add Item to Order Card
                    item {
                        PosCard(borderColor = BrandBlue.copy(alpha = 0.35f)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(s.addItemToOrder, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                PosDropdownField(
                                    label = "Product*",
                                    selectedLabel = selectedProduct?.name.orEmpty(),
                                    options = prodOpts,
                                    onSelect = { opt ->
                                        val picked = products.firstOrNull { it.id == opt.value }
                                        selectedProduct = picked
                                        if (picked != null) costStr = Money.formatInput(picked.purchasePriceCents)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = qtyStr,
                                        onValueChange = { qtyStr = it },
                                        label = { Text("${s.quantity} (${selectedProduct?.unit ?: "pcs"})") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    OutlinedTextField(
                                        value = costStr,
                                        onValueChange = { costStr = it },
                                        label = { Text("${s.unitCost} ($cur)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1.1f)
                                    )
                                }
                                Button(
                                    enabled = selectedProduct != null && (qtyStr.toDoubleOrNull() ?: 0.0) > 0.0,
                                    onClick = { addDraftLine() },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().height(44.dp)
                                ) {
                                    Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(s.addItemToOrder, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // 3. Added Order Items List
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${s.orderItemsList} (${draftItems.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                            if (draftItems.isNotEmpty()) {
                                Text(Money.format(orderTotalCents, cur), fontWeight = FontWeight.ExtraBold, color = BrandBlue, fontSize = 15.sp)
                            }
                        }
                    }

                    if (draftItems.isEmpty()) {
                        item {
                            PosCard {
                                Text(
                                    "Add one or more items above to build your Purchase Order.",
                                    color = InkSubtle,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(draftItems, key = { idx, it -> "${it.product.id}_${it.unitCostCents}_$idx" }) { idx, line ->
                            PosCard {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(line.product.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${Money.formatQty(line.qty)} ${line.product.unit} × ${Money.format(line.unitCostCents, cur)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkSubtle
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(Money.format(line.lineTotalCents, cur), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                        IconButton(onClick = { draftItems.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Receive & Payment Card
                    item {
                        PosCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = receiveNow, onCheckedChange = { receiveNow = it })
                                    Text(s.receiveImmediately, fontWeight = FontWeight.SemiBold)
                                }
                                if (receiveNow) {
                                    OutlinedTextField(
                                        value = paidStr,
                                        onValueChange = { paidStr = it; paidEditedManually = true },
                                        label = { Text("${s.paidAmount} ($cur)") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    val paidCents = Money.parseToCents(paidStr).coerceIn(0L, orderTotalCents)
                                    val dueCents = (orderTotalCents - paidCents).coerceAtLeast(0L)
                                    if (dueCents > 0L) {
                                        Text(
                                            "${s.balanceDue}: ${Money.format(dueCents, cur)} (added to supplier payable)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AmberWarn,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Sticky Bottom Save Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                ) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${draftItems.size} items", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            Text(Money.format(orderTotalCents, cur), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        }
                        Button(
                            enabled = selectedSupplier != null && draftItems.isNotEmpty(),
                            onClick = {
                                val supVal = selectedSupplier!!
                                val paidCents = if (receiveNow) Money.parseToCents(paidStr).coerceIn(0L, orderTotalCents) else 0L
                                onCreatePurchase(
                                    supVal,
                                    draftItems.map { it.product to (it.qty to it.unitCostCents) },
                                    paidCents,
                                    receiveNow,
                                    notes.trim(),
                                    purchaseDateMs
                                )
                                showAddPo = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (receiveNow) s.receiveStock else s.createPo, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
        return
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader(s.suppliers, onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosChip("${s.suppliersTab} (${suppliers.size})", tab == 0, { tab = 0 })
                PosChip("${s.purchasesTab} (${purchases.size})", tab == 1, { tab = 1 })
            }
            if (tab == 0) {
                if (suppliers.isEmpty()) EmptyBox(Icons.Default.LocalShipping, "No suppliers yet", "Add suppliers to create multi-item Purchase Orders and receive stock.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suppliers, key = { it.id }) { sup ->
                        PosCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sup.name, fontWeight = FontWeight.Bold)
                                        Text(listOf(sup.phone, sup.address).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "No phone" }, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                    }
                                    StatusBadge("Due ${Money.format(sup.outstandingCents, cur)}", if (sup.outstandingCents > 0) AmberWarn else EmeraldPay, if (sup.outstandingCents > 0) AmberBg else EmeraldBg)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { payingSup = sup }) { Text("Pay Due") }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (sup.phone.isNotBlank()) {
                                            IconButton(onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${sup.phone.trim()}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                            }) { Icon(Icons.Default.Call, "Call", tint = EmeraldPay) }
                                        }
                                        IconButton(onClick = { editingSup = sup; showSupDialog = true }) { Icon(Icons.Default.Edit, s.edit) }
                                        IconButton(onClick = { deleteSupTarget = sup }) { Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (purchases.isEmpty()) EmptyBox(Icons.Default.ShoppingCart, "No purchases yet", "Tap + to create a multi-item Purchase Order or receive stock.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(purchases, key = { it.id }) { po ->
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${po.purchaseNumber} • ${po.supplierName}", fontWeight = FontWeight.Bold)
                                    Text("${Money.format(po.totalCents, cur)} • ${Money.formatDate(po.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                    if (po.outstandingCents > 0L) {
                                        Text("${s.balanceDue}: ${Money.format(po.outstandingCents, cur)}", style = MaterialTheme.typography.labelSmall, color = AmberWarn, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (po.notes.isNotBlank()) {
                                        Text(po.notes, style = MaterialTheme.typography.labelSmall, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (po.status == "ORDERED" || po.status == "DRAFT") {
                                    Button(onClick = { onReceivePo(po) }) { Text("Receive") }
                                } else StatusBadge(po.status, EmeraldPay, EmeraldBg)
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { if (tab == 0) { editingSup = null; showSupDialog = true } else showAddPo = true },
            containerColor = BrandBlue, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) { Icon(Icons.Default.Add, s.add) }
    }

    if (showSupDialog) {
        var name by remember { mutableStateOf(editingSup?.name.orEmpty()) }
        var phone by remember { mutableStateOf(editingSup?.phone.orEmpty()) }
        var addr by remember { mutableStateOf(editingSup?.address.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showSupDialog = false },
            title = { Text(if (editingSup == null) "Add Supplier" else "Edit Supplier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Supplier Name*") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text(s.phone) }, singleLine = true)
                    OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text(s.address) })
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    onSaveSupplier((editingSup ?: SupplierEntity("", shop.id, name.trim())).copy(name = name.trim(), phone = phone.trim(), address = addr.trim()))
                    showSupDialog = false
                }) { Text(s.save) }
            },
            dismissButton = { TextButton(onClick = { showSupDialog = false }) { Text(s.cancel) } }
        )
    }

    payingSup?.let { sup ->
        var amt by remember { mutableStateOf(Money.formatInput(sup.outstandingCents)) }
        var method by remember { mutableStateOf("CASH") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { payingSup = null },
            title = { Text("Pay ${sup.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Outstanding: ${Money.format(sup.outstandingCents, cur)}", color = AmberWarn, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CASH", "BANK", "CARD").forEach { m -> PosChip(m, method == m, { method = m }) }
                    }
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text(s.notes) }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = Money.parseToCents(amt) > 0L, onClick = {
                    onPaySupplier(sup, Money.parseToCents(amt), method, note)
                    payingSup = null
                }) { Text("Record Payment") }
            },
            dismissButton = { TextButton(onClick = { payingSup = null }) { Text(s.cancel) } }
        )
    }

    deleteSupTarget?.let { sup ->
        AlertDialog(
            onDismissRequest = { deleteSupTarget = null },
            title = { Text("${s.delete} ${sup.name}?") },
            text = { Text("Past purchase history remains intact.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger), onClick = {
                    onDeleteSupplier(sup.id); deleteSupTarget = null
                }) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteSupTarget = null }) { Text(s.cancel) } }
        )
    }
}

@Composable
fun ExpensesAndDrawerScreen(
    shop: ShopEntity,
    expenses: List<ExpenseEntity>,
    openSession: CashDrawerSessionEntity?,
    sessions: List<CashDrawerSessionEntity>,
    entries: List<CashDrawerEntryEntity>,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onAddExpense: (String, String, Long, Boolean) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onOpenSession: (Long) -> Unit,
    onCashMove: (String, Long, String) -> Unit,
    onCloseSession: (CashDrawerSessionEntity, Long) -> Unit
) {
    val cur = shop.currency
    var tab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var showExpDialog by remember { mutableStateOf(false) }
    var deleteExpTarget by remember { mutableStateOf<ExpenseEntity?>(null) }
    var moveType by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Expenses & Cash Drawer", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosChip("Cash Drawer", tab == 0, { tab = 0 })
                PosChip("Expenses (${expenses.size})", tab == 1, { tab = 1 })
            }
            if (tab == 0) {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        if (openSession == null) {
                            var openStr by remember { mutableStateOf("0") }
                            PosCard {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Open Cash Drawer Shift", fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = openStr, onValueChange = { openStr = it }, label = { Text("Opening Cash ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { onOpenSession(Money.parseToCents(openStr)) }, modifier = Modifier.fillMaxWidth()) { Text("Open Shift") }
                                }
                            }
                        } else {
                            val expected = (openSession.openingCashCents + openSession.cashSalesCents + openSession.cashInCents - openSession.cashOutCents - openSession.refundCents).coerceAtLeast(0L)
                            var closeStr by remember(expected) { mutableStateOf(Money.formatInput(expected)) }
                            PosCard {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Open Shift • ${openSession.cashierName}", fontWeight = FontWeight.Bold)
                                        StatusBadge("OPEN", EmeraldPay, EmeraldBg)
                                    }
                                    Text("Opening: ${Money.format(openSession.openingCashCents, cur)} • Sales: ${Money.format(openSession.cashSalesCents, cur)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Cash In: ${Money.format(openSession.cashInCents, cur)} • Out: ${Money.format(openSession.cashOutCents, cur)} • Refunds: ${Money.format(openSession.refundCents, cur)}", style = MaterialTheme.typography.bodySmall)
                                    Text("Expected in Drawer: ${Money.format(expected, cur)}", fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { moveType = "CASH_IN" }, modifier = Modifier.weight(1f)) { Text("+ Cash In") }
                                        OutlinedButton(onClick = { moveType = "CASH_OUT" }, modifier = Modifier.weight(1f)) { Text("- Cash Out") }
                                    }
                                    OutlinedTextField(value = closeStr, onValueChange = { closeStr = it }, label = { Text("Counted Closing Cash ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Button(onClick = { onCloseSession(openSession, Money.parseToCents(closeStr)) }, modifier = Modifier.fillMaxWidth()) { Text("Close & Reconcile Shift") }
                                }
                            }
                        }
                    }
                    items(entries.take(15), key = { it.id }) { e ->
                        val isIn = e.type == "CASH_IN"
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column { Text(e.reason.ifBlank { e.type }, fontWeight = FontWeight.SemiBold); Text("${e.actorName} • ${Money.formatDateTime(e.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle) }
                                Text((if (isIn) "+" else "-") + Money.format(e.amountCents, cur), color = if (isIn) EmeraldPay else RoseDanger, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    items(sessions.filter { it.status == "CLOSED" }.take(15), key = { it.id }) { sh ->
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("${sh.cashierName} • ${Money.formatDateTime(sh.openedAt)}", fontWeight = FontWeight.SemiBold)
                                    Text("Exp ${Money.formatPlain(sh.expectedCashCents ?: 0L)} • Count ${Money.formatPlain(sh.closingCashCents ?: 0L)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                }
                                StatusBadge(
                                    when { sh.varianceCents < 0 -> "Short ${Money.formatPlain(-sh.varianceCents)}"; sh.varianceCents > 0 -> "Excess ${Money.formatPlain(sh.varianceCents)}"; else -> "Balanced" },
                                    if (sh.varianceCents < 0) RoseDanger else if (sh.varianceCents > 0) AmberWarn else EmeraldPay,
                                    if (sh.varianceCents < 0) RoseBg else if (sh.varianceCents > 0) AmberBg else EmeraldBg
                                )
                            }
                        }
                    }
                }
            } else {
                if (expenses.isEmpty()) {
                    EmptyBox(Icons.Default.MoneyOff, "No expenses recorded", "Tap + to log rent, utilities, salaries, or petty cash.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(expenses, key = { it.id }) { exp ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(exp.description.ifBlank { exp.category }, fontWeight = FontWeight.Bold)
                                        Text("${exp.category} • ${Money.formatDateTime(exp.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(Money.format(exp.amountCents, cur), color = RoseDanger, fontWeight = FontWeight.Bold)
                                        IconButton(onClick = { deleteExpTarget = exp }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (tab == 1) {
            FloatingActionButton(onClick = { showExpDialog = true }, containerColor = BrandBlue, contentColor = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                Icon(Icons.Default.Add, "Add Expense")
            }
        }
    }

    if (showExpDialog) {
        val expCats = remember { listOf("SUPPLIES", "RENT", "UTILITIES", "SALARY", "TRANSPORT", "MAINTENANCE", "OTHER").map { PosDropdownOption(it, it) } }
        var cat by remember { mutableStateOf("SUPPLIES") }
        var desc by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("") }
        var deduct by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showExpDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Record Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PosDropdownField(
                        label = "Category",
                        selectedLabel = cat,
                        options = expCats,
                        onSelect = { cat = it.value },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = deduct, onCheckedChange = { deduct = it }); Text("Deduct from open cash drawer") }
                }
            },
            confirmButton = { Button(enabled = Money.parseToCents(amt) > 0L, onClick = { onAddExpense(cat, desc, Money.parseToCents(amt), deduct); showExpDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showExpDialog = false }) { Text("Cancel") } }
        )
    }

    deleteExpTarget?.let { exp ->
        AlertDialog(
            onDismissRequest = { deleteExpTarget = null },
            title = { Text("Delete Expense?") },
            text = { Text("Remove '${exp.description.ifBlank { exp.category }}' (${Money.format(exp.amountCents, cur)})?") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White), onClick = { onDeleteExpense(exp.id); deleteExpTarget = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteExpTarget = null }) { Text("Cancel") } }
        )
    }

    moveType?.let { t ->
        var amt by remember { mutableStateOf("") }
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { moveType = null }, title = { Text(if (t == "CASH_IN") "Cash In" else "Cash Out") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = { Button(enabled = Money.parseToCents(amt) > 0L, onClick = { onCashMove(t, Money.parseToCents(amt), reason); moveType = null }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { moveType = null }) { Text("Cancel") } }
        )
    }
}
