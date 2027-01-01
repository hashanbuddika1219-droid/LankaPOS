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
    var statusFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Today, 2=Paid, 3=Credit, 4=Returned/Cancelled
    var targetSale by remember { mutableStateOf<SaleEntity?>(null) }
    var previewSale by remember { mutableStateOf<SaleEntity?>(null) }
    var cancelTarget by remember { mutableStateOf<SaleEntity?>(null) }

    val itemsBySaleId = remember(allItems) { allItems.groupBy { it.saleId } }
    val todayStartMs = remember {
        java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    val filtered = remember(sales, itemsBySaleId, search, statusFilter, todayStartMs) {
        val q = search.trim()
        sales.filter { s ->
            val sItems = itemsBySaleId[s.id].orEmpty()
            val qOk = q.isEmpty() ||
                s.invoiceNumber.contains(q, true) ||
                s.customerName.contains(q, true) ||
                s.paymentMethod.contains(q, true) ||
                sItems.any { it.name.contains(q, true) }
            val fOk = when (statusFilter) {
                1 -> s.createdAt >= todayStartMs
                2 -> s.status == "COMPLETED"
                3 -> s.status == "CREDIT" || s.status == "PARTIAL" || s.creditAmountCents > 0L
                4 -> s.status == "RETURNED" || s.status == "PARTIAL_RETURN" || s.status == "CANCELLED"
                else -> true
            }
            qOk && fOk
        }
    }

    val activeSalesTotal = remember(filtered) {
        filtered.filter { it.status != "CANCELLED" && it.status != "RETURNED" }
            .sumOf { (it.grandTotalCents - it.returnedTotalCents).coerceAtLeast(0L) }
    }
    val activeCreditTotal = remember(filtered) {
        filtered.filter { it.status != "CANCELLED" && it.status != "RETURNED" }
            .sumOf { it.creditAmountCents.coerceAtLeast(0L) }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Bills, Returns & Exchanges", onBack)
        OutlinedTextField(
            value = search, onValueChange = { search = it },
            placeholder = { Text("Search invoice #, customer or item name") },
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
            listOf("All (${sales.size})", "Today", "Paid", "Credit", "Returned / Cancelled").forEachIndexed { idx, lbl ->
                item { PosChip(lbl, statusFilter == idx, { statusFilter = idx }) }
            }
        }
        if (filtered.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PosCard(modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("Bills (${filtered.size})", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        Text(Money.format(activeSalesTotal, cur), fontWeight = FontWeight.ExtraBold, color = BrandBlue, maxLines = 1)
                    }
                }
                PosCard(modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("Credit Due", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        Text(
                            Money.format(activeCreditTotal, cur),
                            fontWeight = FontWeight.ExtraBold,
                            color = if (activeCreditTotal > 0L) AmberWarn else EmeraldPay,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        if (filtered.isEmpty()) {
            EmptyBox(Icons.AutoMirrored.Filled.ReceiptLong, "No matching invoices", "Completed sales appear here for preview, reprint, share, return, or exchange.")
        } else {
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { sale ->
                    val items = itemsBySaleId[sale.id].orEmpty()
                    val itemPreview = remember(items) {
                        if (items.isEmpty()) ""
                        else {
                            val head = items.take(3).joinToString(", ") { "${it.name} ×${Money.formatQty(it.qty)}" }
                            val more = if (items.size > 3) " +${items.size - 3} more" else ""
                            "${items.size} items • $head$more"
                        }
                    }
                    PosCard(onClick = { previewSale = sale }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(sale.invoiceNumber, fontWeight = FontWeight.Bold)
                                StatusBadge(
                                    sale.status,
                                    when (sale.status) { "RETURNED", "CANCELLED" -> RoseDanger; "PARTIAL_RETURN", "CREDIT", "PARTIAL" -> AmberWarn; else -> EmeraldPay },
                                    when (sale.status) { "RETURNED", "CANCELLED" -> RoseBg; "PARTIAL_RETURN", "CREDIT", "PARTIAL" -> AmberBg; else -> EmeraldBg }
                                )
                            }
                            Text("${sale.customerName.ifBlank { "Walk-in" }} • ${Money.formatDateTime(sale.createdAt, shop.timeZone)} • ${sale.paymentMethod}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            if (itemPreview.isNotBlank()) {
                                Text(
                                    itemPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkMuted,
                                    maxLines = 2
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(Money.format(sale.grandTotalCents, cur), color = BrandBlue, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                                if (sale.creditAmountCents > 0L && sale.status != "CANCELLED" && sale.status != "RETURNED") {
                                    Text("Credit: ${Money.format(sale.creditAmountCents, cur)}", style = MaterialTheme.typography.labelSmall, color = AmberWarn, fontWeight = FontWeight.Bold)
                                } else if (sale.returnedTotalCents > 0L) {
                                    Text("Returned: ${Money.format(sale.returnedTotalCents, cur)}", style = MaterialTheme.typography.labelSmall, color = RoseDanger, fontWeight = FontWeight.Bold)
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                item { TextButton(onClick = { previewSale = sale }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Items & Bill") } }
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
        val items = itemsBySaleId[sale.id].orEmpty()
        AlertDialog(
            onDismissRequest = { previewSale = null },
            title = { Text("${sale.invoiceNumber} — Bill & Items") },
            text = {
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    ReceiptPreviewCard(shop = shop, sale = sale, items = items)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items)
                            .onFailure { onNotify("PDF failed") }
                    }) { Text("PDF") }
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
                }
            },
            dismissButton = { TextButton(onClick = { previewSale = null }) { Text("Close") } }
        )
    }

    targetSale?.let { sale ->
        val items = allItems.filter { it.saleId == sale.id }
        var qtys by remember(sale.id, items.size) {
            val returnable = items.filter { (it.qty - it.returnedQty) > 0.0001 }
            val initial = if (returnable.size == 1) {
                val only = returnable.first()
                mapOf(only.id to (only.qty - only.returnedQty).coerceAtLeast(0.0))
            } else {
                emptyMap()
            }
            mutableStateOf(initial)
        }
        var reason by remember { mutableStateOf("Customer return") }
        AlertDialog(
            onDismissRequest = { targetSale = null },
            title = { Text("Return / Exchange ${sale.invoiceNumber}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (items.size > 1) {
                        val allSelected = items.all { item ->
                            val rem = (item.qty - item.returnedQty).coerceAtLeast(0.0)
                            rem <= 0.0001 || (qtys[item.id] ?: 0.0) >= rem - 0.0001
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Select items (stock auto-restores)", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            TextButton(
                                onClick = {
                                    qtys = if (allSelected) {
                                        emptyMap()
                                    } else {
                                        items.mapNotNull { item ->
                                            val rem = (item.qty - item.returnedQty).coerceAtLeast(0.0)
                                            if (rem > 0.0001) item.id to rem else null
                                        }.toMap()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                            ) { Text(if (allSelected) "Clear All" else "Select All") }
                        }
                    }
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
                        Text("Cancel / Delete Bill & Restore Stock", color = RoseDanger)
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
            title = { Text("Cancel / Delete ${sale.invoiceNumber}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This cancels/deletes the bill from active sales, automatically adds all item quantities back to inventory stock, and updates any credit balance or open cash drawer.")
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = RoseDanger), onClick = {
                    onCancelSale(sale, reason.ifBlank { "Cancelled" })
                    cancelTarget = null
                }) { Text("Cancel & Restore Stock") }
            },
            dismissButton = { TextButton(onClick = { cancelTarget = null }) { Text("Keep Bill") } }
        )
    }
}
