package com.lankapos.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.theme.*

@Composable
fun CustomersScreen(
    shop: ShopEntity,
    businessProfile: com.lankapos.app.core.BusinessTypeProfile = com.lankapos.app.core.BusinessProfileCatalog.DEFAULT_PROFILE,
    customers: List<CustomerEntity>,
    ledger: List<LedgerEntryEntity>,
    sales: List<SaleEntity>,
    onSave: (CustomerEntity) -> Unit,
    onDelete: (String) -> Unit,
    onPayDebt: (CustomerEntity, Long, String, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val terms = businessProfile.terminology
    val partyPlural = if (terms.partyPlural == "Customers") s.navCustomers else terms.partyPlural
    val partySingular = terms.partySingular
    val context = LocalContext.current
    val cur = shop.currency
    var search by remember { mutableStateOf("") }
    var onlyDue by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CustomerEntity?>(null) }
    var paying by remember { mutableStateOf<CustomerEntity?>(null) }
    var viewingLedger by remember { mutableStateOf<CustomerEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<CustomerEntity?>(null) }

    val filtered = remember(customers, search, onlyDue) {
        val q = search.trim()
        customers.filter {
            (!onlyDue || it.outstandingCents > 0L) &&
                (q.isEmpty() || it.name.contains(q, true) || it.phone.contains(q, true))
        }
    }
    val totalDue = remember(customers) { customers.sumOf { it.outstandingCents.coerceAtLeast(0L) } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(partyPlural, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                        StatusBadge("Due: ${Money.format(totalDue, cur)}", if (totalDue > 0) RoseDanger else EmeraldPay, if (totalDue > 0) RoseBg else EmeraldBg)
                    }
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        placeholder = { Text("Search ${partySingular.lowercase()} name or phone") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                        },
                        singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosChip(s.all, !onlyDue, { onlyDue = false })
                        PosChip("Has Credit Due", onlyDue, { onlyDue = true })
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (filtered.isEmpty()) {
                EmptyBox(Icons.Default.People, "No ${partyPlural.lowercase()} yet", "Add ${partyPlural.lowercase()} for credit billing, balances, discounts & statements.")
            } else {
                LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { c ->
                        PosCard(onClick = { viewingLedger = c }) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                                        Text(listOf(c.phone, c.address).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "No phone" }, style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                    }
                                    StatusBadge(Money.format(c.outstandingCents, cur), if (c.outstandingCents > 0) RoseDanger else EmeraldPay, if (c.outstandingCents > 0) RoseBg else EmeraldBg)
                                }
                                Text(
                                    "Total: ${Money.format(c.totalPurchasesCents, cur)} • Limit: ${Money.format(c.creditLimitCents, cur)}" +
                                        if (c.discountPercent > 0) " • Disc ${c.discountPercent}%" else "",
                                    style = MaterialTheme.typography.labelSmall, color = InkMuted
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { paying = c }) { Text("Collect Pay") }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (c.phone.isNotBlank()) {
                                            IconButton(onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone.trim()}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }.onFailure { onNotify("Cannot open dialer") }
                                            }) { Icon(Icons.Default.Call, "Call", tint = EmeraldPay) }
                                        }
                                        TextButton(onClick = { viewingLedger = c }) { Text("Ledger") }
                                        IconButton(onClick = { editing = c; showEditor = true }) { Icon(Icons.Default.Edit, s.edit) }
                                        IconButton(onClick = { deleteTarget = c }) { Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { editing = null; showEditor = true },
            icon = { Icon(Icons.Default.PersonAdd, null) },
            text = { Text("Add $partySingular", fontWeight = FontWeight.Bold) },
            containerColor = BrandBlue,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showEditor) {
        var name by remember { mutableStateOf(editing?.name.orEmpty()) }
        var phone by remember { mutableStateOf(editing?.phone.orEmpty()) }
        var addr by remember { mutableStateOf(editing?.address.orEmpty()) }
        var limitStr by remember { mutableStateOf(editing?.let { Money.formatInput(it.creditLimitCents) }.orEmpty()) }
        var discStr by remember { mutableStateOf(editing?.discountPercent?.takeIf { it > 0 }?.toString().orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editing == null) "Add $partySingular" else "Edit $partySingular") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name*") }, singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
                    OutlinedTextField(value = addr, onValueChange = { addr = it }, label = { Text("Address") })
                    OutlinedTextField(value = limitStr, onValueChange = { limitStr = it }, label = { Text("Credit Limit ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = discStr, onValueChange = { discStr = it }, label = { Text("Customer Discount (%)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val isNew = editing == null
                    onSave(
                        (editing ?: CustomerEntity(id = "", shopId = shop.id, name = name.trim())).copy(
                            name = name.trim(), phone = phone.trim(), address = addr.trim(),
                            creditLimitCents = Money.parseToCents(limitStr),
                            discountPercent = (discStr.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
                        )
                    )
                    if (isNew) {
                        search = ""
                        onlyDue = false
                    }
                    showEditor = false
                }) { Text(s.save) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text(s.cancel) } }
        )
    }

    paying?.let { c ->
        var amt by remember { mutableStateOf(Money.formatInput(c.outstandingCents)) }
        var method by remember { mutableStateOf("CASH") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { paying = null },
            title = { Text("Collect from ${c.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Outstanding: ${Money.format(c.outstandingCents, cur)}", color = RoseDanger, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("CASH", "CARD", "BANK").forEach { m ->
                            PosChip(m, method == m, { method = m })
                        }
                    }
                    OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("Amount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onPayDebt(c, Money.parseToCents(amt), method, note)
                    paying = null
                }) { Text("Record Payment") }
            },
            dismissButton = { TextButton(onClick = { paying = null }) { Text(s.cancel) } }
        )
    }

    viewingLedger?.let { c ->
        val entries = ledger.filter { it.partyType == "CUSTOMER" && it.partyId == c.id }
        val custSales = sales.filter { it.customerId == c.id }.take(15)
        AlertDialog(
            onDismissRequest = { viewingLedger = null },
            title = { Text("${c.name} Statement") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Purchases: ${Money.format(c.totalPurchasesCents, cur)} • Paid: ${Money.format(c.totalPaidCents, cur)}", style = MaterialTheme.typography.labelLarge)
                    Text("Balance Due: ${Money.format(c.outstandingCents, cur)}", color = if (c.outstandingCents > 0) RoseDanger else EmeraldPay, fontWeight = FontWeight.Bold)
                    HorizontalDivider()
                    Text("Recent Invoices", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    if (custSales.isEmpty()) Text("No invoices yet", color = InkSubtle, style = MaterialTheme.typography.bodySmall)
                    custSales.forEach { sl ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${sl.invoiceNumber} (${Money.formatDate(sl.createdAt)})", style = MaterialTheme.typography.bodySmall)
                            Text(Money.format(sl.grandTotalCents, cur), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }
                    HorizontalDivider()
                    Text("Ledger History", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    entries.take(20).forEach { e ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${e.entryType} • ${Money.formatDate(e.createdAt)}", style = MaterialTheme.typography.labelSmall)
                            Text(Money.format(e.amountCents, cur), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        ReceiptAndReportExporter.exportCustomerStatementPdf(context, shop, c, entries)
                            .onFailure { onNotify("Statement PDF failed") }
                    }) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF")
                    }
                    TextButton(onClick = { viewingLedger = null }) { Text(s.close) }
                }
            }
        )
    }

    deleteTarget?.let { c ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${c.name}?") },
            text = {
                Text(
                    if (c.outstandingCents > 0L) {
                        "Warning: This customer still has ${Money.format(c.outstandingCents, cur)} credit balance due. Past sales stay in history."
                    } else {
                        "Remove this customer? Past sales history remains intact."
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = { onDelete(c.id); deleteTarget = null }
                ) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) } }
        )
    }
}
