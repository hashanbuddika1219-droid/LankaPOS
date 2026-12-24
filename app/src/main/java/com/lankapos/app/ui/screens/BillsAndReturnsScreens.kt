package com.lankapos.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun BillsAndReturnsScreen(
    shop: ShopEntity,
    sales: List<SaleEntity>,
    allItems: List<SaleItemEntity>,
    canRefund: Boolean,
    onBack: () -> Unit,
    onReturnOrExchange: (SaleEntity, Map<String, Double>, String, Boolean) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    var search by remember { mutableStateOf("") }
    var targetSale by remember { mutableStateOf<SaleEntity?>(null) }

    val filtered = remember(sales, search) {
        val q = search.trim()
        sales.filter { q.isEmpty() || it.invoiceNumber.contains(q, true) || it.customerName.contains(q, true) }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Bills, Returns & Exchanges", onBack)
        OutlinedTextField(
            value = search, onValueChange = { search = it },
            placeholder = { Text("Search invoice # or customer...") },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(12.dp)
        )
        if (filtered.isEmpty()) {
            EmptyBox(Icons.Default.ReceiptLong, "No invoices yet", "Completed sales appear here for reprint, return, or exchange.")
        } else {
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { sale ->
                    val items = allItems.filter { it.saleId == sale.id }
                    PosCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(sale.invoiceNumber, fontWeight = FontWeight.Bold)
                                StatusBadge(
                                    sale.status,
                                    when (sale.status) { "RETURNED", "CANCELLED" -> RoseDanger; "PARTIAL_RETURN", "CREDIT", "PARTIAL" -> AmberWarn; else -> EmeraldPay },
                                    when (sale.status) { "RETURNED", "CANCELLED" -> RoseBg; "PARTIAL_RETURN", "CREDIT", "PARTIAL" -> AmberBg; else -> EmeraldBg }
                                )
                            }
                            Text("${sale.customerName.ifBlank { "Walk-in" }} • ${Money.formatDateTime(sale.createdAt, shop.timeZone)} • ${sale.paymentMethod}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(Money.format(sale.grandTotalCents, cur), color = BrandBlue, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                                Row {
                                    TextButton(onClick = {
                                        scope.launch {
                                            ThermalPrinter.printReceipt(context, shop, sale, items)
                                                .onSuccess { onNotify("Reprinted") }
                                                .onFailure { onNotify(it.localizedMessage ?: "Print failed") }
                                        }
                                    }) { Text("Reprint") }
                                    TextButton(onClick = {
                                        ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items)
                                    }) { Text("PDF") }
                                    if (sale.status != "RETURNED" && sale.status != "CANCELLED" && canRefund) {
                                        TextButton(onClick = { targetSale = sale }) { Text("Return", color = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    targetSale?.let { sale ->
        val items = allItems.filter { it.saleId == sale.id }
        var qtys by remember(sale.id) { mutableStateOf<Map<String, Double>>(emptyMap()) }
        var reason by remember { mutableStateOf("Customer return") }
        AlertDialog(
            onDismissRequest = { targetSale = null },
            title = { Text("Return / Exchange ${sale.invoiceNumber}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEach { item ->
                        val rem = (item.qty - item.returnedQty).coerceAtLeast(0.0)
                        val curSel = qtys[item.id] ?: 0.0
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = curSel > 0.0,
                                enabled = rem > 0.001,
                                onCheckedChange = { ck -> qtys = if (ck) qtys + (item.id to rem) else qtys - item.id }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold)
                                Text("Available: ${Money.formatQty(rem)}/${Money.formatQty(item.qty)} ${item.unit}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            }
                        }
                    }
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(enabled = qtys.values.any { it > 0 }, onClick = {
                        onReturnOrExchange(sale, qtys, reason, true)
                        targetSale = null
                    }) { Text("Exchange") }
                    Button(enabled = qtys.values.any { it > 0 }, colors = ButtonDefaults.buttonColors(containerColor = RoseDanger), onClick = {
                        onReturnOrExchange(sale, qtys, reason, false)
                        targetSale = null
                    }) { Text("Refund") }
                }
            },
            dismissButton = { TextButton(onClick = { targetSale = null }) { Text("Cancel") } }
        )
    }
}
