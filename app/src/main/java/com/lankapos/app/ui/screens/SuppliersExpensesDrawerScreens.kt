package com.lankapos.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
    onCreatePurchase: (SupplierEntity, List<Pair<ProductEntity, Pair<Double, Long>>>, Long, Boolean, String) -> Unit,
    onReceivePo: (PurchaseEntity) -> Unit
) {
    val context = LocalContext.current
    val cur = shop.currency
    var tab by remember { mutableIntStateOf(0) }
    var editingSup by remember { mutableStateOf<SupplierEntity?>(null) }
    var showSupDialog by remember { mutableStateOf(false) }
    var payingSup by remember { mutableStateOf<SupplierEntity?>(null) }
    var deleteSupTarget by remember { mutableStateOf<SupplierEntity?>(null) }
    var showAddPo by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Suppliers & Purchases", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosChip("Suppliers (${suppliers.size})", tab == 0, { tab = 0 })
                PosChip("Purchases (${purchases.size})", tab == 1, { tab = 1 })
            }
            if (tab == 0) {
                if (suppliers.isEmpty()) EmptyBox(Icons.Default.LocalShipping, "No suppliers yet", "Add suppliers to create POs and receive stock.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suppliers, key = { it.id }) { s ->
                        PosCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(s.name, fontWeight = FontWeight.Bold)
                                        Text(listOf(s.phone, s.address).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "No phone" }, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                    }
                                    StatusBadge("Due ${Money.format(s.outstandingCents, cur)}", if (s.outstandingCents > 0) AmberWarn else EmeraldPay, if (s.outstandingCents > 0) AmberBg else EmeraldBg)
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { payingSup = s }) { Text("Pay Due") }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (s.phone.isNotBlank()) {
                                            IconButton(onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${s.phone.trim()}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                            }) { Icon(Icons.Default.Call, "Call", tint = EmeraldPay) }
                                        }
                                        IconButton(onClick = { editingSup = s; showSupDialog = true }) { Icon(Icons.Default.Edit, "Edit") }
                                        IconButton(onClick = { deleteSupTarget = s }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (purchases.isEmpty()) EmptyBox(Icons.Default.ShoppingCart, "No purchases yet", "Tap + to create a Purchase Order or receive stock.")
                else LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(purchases, key = { it.id }) { po ->
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${po.purchaseNumber} • ${po.supplierName}", fontWeight = FontWeight.Bold)
                                    Text("${Money.format(po.totalCents, cur)} • ${Money.formatDate(po.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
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
        ) { Icon(Icons.Default.Add, "Add") }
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
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") })
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    onSaveSupplier((editingSup ?: SupplierEntity("", shop.id, name.trim())).copy(name = name.trim(), phone = phone.trim(), address = addr.trim()))
                    showSupDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSupDialog = false }) { Text("Cancel") } }
        )
    }

    payingSup?.let { s ->
        var amt by remember { mutableStateOf(Money.formatInput(s.outstandingCents)) }
        var method by remember { mutableStateOf("CASH") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { payingSup = null },
            title = { Text("Pay ${s.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Outstanding: ${Money.format(s.outstandingCents, cur)}", color = AmberWarn, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CASH", "BANK", "CARD").forEach { m -> PosChip(m, method == m, { method = m }) }
                    }
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = Money.parseToCents(amt) > 0L, onClick = {
                    onPaySupplier(s, Money.parseToCents(amt), method, note)
                    payingSup = null
                }) { Text("Record Payment") }
            },
            dismissButton = { TextButton(onClick = { payingSup = null }) { Text("Cancel") } }
        )
    }

    deleteSupTarget?.let { s ->
        AlertDialog(
            onDismissRequest = { deleteSupTarget = null },
            title = { Text("Delete ${s.name}?") },
            text = { Text("Past purchase history remains intact.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger), onClick = {
                    onDeleteSupplier(s.id); deleteSupTarget = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteSupTarget = null }) { Text("Cancel") } }
        )
    }

    if (showAddPo) {
        var sup by remember { mutableStateOf(suppliers.firstOrNull()) }
        var prod by remember { mutableStateOf(products.firstOrNull()) }
        var qtyStr by remember { mutableStateOf("10") }
        var costStr by remember { mutableStateOf(prod?.let { Money.formatInput(it.purchasePriceCents) }.orEmpty()) }
        var receiveNow by remember { mutableStateOf(true) }
        val supOpts = remember(suppliers) { suppliers.map { PosDropdownOption(it.id, it.name, it.phone) } }
        val prodOpts = remember(products, cur) { products.map { PosDropdownOption(it.id, it.name, "${Money.formatQty(it.stockQty)} ${it.unit} • Cost ${Money.format(it.purchasePriceCents, cur)}") } }
        AlertDialog(
            onDismissRequest = { showAddPo = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("New Purchase / PO") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (suppliers.isEmpty() || products.isEmpty()) Text("Add at least 1 supplier and 1 product first.", color = RoseDanger)
                    else {
                        PosDropdownField(
                            label = "Supplier*",
                            selectedLabel = sup?.name.orEmpty(),
                            options = supOpts,
                            onSelect = { opt -> sup = suppliers.firstOrNull { it.id == opt.value } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        PosDropdownField(
                            label = "Product*",
                            selectedLabel = prod?.name.orEmpty(),
                            options = prodOpts,
                            onSelect = { opt ->
                                val picked = products.firstOrNull { it.id == opt.value }
                                prod = picked
                                if (picked != null) costStr = Money.formatInput(picked.purchasePriceCents)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(value = qtyStr, onValueChange = { qtyStr = it }, label = { Text("Qty (${prod?.unit ?: "pcs"})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = costStr, onValueChange = { costStr = it }, label = { Text("Unit Cost / 1 ${prod?.unit ?: "pcs"} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = receiveNow, onCheckedChange = { receiveNow = it }); Text("Receive stock immediately") }
                    }
                }
            },
            confirmButton = {
                Button(enabled = sup != null && prod != null && (qtyStr.toDoubleOrNull() ?: 0.0) > 0.0, onClick = {
                    val s = sup!!; val p = prod!!
                    val q = qtyStr.toDoubleOrNull() ?: 1.0
                    val c = Money.parseToCents(costStr)
                    onCreatePurchase(s, listOf(p to (q to c)), if (receiveNow) Money.multiplyQtyCents(q, c) else 0L, receiveNow, "")
                    showAddPo = false
                }) { Text(if (receiveNow) "Receive Stock" else "Create PO") }
            },
            dismissButton = { TextButton(onClick = { showAddPo = false }) { Text("Cancel") } }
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
