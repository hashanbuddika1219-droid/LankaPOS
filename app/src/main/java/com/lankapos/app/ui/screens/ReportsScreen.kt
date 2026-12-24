package com.lankapos.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import java.util.Calendar

@Composable
fun ReportsScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    sales: List<SaleEntity>,
    expenses: List<ExpenseEntity>,
    customers: List<CustomerEntity>,
    suppliers: List<SupplierEntity>,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val cur = shop.currency
    var period by remember { mutableIntStateOf(2) } // 0=Today, 1=7d, 2=Month, 3=Year, 4=All
    var activeReport by remember { mutableIntStateOf(0) }
    val periods = listOf("Today", "Weekly", "Monthly", "Yearly", "All")
    val reportNames = listOf("P&L Summary", "Best & Slow", "Low / Expiry", "Payments", "Cashier Perf", "Credit / Due", "Returns")

    val cutoff = remember(period) {
        val cal = Calendar.getInstance()
        when (period) {
            0 -> cal.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            1 -> cal.apply { add(Calendar.DAY_OF_YEAR, -7) }.timeInMillis
            2 -> cal.apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
            3 -> cal.apply { set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
            else -> 0L
        }
    }

    val activeSales = remember(sales, cutoff) {
        sales.filter { it.createdAt >= cutoff && it.status != "CANCELLED" && it.status != "RETURNED" }
    }
    val periodExps = remember(expenses, cutoff) { expenses.filter { it.createdAt >= cutoff } }

    val rows: List<Pair<String, String>> = remember(activeReport, activeSales, periodExps, products, customers, suppliers, sales, cur) {
        when (activeReport) {
            0 -> {
                val netRev = activeSales.sumOf { (it.grandTotalCents - it.returnedTotalCents - it.taxCents).coerceAtLeast(0L) }
                val cogs = activeSales.sumOf { it.totalCostCents }
                val gross = netRev - cogs
                val exp = periodExps.sumOf { it.amountCents }
                val net = gross - exp
                listOf(
                    "Bills Count" to activeSales.size.toString(),
                    "Net Revenue (Excl. Tax)" to Money.format(netRev, cur),
                    "Cost of Goods Sold (Real Cost)" to Money.format(cogs, cur),
                    "Gross Profit" to Money.format(gross, cur),
                    "Operating Expenses" to Money.format(exp, cur),
                    "Net Profit (Gross - Exp)" to Money.format(net, cur),
                    "Inventory Cost Valuation" to Money.format(products.sumOf { if (it.stockQty > 0) Money.multiplyQtyCents(it.stockQty, it.purchasePriceCents) else 0L }, cur)
                )
            }
            1 -> buildList {
                add("— Best Selling —" to "")
                products.filter { it.soldCount > 0 }.sortedByDescending { it.soldCount }.take(10).forEach {
                    add(it.name to "${Money.formatQty(it.soldCount)} ${it.unit}")
                }
                add("— Slow Moving (≤2 sold) —" to "")
                products.filter { it.stockQty > 0 && it.soldCount <= 2.0 }.take(10).forEach {
                    add(it.name to "Stock ${Money.formatQty(it.stockQty)}")
                }
            }
            2 -> buildList {
                val now = System.currentTimeMillis()
                add("Out of Stock" to products.count { it.stockQty <= 0 }.toString())
                add("Low Stock" to products.count { it.stockQty > 0 && it.stockQty <= it.minStock }.toString())
                products.filter { it.expiryDateMillis != null && it.expiryDateMillis in 1 until now }.forEach {
                    add("EXPIRED: ${it.name}" to Money.formatDate(it.expiryDateMillis))
                }
                products.filter { it.expiryDateMillis != null && it.expiryDateMillis in now..(now + 30L * 86_400_000L) }.forEach {
                    add("Expiring: ${it.name}" to Money.formatDate(it.expiryDateMillis))
                }
            }
            3 -> listOf(
                "Cash" to Money.format(activeSales.sumOf { (it.cashPaidCents - it.changeAmountCents).coerceAtLeast(0L) }, cur),
                "Card" to Money.format(activeSales.sumOf { it.cardPaidCents }, cur),
                "Bank Transfer" to Money.format(activeSales.sumOf { it.bankPaidCents }, cur),
                "Credit / Unpaid" to Money.format(activeSales.sumOf { it.creditAmountCents }, cur)
            )
            4 -> activeSales.groupBy { it.cashierName }.map { (name, list) ->
                "$name (${list.size} bills)" to Money.format(list.sumOf { it.grandTotalCents - it.returnedTotalCents }, cur)
            }.ifEmpty { listOf("No sales in period" to "—") }
            5 -> buildList {
                add("Total Customer Receivable" to Money.format(customers.sumOf { it.outstandingCents }, cur))
                add("Total Supplier Payable" to Money.format(suppliers.sumOf { it.outstandingCents }, cur))
                customers.filter { it.outstandingCents > 0 }.sortedByDescending { it.outstandingCents }.take(15).forEach {
                    add(it.name to Money.format(it.outstandingCents, cur))
                }
            }
            else -> {
                val rets = sales.filter { it.createdAt >= cutoff && (it.status == "RETURNED" || it.status == "PARTIAL_RETURN" || it.returnedTotalCents > 0) }
                buildList {
                    add("Returned Bills" to rets.size.toString())
                    add("Total Refunded" to Money.format(rets.sumOf { if (it.status == "RETURNED") it.grandTotalCents else it.returnedTotalCents }, cur))
                    rets.take(15).forEach { add("${it.invoiceNumber} (${it.status})" to Money.format(it.returnedTotalCents, cur)) }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Reports & P&L", onBack, actions = {
            IconButton(onClick = {
                ReceiptAndReportExporter.exportPdfReport(context, "${shop.name} — ${reportNames[activeReport]}", "Period: ${periods[period]}", rows)
                    .onFailure { onNotify("PDF export failed") }
            }) { Icon(Icons.Default.PictureAsPdf, "PDF", tint = BrandBlue) }
        })
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(periods.indices.toList()) { i -> FilterChip(selected = period == i, onClick = { period = i }, label = { Text(periods[i]) }) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(reportNames.indices.toList()) { i -> FilterChip(selected = activeReport == i, onClick = { activeReport = i }, label = { Text(reportNames[i]) }) }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows) { (k, v) ->
                PosCard {
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(k, modifier = Modifier.weight(1f), fontWeight = if (k.startsWith("—")) FontWeight.Bold else FontWeight.Normal)
                        Text(v, fontWeight = FontWeight.Bold, color = if (k.contains("Net Profit")) EmeraldPay else BrandBlue)
                    }
                }
            }
        }
    }
}
