package com.lankapos.app.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.*
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val CategoryPalette = listOf(
    Color(0xFF2563EB),
    Color(0xFF059669),
    Color(0xFFD97706),
    Color(0xFF7C3AED),
    Color(0xFFDB2777),
    Color(0xFF0891B2),
    Color(0xFFEA580C),
    Color(0xFF4F46E5)
)

private enum class DateFilterMode { TODAY, YESTERDAY, DAYS_7, THIS_MONTH, ALL, SINGLE_DAY, CUSTOM_RANGE }

private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun endOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999)
}.timeInMillis

@Composable
fun ReportsScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    batches: List<ProductBatchEntity> = emptyList(),
    sales: List<SaleEntity>,
    saleItems: List<SaleItemEntity>,
    expenses: List<ExpenseEntity>,
    customers: List<CustomerEntity>,
    suppliers: List<SupplierEntity>,
    sessions: List<CashDrawerSessionEntity> = emptyList(),
    drawerEntries: List<CashDrawerEntryEntity> = emptyList(),
    staff: List<StaffEntity> = emptyList(),
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val s = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.US) }

    var filterMode by remember { mutableStateOf(DateFilterMode.THIS_MONTH) }
    var singleDayMs by remember { mutableLongStateOf(startOfDay(System.currentTimeMillis())) }
    var rangeFromMs by remember {
        mutableLongStateOf(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis.let { startOfDay(it) })
    }
    var rangeToMs by remember { mutableLongStateOf(endOfDay(System.currentTimeMillis())) }

    // Advanced Filters: Category, Payment Method, Supplier, Staff
    var showFilters by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf("All") }
    var selectedPayment by remember { mutableStateOf("All") }
    var selectedSupplier by remember { mutableStateOf("All") }
    var selectedStaff by remember { mutableStateOf("All") }

    // 6 Comprehensive Business Reports:
    // 0=Sales & Performance, 1=Stock Valuation, 2=Receivables & Payables, 3=Cash Drawer / Z-Report, 4=Tax / VAT, 5=Expense & P&L
    var activeTab by remember { mutableIntStateOf(0) }
    val tabTitles = listOf(
        s.salesPerformance,
        s.stockValuation,
        s.receivablesPayables,
        s.cashDrawerZReport,
        s.taxVatSummary,
        s.expensePnl
    )

    val categoryOptions = remember(products) {
        (listOf("All") + products.map { it.category.ifBlank { "General" } }.distinct().sorted()).map { PosDropdownOption(it, it) }
    }
    val paymentOptions = remember {
        listOf("All", "CASH", "CARD", "BANK", "CREDIT", "SPLIT").map { PosDropdownOption(it, it) }
    }
    val supplierOptions = remember(suppliers, products) {
        val names = (suppliers.map { it.name } + products.map { it.supplierName })
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
        (listOf("All") + names).map { PosDropdownOption(it, it) }
    }
    val staffOptions = remember(staff, sales) {
        val names = (listOf("Owner") + staff.map { it.name } + sales.map { it.cashierName })
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
        (listOf("All") + names).map { PosDropdownOption(it, it) }
    }

    val activeFilterCount = listOf(selectedCategory, selectedPayment, selectedSupplier, selectedStaff).count { it != "All" }

    val (startMs, endMs, periodLabel) = remember(filterMode, singleDayMs, rangeFromMs, rangeToMs) {
        val now = System.currentTimeMillis()
        when (filterMode) {
            DateFilterMode.TODAY -> Triple(startOfDay(now), endOfDay(now), "Today (${dateFmt.format(Date(now))})")
            DateFilterMode.YESTERDAY -> {
                val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
                Triple(startOfDay(y), endOfDay(y), "Yesterday (${dateFmt.format(Date(y))})")
            }
            DateFilterMode.DAYS_7 -> {
                val st = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }.timeInMillis
                Triple(startOfDay(st), endOfDay(now), "Last 7 Days")
            }
            DateFilterMode.THIS_MONTH -> {
                val st = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
                Triple(startOfDay(st), endOfDay(now), "This Month")
            }
            DateFilterMode.ALL -> Triple(0L, Long.MAX_VALUE / 2, "All Time")
            DateFilterMode.SINGLE_DAY -> Triple(startOfDay(singleDayMs), endOfDay(singleDayMs), dateFmt.format(Date(singleDayMs)))
            DateFilterMode.CUSTOM_RANGE -> {
                val lo = minOf(startOfDay(rangeFromMs), startOfDay(rangeToMs))
                val hi = maxOf(endOfDay(rangeFromMs), endOfDay(rangeToMs))
                Triple(lo, hi, "${dateFmt.format(Date(lo))} - ${dateFmt.format(Date(hi))}")
            }
        }
    }

    val filters = remember(selectedCategory, selectedPayment, selectedSupplier, selectedStaff) {
        ReportFilterOptions(selectedCategory, selectedPayment, selectedSupplier, selectedStaff)
    }

    val bundle = remember(periodLabel, startMs, endMs, filters, shop.taxRate, products, batches, sales, saleItems, expenses, customers, suppliers, sessions, drawerEntries) {
        ReportAnalytics.computeComprehensiveReport(
            periodLabel = periodLabel,
            startMillis = startMs,
            endMillis = endMs,
            filters = filters,
            shopTaxRate = shop.taxRate,
            products = products,
            batches = batches,
            sales = sales,
            saleItems = saleItems,
            expenses = expenses,
            customers = customers,
            suppliers = suppliers,
            sessions = sessions,
            drawerEntries = drawerEntries
        )
    }

    fun openDatePicker(initialMs: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initialMs }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply { set(year, month, day) }.timeInMillis
                onPicked(picked)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // Individual Export Dispatchers for whichever of the 6 reports is active
    fun exportActivePdf() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                when (activeTab) {
                    0 -> ReceiptAndReportExporter.exportStructuredReportPdf(
                        context = context,
                        shopName = shop.name,
                        reportTitle = "Item-Wise & Bill-Wise Sales Report",
                        periodLabel = periodLabel,
                        filterSummary = filters.summaryTag(),
                        kpis = listOf(
                            "Net Sales" to Money.format(bundle.categoryReport.netRevenueCents, cur),
                            "Bills" to bundle.categoryReport.billsCount.toString(),
                            "Discounts" to Money.format(bundle.totalDiscountCents, cur),
                            "Returns / Voids" to "${Money.format(bundle.totalReturnedCents, cur)} (${bundle.voidedSales.size})"
                        ),
                        sections = listOf(
                            Triple(
                                "Item-Wise Sales",
                                listOf("Item", "Category", "Qty", "Revenue", "Profit"),
                                bundle.itemSales.take(80).map { r ->
                                    listOf(r.name, r.category, "${Money.formatQty(r.qtySold)} ${r.unit}", Money.formatPlain(r.revenueCents), Money.formatPlain(r.profitCents))
                                }
                            ),
                            Triple(
                                "Cashier / Staff Performance",
                                listOf("Staff", "Bills", "Net Sales", "Discounts", "Avg Bill"),
                                bundle.staffPerformance.map { st ->
                                    listOf(st.staffName, st.billsCount.toString(), Money.formatPlain(st.netSalesCents), Money.formatPlain(st.discountCents), Money.formatPlain(st.avgBillCents))
                                }
                            ),
                            Triple(
                                "Bill-Wise Register",
                                listOf("Invoice", "Staff", "Pay", "Status", "Total"),
                                bundle.allPeriodSales.take(80).map { sl ->
                                    listOf(sl.invoiceNumber, sl.cashierName, sl.paymentMethod, sl.status, Money.formatPlain(sl.grandTotalCents))
                                }
                            )
                        ),
                        fileBaseName = "BILLQIVA-Sales-Report-$periodLabel"
                    )
                    1 -> {
                        val sv = bundle.stockValuation
                        ReceiptAndReportExporter.exportStructuredReportPdf(
                            context = context,
                            shopName = shop.name,
                            reportTitle = "Stock & Inventory Valuation Report",
                            periodLabel = periodLabel,
                            filterSummary = filters.summaryTag(),
                            kpis = listOf(
                                "Cost Value" to Money.format(sv.totalCostValueCents, cur),
                                "Retail Value" to Money.format(sv.totalRetailValueCents, cur),
                                "Low / Out" to "${sv.lowStockItems.size} / ${sv.outOfStockItems.size}",
                                "Expiring / Exp" to "${sv.expiringProducts.size + sv.expiringBatches.size} / ${sv.expiredProducts.size + sv.expiredBatches.size}"
                            ),
                            sections = listOf(
                                Triple(
                                    "Inventory Valuation",
                                    listOf("Item", "Category", "Stock", "Cost Val", "Retail Val"),
                                    sv.filteredProducts.sortedByDescending { Money.multiplyQtyCents(it.stockQty.coerceAtLeast(0.0), it.sellingPriceCents) }.take(120).map { p ->
                                        listOf(
                                            p.name, p.category, "${Money.formatQty(p.stockQty)} ${p.unit}",
                                            Money.formatPlain(Money.multiplyQtyCents(p.stockQty.coerceAtLeast(0.0), p.purchasePriceCents)),
                                            Money.formatPlain(Money.multiplyQtyCents(p.stockQty.coerceAtLeast(0.0), p.sellingPriceCents))
                                        )
                                    }
                                ),
                                Triple(
                                    "Low & Out of Stock Alerts",
                                    listOf("Item", "Stock", "Min Stock", "Supplier", "Status"),
                                    (sv.outOfStockItems + sv.lowStockItems).take(60).map { p ->
                                        listOf(p.name, Money.formatQty(p.stockQty), Money.formatQty(p.minStock), p.supplierName.ifBlank { "-" }, if (p.stockQty <= 0) "OUT" else "LOW")
                                    }
                                )
                            ),
                            fileBaseName = "BILLQIVA-Stock-Valuation-$periodLabel"
                        )
                    }
                    2 -> {
                        val rp = bundle.receivablesPayables
                        ReceiptAndReportExporter.exportStructuredReportPdf(
                            context = context,
                            shopName = shop.name,
                            reportTitle = "Customer Receivables & Supplier Payables",
                            periodLabel = periodLabel,
                            filterSummary = filters.summaryTag(),
                            kpis = listOf(
                                "Receivables" to Money.format(rp.totalCustomerReceivableCents, cur),
                                "Payables" to Money.format(rp.totalSupplierPayableCents, cur),
                                "Net Credit" to Money.format(rp.netPositionCents, cur),
                                "Accounts" to "${rp.debtorCustomers.size} / ${rp.creditorSuppliers.size}"
                            ),
                            sections = listOf(
                                Triple(
                                    "Customer Receivables (Due to Shop)",
                                    listOf("Customer", "Phone", "Total Bought", "Paid", "Due Balance"),
                                    rp.debtorCustomers.map { c ->
                                        listOf(c.name, c.phone, Money.formatPlain(c.totalPurchasesCents), Money.formatPlain(c.totalPaidCents), Money.formatPlain(c.outstandingCents))
                                    }
                                ),
                                Triple(
                                    "Supplier Payables (Shop Owes)",
                                    listOf("Supplier", "Phone", "Purchased", "Paid", "Payable Due"),
                                    rp.creditorSuppliers.map { sp ->
                                        listOf(sp.name, sp.phone, Money.formatPlain(sp.totalPurchasedCents), Money.formatPlain(sp.totalPaidCents), Money.formatPlain(sp.outstandingCents))
                                    }
                                )
                            ),
                            fileBaseName = "BILLQIVA-Receivables-Payables-$periodLabel"
                        )
                    }
                    3 -> {
                        val z = bundle.zReport
                        ReceiptAndReportExporter.exportStructuredReportPdf(
                            context = context,
                            shopName = shop.name,
                            reportTitle = "Cash Drawer / Day-End Z-Report",
                            periodLabel = periodLabel,
                            filterSummary = filters.summaryTag(),
                            kpis = listOf(
                                "Opening" to Money.format(z.totalOpeningCents, cur),
                                "Cash Sales" to Money.format(z.totalCashSalesCents, cur),
                                "Expected Cash" to Money.format(z.totalExpectedCashCents, cur),
                                "Variance" to Money.format(z.totalVarianceCents, cur)
                            ),
                            sections = listOf(
                                Triple(
                                    "Shift / Drawer Sessions",
                                    listOf("Cashier", "Status", "Opening", "Expected", "Variance"),
                                    z.sessions.map { sn ->
                                        val exp = sn.expectedCashCents ?: (sn.openingCashCents + sn.cashSalesCents + sn.cashInCents - sn.cashOutCents - sn.refundCents)
                                        listOf(sn.cashierName, sn.status, Money.formatPlain(sn.openingCashCents), Money.formatPlain(exp), Money.formatPlain(sn.varianceCents))
                                    }
                                ),
                                Triple(
                                    "Payment Reconciliation",
                                    listOf("Channel", "Amount ($cur)"),
                                    listOf(
                                        listOf("Cash Sales", Money.formatPlain(z.totalCashSalesCents)),
                                        listOf("Card Sales", Money.formatPlain(z.totalCardSalesCents)),
                                        listOf("Bank / QR Sales", Money.formatPlain(z.totalBankSalesCents)),
                                        listOf("Credit Sales", Money.formatPlain(z.totalCreditSalesCents)),
                                        listOf("Cash In (+)", Money.formatPlain(z.totalCashInCents)),
                                        listOf("Cash Out (-)", Money.formatPlain(z.totalCashOutCents)),
                                        listOf("Refunds (-)", Money.formatPlain(z.totalRefundCents))
                                    )
                                )
                            ),
                            fileBaseName = "BILLQIVA-Z-Report-$periodLabel"
                        )
                    }
                    4 -> {
                        val tx = bundle.taxSummary
                        ReceiptAndReportExporter.exportStructuredReportPdf(
                            context = context,
                            shopName = shop.name,
                            reportTitle = "Tax / VAT Summary Report",
                            periodLabel = periodLabel,
                            filterSummary = filters.summaryTag(),
                            kpis = listOf(
                                "Taxable Sales" to Money.format(tx.taxableSalesExTaxCents, cur),
                                "Tax / VAT" to Money.format(tx.totalTaxCollectedCents, cur),
                                "Gross Incl Tax" to Money.format(tx.grossSalesInclTaxCents, cur),
                                "Effective Rate" to String.format(Locale.US, "%.2f%%", tx.effectiveTaxPercent)
                            ),
                            sections = listOf(
                                Triple(
                                    "Taxable Invoices",
                                    listOf("Invoice", "Date", "Ex-Tax", "Tax/VAT", "Gross Total"),
                                    tx.taxedSales.take(120).map { sl ->
                                        val net = (sl.grandTotalCents - sl.returnedTotalCents - sl.taxCents).coerceAtLeast(0L)
                                        listOf(sl.invoiceNumber, Money.formatDate(sl.createdAt), Money.formatPlain(net), Money.formatPlain(sl.taxCents), Money.formatPlain(sl.grandTotalCents))
                                    }
                                )
                            ),
                            fileBaseName = "BILLQIVA-Tax-VAT-$periodLabel"
                        )
                    }
                    else -> {
                        val p = bundle.pnl
                        ReceiptAndReportExporter.exportStructuredReportPdf(
                            context = context,
                            shopName = shop.name,
                            reportTitle = "Expense & Profit / Loss (P&L) Statement",
                            periodLabel = periodLabel,
                            filterSummary = filters.summaryTag(),
                            kpis = listOf(
                                "Net Sales" to Money.format(p.netRevenueExTaxCents, cur),
                                "Gross Profit" to Money.format(p.grossProfitCents, cur),
                                "Expenses" to Money.format(p.totalExpensesCents, cur),
                                "Net Profit" to Money.format(p.netProfitCents, cur)
                            ),
                            sections = listOf(
                                Triple(
                                    "Profit & Loss Summary",
                                    listOf("Line Item", "Amount ($cur)"),
                                    listOf(
                                        listOf("Gross Sales", Money.formatPlain(p.grossSalesCents)),
                                        listOf("Less: Discounts", "-${Money.formatPlain(p.totalDiscountCents)}"),
                                        listOf("Less: Returns / Refunds", "-${Money.formatPlain(p.totalReturnedCents)}"),
                                        listOf("Net Sales Revenue (Ex-Tax)", Money.formatPlain(p.netRevenueExTaxCents)),
                                        listOf("Less: Cost of Goods Sold (COGS)", "-${Money.formatPlain(p.cogsCents)}"),
                                        listOf("Gross Profit (${String.format(Locale.US, "%.1f%%", p.grossMarginPercent)})", Money.formatPlain(p.grossProfitCents)),
                                        listOf("Less: Operating Expenses", "-${Money.formatPlain(p.totalExpensesCents)}"),
                                        listOf("NET PROFIT (${String.format(Locale.US, "%.1f%%", p.netMarginPercent)})", Money.formatPlain(p.netProfitCents))
                                    )
                                ),
                                Triple(
                                    "Expenses by Category",
                                    listOf("Category", "Entries", "Amount ($cur)", "Share %"),
                                    p.expenseByCategory.map { e ->
                                        listOf(e.category, e.count.toString(), Money.formatPlain(e.totalCents), String.format(Locale.US, "%.1f%%", e.sharePercent))
                                    }
                                )
                            ),
                            fileBaseName = "BILLQIVA-PnL-Expenses-$periodLabel"
                        )
                    }
                }
            }
            res.onFailure { onNotify(it.localizedMessage ?: "PDF export failed") }
        }
    }

    fun exportActiveExcel() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                when (activeTab) {
                    0 -> ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                        context = context,
                        fileBaseName = "BILLQIVA-Sales-Report-$periodLabel",
                        sheets = listOf(
                            XlsxSheet(
                                name = "Item Sales",
                                headers = listOf("Item", "Category", "Unit", "Qty Sold", "Revenue ($cur)", "Cost ($cur)", "Profit ($cur)", "Discounts ($cur)"),
                                rows = bundle.itemSales.map { r ->
                                    listOf(r.name, r.category, r.unit, Money.formatQty(r.qtySold), Money.formatPlain(r.revenueCents), Money.formatPlain(r.costCents), Money.formatPlain(r.profitCents), Money.formatPlain(r.discountCents))
                                },
                                numericColumns = setOf(3, 4, 5, 6, 7)
                            ),
                            XlsxSheet(
                                name = "Bill Register",
                                headers = listOf("Invoice", "Date", "Customer", "Cashier", "Status", "Payment", "Discounts", "Returned", "Total ($cur)"),
                                rows = bundle.allPeriodSales.map { sl ->
                                    listOf(sl.invoiceNumber, Money.formatDateTime(sl.createdAt, shop.timeZone), sl.customerName.ifBlank { "Walk-in" }, sl.cashierName, sl.status, sl.paymentMethod, Money.formatPlain(sl.itemDiscountCents + sl.billDiscountCents), Money.formatPlain(sl.returnedTotalCents), Money.formatPlain(sl.grandTotalCents))
                                },
                                numericColumns = setOf(6, 7, 8)
                            ),
                            XlsxSheet(
                                name = "Staff Performance",
                                headers = listOf("Staff / Cashier", "Bills", "Net Sales ($cur)", "Discounts ($cur)", "Returned ($cur)", "Voids", "Avg Bill ($cur)"),
                                rows = bundle.staffPerformance.map { st ->
                                    listOf(st.staffName, st.billsCount.toString(), Money.formatPlain(st.netSalesCents), Money.formatPlain(st.discountCents), Money.formatPlain(st.returnedCents), st.voidedCount.toString(), Money.formatPlain(st.avgBillCents))
                                },
                                numericColumns = setOf(1, 2, 3, 4, 5, 6)
                            )
                        )
                    )
                    1 -> {
                        val sv = bundle.stockValuation
                        ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                            context = context,
                            fileBaseName = "BILLQIVA-Stock-Valuation-$periodLabel",
                            sheets = listOf(
                                XlsxSheet(
                                    name = "Stock Valuation",
                                    headers = listOf("Product", "Category", "Supplier", "Stock", "Min Stock", "Unit", "Cost ($cur)", "Sell ($cur)", "Cost Value", "Retail Value"),
                                    rows = sv.filteredProducts.map { p ->
                                        listOf(
                                            p.name, p.category, p.supplierName, Money.formatQty(p.stockQty), Money.formatQty(p.minStock), p.unit,
                                            Money.formatPlain(p.purchasePriceCents), Money.formatPlain(p.sellingPriceCents),
                                            Money.formatPlain(Money.multiplyQtyCents(p.stockQty.coerceAtLeast(0.0), p.purchasePriceCents)),
                                            Money.formatPlain(Money.multiplyQtyCents(p.stockQty.coerceAtLeast(0.0), p.sellingPriceCents))
                                        )
                                    },
                                    numericColumns = setOf(3, 4, 6, 7, 8, 9),
                                    footerRow = listOf("TOTAL (${sv.totalItems})", "", "", Money.formatQty(sv.totalUnits), "", "", "", "", Money.formatPlain(sv.totalCostValueCents), Money.formatPlain(sv.totalRetailValueCents))
                                ),
                                XlsxSheet(
                                    name = "Low & Expiring",
                                    headers = listOf("Alert Type", "Item", "Qty", "Threshold / Expiry"),
                                    rows = sv.outOfStockItems.map { listOf("OUT OF STOCK", it.name, Money.formatQty(it.stockQty), "Min ${Money.formatQty(it.minStock)}") } +
                                        sv.lowStockItems.map { listOf("LOW STOCK", it.name, Money.formatQty(it.stockQty), "Min ${Money.formatQty(it.minStock)}") } +
                                        sv.expiredProducts.map { listOf("EXPIRED", it.name, Money.formatQty(it.stockQty), it.expiryDateMillis?.let { ms -> Money.formatDate(ms) }.orEmpty()) } +
                                        sv.expiringProducts.map { listOf("EXPIRING SOON", it.name, Money.formatQty(it.stockQty), it.expiryDateMillis?.let { ms -> Money.formatDate(ms) }.orEmpty()) }
                                )
                            )
                        )
                    }
                    2 -> {
                        val rp = bundle.receivablesPayables
                        ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                            context = context,
                            fileBaseName = "BILLQIVA-Receivables-Payables-$periodLabel",
                            sheets = listOf(
                                XlsxSheet(
                                    name = "Customer Receivables",
                                    headers = listOf("Customer", "Phone", "Total Purchases ($cur)", "Paid ($cur)", "Outstanding Due ($cur)"),
                                    rows = rp.debtorCustomers.map { c ->
                                        listOf(c.name, c.phone, Money.formatPlain(c.totalPurchasesCents), Money.formatPlain(c.totalPaidCents), Money.formatPlain(c.outstandingCents))
                                    },
                                    numericColumns = setOf(2, 3, 4),
                                    footerRow = listOf("TOTAL RECEIVABLES", "", "", "", Money.formatPlain(rp.totalCustomerReceivableCents))
                                ),
                                XlsxSheet(
                                    name = "Supplier Payables",
                                    headers = listOf("Supplier", "Phone", "Total Purchased ($cur)", "Paid ($cur)", "Outstanding Payable ($cur)"),
                                    rows = rp.creditorSuppliers.map { sp ->
                                        listOf(sp.name, sp.phone, Money.formatPlain(sp.totalPurchasedCents), Money.formatPlain(sp.totalPaidCents), Money.formatPlain(sp.outstandingCents))
                                    },
                                    numericColumns = setOf(2, 3, 4),
                                    footerRow = listOf("TOTAL PAYABLES", "", "", "", Money.formatPlain(rp.totalSupplierPayableCents))
                                )
                            )
                        )
                    }
                    3 -> {
                        val z = bundle.zReport
                        ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                            context = context,
                            fileBaseName = "BILLQIVA-Z-Report-$periodLabel",
                            sheets = listOf(
                                XlsxSheet(
                                    name = "Drawer Sessions",
                                    headers = listOf("Opened", "Cashier", "Status", "Opening", "Cash Sales", "Cash In", "Cash Out", "Refunds", "Expected", "Counted", "Variance"),
                                    rows = z.sessions.map { sn ->
                                        val exp = sn.expectedCashCents ?: (sn.openingCashCents + sn.cashSalesCents + sn.cashInCents - sn.cashOutCents - sn.refundCents)
                                        listOf(Money.formatDateTime(sn.openedAt, shop.timeZone), sn.cashierName, sn.status, Money.formatPlain(sn.openingCashCents), Money.formatPlain(sn.cashSalesCents), Money.formatPlain(sn.cashInCents), Money.formatPlain(sn.cashOutCents), Money.formatPlain(sn.refundCents), Money.formatPlain(exp), Money.formatPlain(sn.closingCashCents ?: 0L), Money.formatPlain(sn.varianceCents))
                                    },
                                    numericColumns = setOf(3, 4, 5, 6, 7, 8, 9, 10)
                                ),
                                XlsxSheet(
                                    name = "Cash Movements",
                                    headers = listOf("Date", "Type", "Amount ($cur)", "Reason", "Staff"),
                                    rows = z.entries.map { e ->
                                        listOf(Money.formatDateTime(e.createdAt, shop.timeZone), e.type, Money.formatPlain(e.amountCents), e.reason, e.actorName)
                                    },
                                    numericColumns = setOf(2)
                                )
                            )
                        )
                    }
                    4 -> {
                        val tx = bundle.taxSummary
                        ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                            context = context,
                            fileBaseName = "BILLQIVA-Tax-VAT-$periodLabel",
                            sheets = listOf(
                                XlsxSheet(
                                    name = "Tax Summary",
                                    headers = listOf("Metric", "Value"),
                                    rows = listOf(
                                        listOf("Configured Tax Rate", "${tx.taxRatePercent}%"),
                                        listOf("Effective Tax Rate", String.format(Locale.US, "%.2f%%", tx.effectiveTaxPercent)),
                                        listOf("Taxable Sales (Ex-Tax) ($cur)", Money.formatPlain(tx.taxableSalesExTaxCents)),
                                        listOf("Total Tax / VAT Collected ($cur)", Money.formatPlain(tx.totalTaxCollectedCents)),
                                        listOf("Gross Sales (Incl. Tax) ($cur)", Money.formatPlain(tx.grossSalesInclTaxCents))
                                    )
                                ),
                                XlsxSheet(
                                    name = "Taxed Invoices",
                                    headers = listOf("Invoice", "Date", "Customer", "Ex-Tax ($cur)", "Tax / VAT ($cur)", "Grand Total ($cur)"),
                                    rows = tx.taxedSales.map { sl ->
                                        val net = (sl.grandTotalCents - sl.returnedTotalCents - sl.taxCents).coerceAtLeast(0L)
                                        listOf(sl.invoiceNumber, Money.formatDateTime(sl.createdAt, shop.timeZone), sl.customerName.ifBlank { "Walk-in" }, Money.formatPlain(net), Money.formatPlain(sl.taxCents), Money.formatPlain(sl.grandTotalCents))
                                    },
                                    numericColumns = setOf(3, 4, 5)
                                )
                            )
                        )
                    }
                    else -> {
                        val p = bundle.pnl
                        ReceiptAndReportExporter.exportStructuredReportExcelXlsx(
                            context = context,
                            fileBaseName = "BILLQIVA-PnL-Expenses-$periodLabel",
                            sheets = listOf(
                                XlsxSheet(
                                    name = "P&L Statement",
                                    headers = listOf("Line Item", "Amount ($cur)"),
                                    rows = listOf(
                                        listOf("Gross Sales", Money.formatPlain(p.grossSalesCents)),
                                        listOf("Discounts", Money.formatPlain(p.totalDiscountCents)),
                                        listOf("Returns / Refunds", Money.formatPlain(p.totalReturnedCents)),
                                        listOf("Net Revenue (Ex-Tax)", Money.formatPlain(p.netRevenueExTaxCents)),
                                        listOf("Cost of Goods Sold", Money.formatPlain(p.cogsCents)),
                                        listOf("Gross Profit", Money.formatPlain(p.grossProfitCents)),
                                        listOf("Operating Expenses", Money.formatPlain(p.totalExpensesCents)),
                                        listOf("Net Profit", Money.formatPlain(p.netProfitCents))
                                    ),
                                    numericColumns = setOf(1)
                                ),
                                XlsxSheet(
                                    name = "Expense Breakdown",
                                    headers = listOf("Date", "Category", "Description", "Amount ($cur)", "Staff"),
                                    rows = p.filteredExpenses.map { e ->
                                        listOf(Money.formatDateTime(e.createdAt, shop.timeZone), e.category, e.description, Money.formatPlain(e.amountCents), e.actorName)
                                    },
                                    numericColumns = setOf(3),
                                    footerRow = listOf("TOTAL", "", "", Money.formatPlain(p.totalExpensesCents), "")
                                )
                            )
                        )
                    }
                }
            }
            res.onFailure { onNotify(it.localizedMessage ?: "Excel export failed") }
        }
    }

    fun shareActiveWhatsApp() {
        val msg = buildString {
            appendLine("*${shop.name} — ${tabTitles[activeTab]}*")
            appendLine("Period: $periodLabel")
            if (activeFilterCount > 0) appendLine("Filters: ${filters.summaryTag()}")
            appendLine("--------------------")
            when (activeTab) {
                0 -> {
                    val cr = bundle.categoryReport
                    appendLine("Net Sales: *${Money.format(cr.netRevenueCents, cur)}* (${cr.billsCount} bills)")
                    appendLine("Gross Profit: ${Money.format(cr.grossProfitCents, cur)} (${String.format(Locale.US, "%.1f%%", cr.marginPercent)})")
                    appendLine("Discounts: ${Money.format(bundle.totalDiscountCents, cur)} | Returns: ${Money.format(bundle.totalReturnedCents, cur)} | Voids: ${bundle.voidedSales.size}")
                    appendLine("Top Items:")
                    bundle.itemSales.take(6).forEachIndexed { idx, it ->
                        appendLine("${idx + 1}. ${it.name} — ${Money.formatQty(it.qtySold)} ${it.unit} (${Money.format(it.revenueCents, cur)})")
                    }
                }
                1 -> {
                    val sv = bundle.stockValuation
                    appendLine("Total Items: ${sv.totalItems} | Units: ${Money.formatQty(sv.totalUnits)}")
                    appendLine("Cost Valuation: *${Money.format(sv.totalCostValueCents, cur)}*")
                    appendLine("Retail Valuation: *${Money.format(sv.totalRetailValueCents, cur)}*")
                    appendLine("Potential Profit: ${Money.format(sv.potentialProfitCents, cur)}")
                    appendLine("Low Stock: ${sv.lowStockItems.size} | Out of Stock: ${sv.outOfStockItems.size}")
                    appendLine("Expiring (30d): ${sv.expiringProducts.size + sv.expiringBatches.size} | Expired: ${sv.expiredProducts.size + sv.expiredBatches.size}")
                }
                2 -> {
                    val rp = bundle.receivablesPayables
                    appendLine("Customer Receivables: *${Money.format(rp.totalCustomerReceivableCents, cur)}* (${rp.debtorCustomers.size})")
                    appendLine("Supplier Payables: *${Money.format(rp.totalSupplierPayableCents, cur)}* (${rp.creditorSuppliers.size})")
                    appendLine("Net Position: ${Money.format(rp.netPositionCents, cur)}")
                }
                3 -> {
                    val z = bundle.zReport
                    appendLine("Sessions: ${z.sessionCount}")
                    appendLine("Opening: ${Money.format(z.totalOpeningCents, cur)}")
                    appendLine("Cash Sales: ${Money.format(z.totalCashSalesCents, cur)} | Card: ${Money.format(z.totalCardSalesCents, cur)} | Bank: ${Money.format(z.totalBankSalesCents, cur)}")
                    appendLine("Cash In: ${Money.format(z.totalCashInCents, cur)} | Cash Out: ${Money.format(z.totalCashOutCents, cur)} | Refunds: ${Money.format(z.totalRefundCents, cur)}")
                    appendLine("*Expected Cash: ${Money.format(z.totalExpectedCashCents, cur)}*")
                    appendLine("Counted: ${Money.format(z.totalCountedCashCents, cur)} | Variance: ${Money.format(z.totalVarianceCents, cur)}")
                }
                4 -> {
                    val tx = bundle.taxSummary
                    appendLine("Taxable Sales (Ex-Tax): ${Money.format(tx.taxableSalesExTaxCents, cur)}")
                    appendLine("*Total Tax / VAT: ${Money.format(tx.totalTaxCollectedCents, cur)}*")
                    appendLine("Gross Incl. Tax: ${Money.format(tx.grossSalesInclTaxCents, cur)}")
                    appendLine("Taxed Invoices: ${tx.taxableBillsCount} / ${tx.totalBillsCount}")
                }
                else -> {
                    val p = bundle.pnl
                    appendLine("Gross Sales: ${Money.format(p.grossSalesCents, cur)}")
                    appendLine("Discounts: -${Money.format(p.totalDiscountCents, cur)} | Returns: -${Money.format(p.totalReturnedCents, cur)}")
                    appendLine("Net Revenue: ${Money.format(p.netRevenueExTaxCents, cur)}")
                    appendLine("COGS: -${Money.format(p.cogsCents, cur)}")
                    appendLine("Gross Profit: ${Money.format(p.grossProfitCents, cur)}")
                    appendLine("Expenses: -${Money.format(p.totalExpensesCents, cur)}")
                    appendLine("*NET PROFIT: ${Money.format(p.netProfitCents, cur)}*")
                }
            }
            appendLine("Powered by BILLQIVA")
        }
        ReceiptAndReportExporter.shareWhatsAppText(context, msg, s.shareWhatsApp)
            .onFailure { onNotify(it.localizedMessage ?: "Share failed") }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader(s.reportsAnalytics, onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. DATE PERIOD + ADVANCED FILTERS CARD
            item {
                PosCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.DateRange, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Text(periodLabel, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(
                                onClick = { showFilters = !showFilters },
                                shape = RoundedCornerShape(999.dp),
                                color = if (activeFilterCount > 0 || showFilters) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, if (activeFilterCount > 0 || showFilters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Default.FilterList, null, tint = if (activeFilterCount > 0 || showFilters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                    Text(
                                        if (activeFilterCount > 0) "${s.filters} ($activeFilterCount)" else s.filters,
                                        color = if (activeFilterCount > 0 || showFilters) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { PosChip(s.today, filterMode == DateFilterMode.TODAY, { filterMode = DateFilterMode.TODAY }) }
                            item { PosChip("Yesterday", filterMode == DateFilterMode.YESTERDAY, { filterMode = DateFilterMode.YESTERDAY }) }
                            item { PosChip(s.last7Days, filterMode == DateFilterMode.DAYS_7, { filterMode = DateFilterMode.DAYS_7 }) }
                            item { PosChip(s.thisMonth, filterMode == DateFilterMode.THIS_MONTH, { filterMode = DateFilterMode.THIS_MONTH }) }
                            item { PosChip(s.all, filterMode == DateFilterMode.ALL, { filterMode = DateFilterMode.ALL }) }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { openDatePicker(singleDayMs) { singleDayMs = startOfDay(it); filterMode = DateFilterMode.SINGLE_DAY } },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (filterMode == DateFilterMode.SINGLE_DAY) dateFmt.format(Date(singleDayMs)) else "Day", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { openDatePicker(rangeFromMs) { rangeFromMs = startOfDay(it); filterMode = DateFilterMode.CUSTOM_RANGE } },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("${s.fromDate}: ${dateFmt.format(Date(rangeFromMs)).take(6)}", fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { openDatePicker(rangeToMs) { rangeToMs = endOfDay(it); filterMode = DateFilterMode.CUSTOM_RANGE } },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("${s.toDate}: ${dateFmt.format(Date(rangeToMs)).take(6)}", fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        if (showFilters) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    PosDropdownField(s.category, selectedCategory, categoryOptions, onSelect = { selectedCategory = it.value })
                                }
                                Box(Modifier.weight(1f)) {
                                    PosDropdownField(s.paymentMethod, selectedPayment, paymentOptions, onSelect = { selectedPayment = it.value })
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    PosDropdownField(s.supplier, selectedSupplier, supplierOptions, onSelect = { selectedSupplier = it.value })
                                }
                                Box(Modifier.weight(1f)) {
                                    PosDropdownField(s.staffFilter, selectedStaff, staffOptions, onSelect = { selectedStaff = it.value })
                                }
                            }
                            if (activeFilterCount > 0) {
                                TextButton(
                                    onClick = {
                                        selectedCategory = "All"
                                        selectedPayment = "All"
                                        selectedSupplier = "All"
                                        selectedStaff = "All"
                                    },
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text(s.clear, color = RoseDanger, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // 2. REPORT SECTION TABS
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tabTitles.size) { idx ->
                        PosChip(tabTitles[idx], activeTab == idx, { activeTab = idx })
                    }
                }
            }

            // 3. INDIVIDUAL EXPORT BAR FOR ACTIVE REPORT (PDF / EXCEL / WHATSAPP)
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(
                        onClick = { exportActivePdf() },
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.exportPdf, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { exportActiveExcel() },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.TableChart, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.exportExcel, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { shareActiveWhatsApp() },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Share, null, tint = EmeraldPay, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.whatsapp, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // 4. ACTIVE REPORT BODY
            when (activeTab) {
                0 -> {
                    val cr = bundle.categoryReport
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Net Sales", Money.format(cr.netRevenueCents, cur), "${cr.billsCount} bills", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                            ReportKpiTile("Discounts", Money.format(bundle.totalDiscountCents, cur), "Returns: ${Money.formatPlain(bundle.totalReturnedCents)}", AmberWarn, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Gross Profit", Money.format(cr.grossProfitCents, cur), "${String.format(Locale.US, "%.1f%%", cr.marginPercent)} margin", EmeraldPay, Modifier.weight(1f))
                            ReportKpiTile("Voided Bills", "${bundle.voidedSales.size}", Money.format(bundle.pnl.voidedAmountCents, cur), RoseDanger, Modifier.weight(1f))
                        }
                    }
                    // Category Breakdown Visual Bars
                    if (cr.categories.isNotEmpty()) {
                        item {
                            PosCard {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Sales by Category", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                    val maxRev = cr.categories.maxOf { it.revenueCents }.coerceAtLeast(1L)
                                    cr.categories.take(8).forEachIndexed { idx, row ->
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${row.category} (${String.format(Locale.US, "%.1f%%", row.sharePercent)})", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                Text(Money.format(row.revenueCents, cur), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                                            }
                                            LinearProgressIndicator(
                                                progress = { (row.revenueCents.toFloat() / maxRev.toFloat()).coerceIn(0.03f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                                                color = CategoryPalette[idx % CategoryPalette.size],
                                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Staff / Cashier Performance
                    if (bundle.staffPerformance.isNotEmpty()) {
                        item {
                            PosCard {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Cashier / Staff Performance", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                    bundle.staffPerformance.forEach { st ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(st.staffName, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                                Text("${st.billsCount} bills • Avg ${Money.format(st.avgBillCents, cur)} • Voids: ${st.voidedCount}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Text(Money.format(st.netSalesCents, cur), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                    // Item-Wise Sales
                    item {
                        Text("Item-Wise Sales (${bundle.itemSales.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                    if (bundle.itemSales.isEmpty()) {
                        item { PosCard { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { Text("No sales in selected period", color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
                    } else {
                        items(bundle.itemSales.take(50), key = { it.productId.ifBlank { it.name } }) { item ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${item.category} • Qty ${Money.formatQty(item.qtySold)} ${item.unit} • Profit ${Money.format(item.profitCents, cur)}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(Money.format(item.revenueCents, cur), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                1 -> {
                    val sv = bundle.stockValuation
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Cost Value", Money.format(sv.totalCostValueCents, cur), "${sv.totalItems} items", BrandBlue, Modifier.weight(1f))
                            ReportKpiTile("Retail Value", Money.format(sv.totalRetailValueCents, cur), "Margin: ${Money.format(sv.potentialProfitCents, cur)}", EmeraldPay, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Low / Out Stock", "${sv.lowStockItems.size} / ${sv.outOfStockItems.size}", "Total units: ${Money.formatQty(sv.totalUnits)}", AmberWarn, Modifier.weight(1f))
                            ReportKpiTile("Expiring / Expired", "${sv.expiringProducts.size + sv.expiringBatches.size} / ${sv.expiredProducts.size + sv.expiredBatches.size}", "Next 30 days", RoseDanger, Modifier.weight(1f))
                        }
                    }
                    if (sv.outOfStockItems.isNotEmpty() || sv.lowStockItems.isNotEmpty()) {
                        item { Text("Low & Out-of-Stock Items", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                        items((sv.outOfStockItems + sv.lowStockItems).take(30), key = { "stk_${it.id}" }) { p ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${p.category} • Min ${Money.formatQty(p.minStock)} ${p.unit}", fontSize = 11.5.sp, color = InkSubtle)
                                    }
                                    StatusBadge(
                                        "${Money.formatQty(p.stockQty)} ${p.unit}",
                                        if (p.stockQty <= 0) RoseDanger else AmberWarn,
                                        if (p.stockQty <= 0) RoseBg else AmberBg
                                    )
                                }
                            }
                        }
                    }
                    if (sv.expiredProducts.isNotEmpty() || sv.expiringProducts.isNotEmpty() || sv.expiredBatches.isNotEmpty() || sv.expiringBatches.isNotEmpty()) {
                        item { Text("Expiring & Expired Stock", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                        items((sv.expiredProducts + sv.expiringProducts).take(25), key = { "exp_${it.id}" }) { p ->
                            val isExp = (p.expiryDateMillis ?: Long.MAX_VALUE) < System.currentTimeMillis()
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, fontWeight = FontWeight.Bold)
                                        Text("Expiry: ${p.expiryDateMillis?.let { Money.formatDate(it) } ?: "-"} • Qty ${Money.formatQty(p.stockQty)}", fontSize = 11.5.sp, color = InkSubtle)
                                    }
                                    StatusBadge(if (isExp) "Expired" else "Expiring", if (isExp) RoseDanger else AmberWarn, if (isExp) RoseBg else AmberBg)
                                }
                            }
                        }
                        items((sv.expiredBatches + sv.expiringBatches).take(25), key = { "bexp_${it.id}" }) { b ->
                            val isExp = (b.expiryDateMillis ?: Long.MAX_VALUE) < System.currentTimeMillis()
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${b.productName} (Batch ${b.batchNumber})", fontWeight = FontWeight.Bold)
                                        Text("Expiry: ${b.expiryDateMillis?.let { Money.formatDate(it) } ?: "-"} • Qty ${Money.formatQty(b.qty)}", fontSize = 11.5.sp, color = InkSubtle)
                                    }
                                    StatusBadge(if (isExp) "Expired" else "Expiring", if (isExp) RoseDanger else AmberWarn, if (isExp) RoseBg else AmberBg)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    val rp = bundle.receivablesPayables
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Receivables", Money.format(rp.totalCustomerReceivableCents, cur), "${rp.debtorCustomers.size} customers", EmeraldPay, Modifier.weight(1f))
                            ReportKpiTile("Payables", Money.format(rp.totalSupplierPayableCents, cur), "${rp.creditorSuppliers.size} suppliers", RoseDanger, Modifier.weight(1f))
                        }
                    }
                    item { Text("Customer Receivables (${rp.debtorCustomers.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                    if (rp.debtorCustomers.isEmpty()) {
                        item { PosCard { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Text("No pending customer credit balances", color = InkSubtle) } } }
                    } else {
                        items(rp.debtorCustomers, key = { "cr_${it.id}" }) { c ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, fontWeight = FontWeight.Bold)
                                        Text("${c.phone.ifBlank { "No phone" }} • Paid ${Money.format(c.totalPaidCents, cur)}", fontSize = 11.5.sp, color = InkSubtle)
                                    }
                                    Text(Money.format(c.outstandingCents, cur), fontWeight = FontWeight.ExtraBold, color = EmeraldPay)
                                }
                            }
                        }
                    }
                    item { Text("Supplier Payables (${rp.creditorSuppliers.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                    if (rp.creditorSuppliers.isEmpty()) {
                        item { PosCard { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Text("No pending supplier payables", color = InkSubtle) } } }
                    } else {
                        items(rp.creditorSuppliers, key = { "sp_${it.id}" }) { sp ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sp.name, fontWeight = FontWeight.Bold)
                                        Text("${sp.phone.ifBlank { "No phone" }} • Paid ${Money.format(sp.totalPaidCents, cur)}", fontSize = 11.5.sp, color = InkSubtle)
                                    }
                                    Text(Money.format(sp.outstandingCents, cur), fontWeight = FontWeight.ExtraBold, color = RoseDanger)
                                }
                            }
                        }
                    }
                }

                3 -> {
                    val z = bundle.zReport
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Expected Cash", Money.format(z.totalExpectedCashCents, cur), "${z.sessionCount} sessions", BrandBlue, Modifier.weight(1f))
                            ReportKpiTile("Variance", Money.format(z.totalVarianceCents, cur), "Counted: ${Money.formatPlain(z.totalCountedCashCents)}", if (z.totalVarianceCents < 0) RoseDanger else EmeraldPay, Modifier.weight(1f))
                        }
                    }
                    item {
                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Z-Report Reconciliation", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                ReportLineRow("Opening Float", Money.format(z.totalOpeningCents, cur))
                                ReportLineRow("Cash Sales", Money.format(z.totalCashSalesCents, cur), EmeraldPay)
                                ReportLineRow("Card Sales", Money.format(z.totalCardSalesCents, cur))
                                ReportLineRow("Bank / LankaQR", Money.format(z.totalBankSalesCents, cur))
                                ReportLineRow("Credit Sales", Money.format(z.totalCreditSalesCents, cur))
                                ReportLineRow("Cash In (+)", Money.format(z.totalCashInCents, cur), EmeraldPay)
                                ReportLineRow("Cash Out (-)", "-${Money.format(z.totalCashOutCents, cur)}", RoseDanger)
                                ReportLineRow("Refunds (-)", "-${Money.format(z.totalRefundCents, cur)}", RoseDanger)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                ReportLineRow("Expected Drawer Cash", Money.format(z.totalExpectedCashCents, cur), MaterialTheme.colorScheme.primary, bold = true)
                            }
                        }
                    }
                    if (z.sessions.isNotEmpty()) {
                        item { Text("Drawer Sessions (${z.sessions.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                        items(z.sessions, key = { it.id }) { sn ->
                            val exp = sn.expectedCashCents ?: (sn.openingCashCents + sn.cashSalesCents + sn.cashInCents - sn.cashOutCents - sn.refundCents)
                            PosCard {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${sn.cashierName} • ${Money.formatDateTime(sn.openedAt, shop.timeZone)}", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        NeutralBadge(sn.status)
                                    }
                                    Text("Open ${Money.format(sn.openingCashCents, cur)} • Expected ${Money.format(exp, cur)} • Variance ${Money.format(sn.varianceCents, cur)}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                4 -> {
                    val tx = bundle.taxSummary
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Tax / VAT Collected", Money.format(tx.totalTaxCollectedCents, cur), "${tx.taxableBillsCount} taxed bills", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                            ReportKpiTile("Taxable Sales", Money.format(tx.taxableSalesExTaxCents, cur), "Eff. ${String.format(Locale.US, "%.2f%%", tx.effectiveTaxPercent)}", EmeraldPay, Modifier.weight(1f))
                        }
                    }
                    item {
                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Tax / VAT Summary", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                ReportLineRow("Shop Tax Rate", "${tx.taxRatePercent}%")
                                ReportLineRow("Taxable Sales (Ex-Tax)", Money.format(tx.taxableSalesExTaxCents, cur))
                                ReportLineRow("Total Tax / VAT", Money.format(tx.totalTaxCollectedCents, cur), MaterialTheme.colorScheme.primary, bold = true)
                                ReportLineRow("Gross Sales (Incl. Tax)", Money.format(tx.grossSalesInclTaxCents, cur))
                            }
                        }
                    }
                    if (tx.taxedSales.isNotEmpty()) {
                        item { Text("Taxed Invoices (${tx.taxedSales.size})", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                        items(tx.taxedSales.take(50), key = { "tx_${it.id}" }) { sl ->
                            PosCard {
                                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sl.invoiceNumber, fontWeight = FontWeight.Bold)
                                        Text("${Money.formatDate(sl.createdAt)} • Total ${Money.format(sl.grandTotalCents, cur)}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(Money.format(sl.taxCents, cur), fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                else -> {
                    val p = bundle.pnl
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReportKpiTile("Net Profit", Money.format(p.netProfitCents, cur), "${String.format(Locale.US, "%.1f%%", p.netMarginPercent)} net margin", if (p.netProfitCents >= 0) EmeraldPay else RoseDanger, Modifier.weight(1f))
                            ReportKpiTile("Expenses", Money.format(p.totalExpensesCents, cur), "${p.filteredExpenses.size} entries", RoseDanger, Modifier.weight(1f))
                        }
                    }
                    item {
                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Profit & Loss (P&L) Statement", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                ReportLineRow("Gross Sales", Money.format(p.grossSalesCents, cur))
                                ReportLineRow("Less: Discounts", "-${Money.format(p.totalDiscountCents, cur)}", AmberWarn)
                                ReportLineRow("Less: Returns / Refunds", "-${Money.format(p.totalReturnedCents, cur)}", RoseDanger)
                                ReportLineRow("Net Revenue (Ex-Tax)", Money.format(p.netRevenueExTaxCents, cur), MaterialTheme.colorScheme.primary, bold = true)
                                ReportLineRow("Less: Cost of Goods (COGS)", "-${Money.format(p.cogsCents, cur)}")
                                ReportLineRow("Gross Profit (${String.format(Locale.US, "%.1f%%", p.grossMarginPercent)})", Money.format(p.grossProfitCents, cur), EmeraldPay, bold = true)
                                ReportLineRow("Less: Operating Expenses", "-${Money.format(p.totalExpensesCents, cur)}", RoseDanger)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                ReportLineRow("NET PROFIT", Money.format(p.netProfitCents, cur), if (p.netProfitCents >= 0) EmeraldPay else RoseDanger, bold = true)
                            }
                        }
                    }
                    if (p.expenseByCategory.isNotEmpty()) {
                        item {
                            PosCard {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Expenses by Category", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                    p.expenseByCategory.forEach { e ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${e.category} (${e.count}) • ${String.format(Locale.US, "%.1f%%", e.sharePercent)}", fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(Money.format(e.totalCents, cur), fontWeight = FontWeight.Bold, color = RoseDanger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportKpiTile(label: String, value: String, sub: String, accent: Color, modifier: Modifier) {
    PosCard(modifier = modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReportLineRow(label: String, value: String, color: Color = Color.Unspecified, bold: Boolean = false) {
    val resolvedValueColor = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Medium,
            color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = resolvedValueColor,
            maxLines = 1
        )
    }
}
