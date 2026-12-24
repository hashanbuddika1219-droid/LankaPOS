package com.lankapos.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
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
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.ReceiptPreviewCard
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
    onCancelSale: (SaleEntity, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Paid, 2=Credit, 3=Returned/Cancelled
    var targetSale by remember { mutableStateOf<SaleEntity?>(null) }
    var previewSale by remember { mutableStateOf<SaleEntity?>(null) }
    var cancelTarget by remember { mutableStateOf<SaleEntity?>(null) }

    val filtered = remember(sales, search, statusFilter) {
        val q = search.trim()
        sales.filter { s ->
            val qOk = q.isEmpty() || s.invoiceNumber.contains(q, true) || s.customerName.contains(q, true)
            val fOk = when (statusFilter) {
                1 -> s.status == "COMPLETED"
                2 -> s.status == "CREDIT" || s.status == "PARTIAL"
                3 -> s.status == "RETURNED" || s.status == "PARTIAL_RETURN" || s.status == "CANCELLED"
                else -> true
            }
            qOk && fOk
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Bills, Returns & Exchanges", onBack)
        OutlinedTextField(
            value = search, onValueChange = { search = it },
            placeholder = { Text("Search invoice # or customer") },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
            trailingIcon = {
                if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
            },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("All (${sales.size})", "Paid", "Credit", "Returned / Cancelled").forEachIndexed { idx, lbl ->
                item { PosChip(lbl, statusFilter == idx, { statusFilter = idx }) }
            }
        }
        if (filtered.isEmpty()) {
            EmptyBox(Icons.AutoMirrored.Filled.ReceiptLong, "No matching invoices", "Completed sales appear here for preview, reprint, share, return, or exchange.")
        } else {
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { sale ->
                    val items = allItems.filter { it.saleId == sale.id }
                    PosCard(onClick = { previewSale = sale }) {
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
                            Text(Money.format(sale.grandTotalCents, cur), color = BrandBlue, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                item { TextButton(onClick = { previewSale = sale }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Preview") } }
                                item {
                                    TextButton(onClick = {
                                        scope.launch {
                                            ThermalPrinter.printReceipt(context, shop, sale, items)
                                                .onSuccess { onNotify("Reprinted") }
                                                .onFailure { onNotify(it.localizedMessage ?: "Print failed") }
                                        }
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Print") }
                                }
                                item {
                                    TextButton(onClick = {
                                        ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items)
                                            .onFailure { onNotify("PDF failed") }
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("PDF") }
                                }
                                item {
                                    TextButton(onClick = {
                                        ReceiptAndReportExporter.shareReceiptText(context, shop, sale, items)
                                            .onFailure { onNotify("Share failed") }
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Share") }
                                }
                                if (sale.status != "RETURNED" && sale.status != "CANCELLED" && canRefund) {
                                    item { TextButton(onClick = { targetSale = sale }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Return / Cancel", color = RoseDanger) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewSale?.let { sale ->
        val items = allItems.filter { it.saleId == sale.id }
        AlertDialog(
            onDismissRequest = { previewSale = null },
            title = { Text("Receipt Preview") },
            text = {
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    ReceiptPreviewCard(shop = shop, sale = sale, items = items)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        ReceiptAndReportExporter.shareReceiptText(context, shop, sale, items)
                    }) { Text("Share") }
                    Button(onClick = {
                        scope.launch {
                            ThermalPrinter.printReceipt(context, shop, sale, items)
                                .onSuccess { onNotify("Reprinted") }
                                .onFailure { onNotify(it.localizedMessage ?: "Print failed") }
                        }
                    }) { Text("Print") }
                    TextButton(onClick = { previewSale = null }) { Text("Close") }
                }
            }
        )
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
                            if (curSel > 0.0 && rem > 1.0) {
                                IconButton(
                                    onClick = {
                                        val next = (curSel - 1.0).coerceAtLeast(0.0)
                                        qtys = if (next <= 0.0) qtys - item.id else qtys + (item.id to next)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.Default.Remove, null, modifier = Modifier.size(16.dp)) }
                                Text(Money.formatQty(curSel), fontWeight = FontWeight.Bold)
                                IconButton(
                                    onClick = {
                                        val next = (curSel + 1.0).coerceAtMost(rem)
                                        qtys = qtys + (item.id to next)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                    TextButton(onClick = { cancelTarget = sale; targetSale = null }) {
                        Icon(Icons.Default.Cancel, null, tint = RoseDanger, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel Entire Bill & Restore Stock", color = RoseDanger)
                    }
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
            dismissButton = { TextButton(onClick = { targetSale = null }) { Text("Close") } }
        )
    }

    cancelTarget?.let { sale ->
        var reason by remember { mutableStateOf("Cashier bill cancellation") }
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text("Cancel ${sale.invoiceNumber}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This marks the bill CANCELLED, restores all remaining item quantities to stock, and updates any credit balance or open cash drawer.")
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger), onClick = {
                    onCancelSale(sale, reason.ifBlank { "Cancelled" })
                    cancelTarget = null
                }) { Text("Cancel Bill") }
            },
            dismissButton = { TextButton(onClick = { cancelTarget = null }) { Text("Keep Bill") } }
        )
    }
}
