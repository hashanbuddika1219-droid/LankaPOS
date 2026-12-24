package com.lankapos.app.ui.screens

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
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
    onCreatePurchase: (SupplierEntity, List<Pair<ProductEntity, Pair<Double, Long>>>, Long, Boolean, String) -> Unit,
    onReceivePo: (PurchaseEntity) -> Unit
) {
    val cur = shop.currency
    var tab by remember { mutableIntStateOf(0) }
    var showAddSup by remember { mutableStateOf(false) }
    var showAddPo by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Suppliers & Purchases", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Suppliers (${suppliers.size})") })
                FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Purchases (${purchases.size})") })
            }
            if (tab == 0) {
                if (suppliers.isEmpty()) EmptyBox(Icons.Default.LocalShipping, "No suppliers yet", "Add suppliers to create POs and receive stock.")
                else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suppliers, key = { it.id }) { s ->
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(s.name, fontWeight = FontWeight.Bold)
                                    Text(s.phone.ifBlank { s.address }, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                }
                                StatusBadge("Due ${Money.format(s.outstandingCents, cur)}", if (s.outstandingCents > 0) AmberWarn else EmeraldPay, if (s.outstandingCents > 0) AmberBg else EmeraldBg)
                            }
                        }
                    }
                }
            } else {
                if (purchases.isEmpty()) EmptyBox(Icons.Default.ShoppingCart, "No purchases yet", "Tap + to create a Purchase Order or receive stock.")
                else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            onClick = { if (tab == 0) showAddSup = true else showAddPo = true },
            containerColor = BrandBlue, contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) { Icon(Icons.Default.Add, "Add") }
    }

    if (showAddSup) {
        var name by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var addr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddSup = false }, title = { Text("Add Supplier") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Supplier Name*") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") })
                }
            },
            confirmButton = { Button(enabled = name.isNotBlank(), onClick = { onSaveSupplier(SupplierEntity("", shop.id, name.trim(), phone.trim(), addr.trim())); showAddSup = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddSup = false }) { Text("Cancel") } }
        )
    }

    if (showAddPo) {
        var sup by remember { mutableStateOf(suppliers.firstOrNull()) }
        var prod by remember { mutableStateOf(products.firstOrNull()) }
        var qtyStr by remember { mutableStateOf("10") }
        var costStr by remember { mutableStateOf(prod?.let { Money.formatInput(it.purchasePriceCents) }.orEmpty()) }
        var receiveNow by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showAddPo = false }, title = { Text("New Purchase / PO") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (suppliers.isEmpty() || products.isEmpty()) Text("Add at least 1 supplier and 1 product first.", color = RoseDanger)
                    else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(suppliers) { s -> FilterChip(selected = sup?.id == s.id, onClick = { sup = s }, label = { Text(s.name) }) }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(products.take(30)) { p -> FilterChip(selected = prod?.id == p.id, onClick = { prod = p; costStr = Money.formatInput(p.purchasePriceCents) }, label = { Text(p.name.take(16)) }) }
                        }
                        OutlinedTextField(value = qtyStr, onValueChange = { qtyStr = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                        OutlinedTextField(value = costStr, onValueChange = { costStr = it }, label = { Text("Unit Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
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
    onBack: () -> Unit,
    onAddExpense: (String, String, Long, Boolean) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onOpenSession: (Long) -> Unit,
    onCashMove: (String, Long, String) -> Unit,
    onCloseSession: (CashDrawerSessionEntity, Long) -> Unit
) {
    val cur = shop.currency
    var tab by remember { mutableIntStateOf(0) }
    var showExpDialog by remember { mutableStateOf(false) }
    var moveType by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader("Expenses & Cash Drawer", onBack)
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Cash Drawer") })
                FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Expenses (${expenses.size})") })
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
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(expenses, key = { it.id }) { exp ->
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(exp.description.ifBlank { exp.category }, fontWeight = FontWeight.Bold)
                                    Text("${exp.category} • ${Money.formatDateTime(exp.createdAt)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(Money.format(exp.amountCents, cur), color = RoseDanger, fontWeight = FontWeight.Bold)
                                    IconButton(onClick = { onDeleteExpense(exp.id) }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = InkSubtle) }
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
        var cat by remember { mutableStateOf("SUPPLIES") }
        var desc by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("") }
        var deduct by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showExpDialog = false }, title = { Text("Record Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("SUPPLIES", "RENT", "UTILITIES", "SALARY", "TRANSPORT", "OTHER").forEach { c ->
                            item { FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
                        }
                    }
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = deduct, onCheckedChange = { deduct = it }); Text("Deduct from open cash drawer") }
                }
            },
            confirmButton = { Button(enabled = Money.parseToCents(amt) > 0L, onClick = { onAddExpense(cat, desc, Money.parseToCents(amt), deduct); showExpDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showExpDialog = false }) { Text("Cancel") } }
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
