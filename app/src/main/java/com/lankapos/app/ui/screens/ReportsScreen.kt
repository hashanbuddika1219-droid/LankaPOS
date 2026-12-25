package com.lankapos.app.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.CategoryReportData
import com.lankapos.app.core.Money
import com.lankapos.app.core.ReportAnalytics
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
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
    Color(0xFF4F46E5),
    Color(0xFF16A34A),
    Color(0xFFDC2626)
)

private enum class DateFilterMode { TODAY, YESTERDAY, DAYS_7, THIS_MONTH, ALL, SINGLE_DAY, CUSTOM_RANGE }

private fun startOfDay(millis: Long): Long {
    val c = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return c.timeInMillis
}

private fun endOfDay(millis: Long): Long {
    val c = Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }
    return c.timeInMillis
}

@Composable
fun ReportsScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    sales: List<SaleEntity>,
    saleItems: List<SaleItemEntity>,
    expenses: List<ExpenseEntity>,
    customers: List<CustomerEntity>,
    suppliers: List<SupplierEntity>,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val cur = shop.currency
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy", Locale.US) }

    var filterMode by remember { mutableStateOf(DateFilterMode.THIS_MONTH) }
    var singleDayMs by remember { mutableLongStateOf(startOfDay(System.currentTimeMillis())) }
    var rangeFromMs by remember {
        mutableLongStateOf(
            Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis.let { startOfDay(it) }
        )
    }
    var rangeToMs by remember { mutableLongStateOf(endOfDay(System.currentTimeMillis())) }

    // 0=By Category (Visual Chart + Table), 1=P&L & Payments, 2=Best & Slow, 3=Low / Expiry, 4=Credit / Due, 5=Returns
    var activeTab by remember { mutableIntStateOf(0) }
    val tabTitles = listOf("By Category", "P&L & Payments", "Best & Slow", "Low / Expiry", "Credit / Due", "Returns")

    val (startMs, endMs, periodLabel) = remember(filterMode, singleDayMs, rangeFromMs, rangeToMs) {
        val now = System.currentTimeMillis()
        when (filterMode) {
            DateFilterMode.TODAY -> Triple(startOfDay(now), endOfDay(now), "Today (${dateFmt.format(Date(now))})")
            DateFilterMode.YESTERDAY -> {
                val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
                Triple(startOfDay(y), endOfDay(y), "Yesterday (${dateFmt.format(Date(y))})")
            }
            DateFilterMode.DAYS_7 -> {
                val s = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -6) }.timeInMillis
                Triple(startOfDay(s), endOfDay(now), "Last 7 Days (${dateFmt.format(Date(s))} - ${dateFmt.format(Date(now))})")
            }
            DateFilterMode.THIS_MONTH -> {
                val s = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
                Triple(startOfDay(s), endOfDay(now), "This Month (${dateFmt.format(Date(s))} - ${dateFmt.format(Date(now))})")
            }
            DateFilterMode.ALL -> Triple(0L, Long.MAX_VALUE / 2, "All Time")
            DateFilterMode.SINGLE_DAY -> Triple(
                startOfDay(singleDayMs),
                endOfDay(singleDayMs),
                dateFmt.format(Date(singleDayMs))
            )
            DateFilterMode.CUSTOM_RANGE -> {
                val lo = minOf(startOfDay(rangeFromMs), startOfDay(rangeToMs))
                val hi = maxOf(endOfDay(rangeFromMs), endOfDay(rangeToMs))
                Triple(lo, hi, "${dateFmt.format(Date(lo))} - ${dateFmt.format(Date(hi))}")
            }
        }
    }

    val report: CategoryReportData = remember(periodLabel, startMs, endMs, sales, saleItems, products, expenses) {
        ReportAnalytics.computeCategoryReport(
            periodLabel = periodLabel,
            startMillis = startMs,
            endMillis = endMs,
            sales = sales,
            saleItems = saleItems,
            products = products,
            expenses = expenses
        )
    }

    fun openDatePicker(initialMs: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initialMs }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                }.timeInMillis
                onPicked(picked)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Reports & Analytics", onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. DATE FILTER CARD (Quick Presets + Single Day Picker + Date Range Picker)
            item {
                PosCard {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.DateRange, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Text("Report Period", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                            }
                            Surface(color = BrandBlueSoft, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    text = periodLabel,
                                    color = BrandBlueDark,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Quick presets
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { PosChip("Today", filterMode == DateFilterMode.TODAY, { filterMode = DateFilterMode.TODAY }) }
                            item { PosChip("Yesterday", filterMode == DateFilterMode.YESTERDAY, { filterMode = DateFilterMode.YESTERDAY }) }
                            item { PosChip("7 Days", filterMode == DateFilterMode.DAYS_7, { filterMode = DateFilterMode.DAYS_7 }) }
                            item { PosChip("This Month", filterMode == DateFilterMode.THIS_MONTH, { filterMode = DateFilterMode.THIS_MONTH }) }
                            item { PosChip("All Time", filterMode == DateFilterMode.ALL, { filterMode = DateFilterMode.ALL }) }
                        }

                        // Single Day + Date Range buttons
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    openDatePicker(singleDayMs) { picked ->
                                        singleDayMs = startOfDay(picked)
                                        filterMode = DateFilterMode.SINGLE_DAY
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    width = if (filterMode == DateFilterMode.SINGLE_DAY) 1.8.dp else 1.dp,
                                    color = if (filterMode == DateFilterMode.SINGLE_DAY) BrandBlue else MaterialTheme.colorScheme.outline
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (filterMode == DateFilterMode.SINGLE_DAY) BrandBlueSoft else Color.Transparent
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(14.dp), tint = BrandBlue)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (filterMode == DateFilterMode.SINGLE_DAY) dateFmt.format(Date(singleDayMs)) else "Single Day",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    openDatePicker(rangeFromMs) { picked ->
                                        rangeFromMs = startOfDay(picked)
                                        filterMode = DateFilterMode.CUSTOM_RANGE
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    width = if (filterMode == DateFilterMode.CUSTOM_RANGE) 1.8.dp else 1.dp,
                                    color = if (filterMode == DateFilterMode.CUSTOM_RANGE) BrandBlue else MaterialTheme.colorScheme.outline
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (filterMode == DateFilterMode.CUSTOM_RANGE) BrandBlueSoft else Color.Transparent
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    "From: ${dateFmt.format(Date(rangeFromMs))}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    openDatePicker(rangeToMs) { picked ->
                                        rangeToMs = endOfDay(picked)
                                        filterMode = DateFilterMode.CUSTOM_RANGE
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    width = if (filterMode == DateFilterMode.CUSTOM_RANGE) 1.8.dp else 1.dp,
                                    color = if (filterMode == DateFilterMode.CUSTOM_RANGE) BrandBlue else MaterialTheme.colorScheme.outline
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (filterMode == DateFilterMode.CUSTOM_RANGE) BrandBlueSoft else Color.Transparent
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    "To: ${dateFmt.format(Date(rangeToMs))}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Save & Share Bar: WhatsApp | PDF | Excel (.xlsx)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    ReceiptAndReportExporter.shareCategoryReportWhatsApp(context, shop, report)
                                        .onFailure { onNotify("Could not open WhatsApp") }
                                },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("WhatsApp", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Button(
                                onClick = {
                                    ReceiptAndReportExporter.exportCategoryReportPdf(context, shop, report)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved PDF in Downloads/ZELVO & ready to share ✓" else "PDF ready to share ✓")
                                        }
                                        .onFailure { onNotify("PDF export failed") }
                                },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("PDF", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Button(
                                onClick = {
                                    ReceiptAndReportExporter.exportCategoryReportExcelXlsx(context, shop, report)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved Excel (.xlsx) in Downloads/ZELVO ✓" else "Excel (.xlsx) ready to share ✓")
                                        }
                                        .onFailure { onNotify("Excel export failed") }
                                },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Excel", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }

            // 2. KPI 2x2 SUMMARY STRIP
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiMiniBox(
                            title = "Net Sales (${report.billsCount} bills)",
                            value = Money.format(report.netRevenueCents, cur),
                            accent = BrandBlue,
                            modifier = Modifier.weight(1f)
                        )
                        KpiMiniBox(
                            title = "Net Profit",
                            value = Money.format(report.netProfitCents, cur),
                            accent = if (report.netProfitCents >= 0L) EmeraldPay else RoseDanger,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KpiMiniBox(
                            title = "Gross Profit (${String.format(Locale.US, "%.1f", report.marginPercent)}%)",
                            value = Money.format(report.grossProfitCents, cur),
                            accent = Color(0xFF0F172A),
                            modifier = Modifier.weight(1f)
                        )
                        KpiMiniBox(
                            title = "Expenses",
                            value = Money.format(report.expensesCents, cur),
                            accent = RoseDanger,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. REPORT SUB-TABS
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tabTitles.indices.toList()) { i ->
                        PosChip(tabTitles[i], activeTab == i, { activeTab = i })
                    }
                }
            }

            // 4. ACTIVE TAB CONTENT
            when (activeTab) {
                // TAB 0: CATEGORY-WISE VISUAL BAR CHART + STRUCTURED TABLE
                0 -> {
                    item {
                        PosCard {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Category Sales Chart", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                    Text("${report.categories.size} Categories", fontSize = 12.sp, color = InkSubtle, fontWeight = FontWeight.SemiBold)
                                }

                                if (report.categories.isEmpty()) {
                                    Text(
                                        "No sales recorded for the selected date period.",
                                        color = InkSubtle,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    )
                                } else {
                                    val maxRev = report.categories.maxOf { it.revenueCents }.coerceAtLeast(1L)
                                    report.categories.forEachIndexed { idx, row ->
                                        val barColor = CategoryPalette[idx % CategoryPalette.size]
                                        val frac = (row.revenueCents.toFloat() / maxRev.toFloat()).coerceIn(0.03f, 1f)
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Box(Modifier.size(10.dp).clip(CircleShape).background(barColor))
                                                    Text(
                                                        row.category,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        "${String.format(Locale.US, "%.1f", row.sharePercent)}%",
                                                        fontSize = 11.5.sp,
                                                        color = barColor,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                }
                                                Text(
                                                    Money.format(row.revenueCents, cur),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 13.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(11.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                            ) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth(frac)
                                                        .fillMaxHeight()
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(barColor)
                                                )
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Qty: ${Money.formatQty(row.qtySold)}  •  ${row.itemCount} items", fontSize = 11.sp, color = InkSubtle)
                                                Text(
                                                    "Profit: ${Money.format(row.profitCents, cur)} (${String.format(Locale.US, "%.0f", row.marginPercent)}%)",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (row.profitCents >= 0L) EmeraldPay else RoseDanger
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Structured Category Table Card
                    item {
                        PosCard {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Category Breakdown Table", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                    Text("All values in $cur", fontSize = 11.sp, color = InkSubtle)
                                }

                                // Table Header
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(BrandBlue)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Category", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, modifier = Modifier.weight(1.45f))
                                    Text("Qty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
                                    Text("Sales", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.05f))
                                    Text("Profit", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
                                    Text("%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                                }

                                if (report.categories.isEmpty()) {
                                    Text(
                                        "No category sales in selected period.",
                                        color = InkSubtle,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                } else {
                                    report.categories.forEachIndexed { idx, row ->
                                        val rowBg = if (idx % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f) else Color.Transparent
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .background(rowBg)
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                row.category,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1.45f)
                                            )
                                            Text(
                                                Money.formatQty(row.qtySold),
                                                fontSize = 11.5.sp,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(0.65f)
                                            )
                                            Text(
                                                Money.formatPlain(row.revenueCents),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1.05f)
                                            )
                                            Text(
                                                Money.formatPlain(row.profitCents),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp,
                                                color = if (row.profitCents >= 0L) EmeraldPay else RoseDanger,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(1.0f)
                                            )
                                            Text(
                                                String.format(Locale.US, "%.0f%%", row.sharePercent),
                                                fontSize = 11.sp,
                                                color = InkSubtle,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.weight(0.55f)
                                            )
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    }

                                    // Grand Total Footer
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(BrandBlueSoft)
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("TOTAL", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = BrandBlueDark, modifier = Modifier.weight(1.45f))
                                        Text(Money.formatQty(report.totalQtySold), fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, color = BrandBlueDark, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
                                        Text(Money.formatPlain(report.netRevenueCents), fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, color = BrandBlueDark, textAlign = TextAlign.End, modifier = Modifier.weight(1.05f))
                                        Text(
                                            Money.formatPlain(report.grossProfitCents),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.5.sp,
                                            color = if (report.grossProfitCents >= 0L) EmeraldPay else RoseDanger,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1.0f)
                                        )
                                        Text("100%", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, color = BrandBlueDark, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                                    }
                                }
                            }
                        }
                    }
                }

                // TAB 1: P&L & PAYMENTS
                1 -> {
                    val plRows = listOf(
                        "Bills Count" to report.billsCount.toString(),
                        "Net Revenue (Excl. Tax)" to Money.format(report.netRevenueCents, cur),
                        "Cost of Goods Sold" to Money.format(report.totalCostCents, cur),
                        "Gross Profit" to Money.format(report.grossProfitCents, cur),
                        "Operating Expenses" to Money.format(report.expensesCents, cur),
                        "Net Profit (Gross - Exp)" to Money.format(report.netProfitCents, cur),
                        "— Payment Methods —" to "",
                        "Cash Collected" to Money.format(report.cashCents, cur),
                        "Bank / LankaQR" to Money.format(report.bankCents, cur),
                        "Card" to Money.format(report.cardCents, cur),
                        "Credit / Unpaid" to Money.format(report.creditCents, cur),
                        "— Stock Valuation —" to "",
                        "Inventory Cost Value" to Money.format(
                            products.sumOf { if (it.stockQty > 0) Money.multiplyQtyCents(it.stockQty, it.purchasePriceCents) else 0L },
                            cur
                        ),
                        "Inventory Retail Value" to Money.format(
                            products.sumOf { if (it.stockQty > 0) Money.multiplyQtyCents(it.stockQty, it.sellingPriceCents) else 0L },
                            cur
                        )
                    )
                    items(plRows) { (k, v) -> ReportKeyValRow(k, v) }
                }

                // TAB 2: BEST & SLOW
                2 -> {
                    val list = buildList {
                        add("— Best Selling —" to "")
                        products.filter { it.soldCount > 0 }.sortedByDescending { it.soldCount }.take(15).forEach {
                            add("${it.name} (${it.category})" to "${Money.formatQty(it.soldCount)} ${it.unit}")
                        }
                        add("— Slow Moving (≤2 sold) —" to "")
                        products.filter { it.stockQty > 0 && it.soldCount <= 2.0 }.take(15).forEach {
                            add("${it.name} (${it.category})" to "Stock ${Money.formatQty(it.stockQty)}")
                        }
                    }
                    items(list) { (k, v) -> ReportKeyValRow(k, v) }
                }

                // TAB 3: LOW / EXPIRY
                3 -> {
                    val now = System.currentTimeMillis()
                    val list = buildList {
                        add("Out of Stock Items" to products.count { it.stockQty <= 0 }.toString())
                        add("Low Stock Items" to products.count { it.stockQty > 0 && it.stockQty <= it.minStock }.toString())
                        products.filter { it.expiryDateMillis != null && it.expiryDateMillis in 1 until now }.forEach {
                            add("EXPIRED: ${it.name}" to Money.formatDate(it.expiryDateMillis))
                        }
                        products.filter { it.expiryDateMillis != null && it.expiryDateMillis in now..(now + 30L * 86_400_000L) }.forEach {
                            add("Expiring: ${it.name}" to Money.formatDate(it.expiryDateMillis))
                        }
                    }
                    items(list) { (k, v) -> ReportKeyValRow(k, v) }
                }

                // TAB 4: CREDIT / DUE
                4 -> {
                    val list = buildList {
                        add("Total Customer Receivable" to Money.format(customers.sumOf { it.outstandingCents }, cur))
                        add("Total Supplier Payable" to Money.format(suppliers.sumOf { it.outstandingCents }, cur))
                        customers.filter { it.outstandingCents > 0 }.sortedByDescending { it.outstandingCents }.take(20).forEach {
                            add(it.name to Money.format(it.outstandingCents, cur))
                        }
                    }
                    items(list) { (k, v) -> ReportKeyValRow(k, v) }
                }

                // TAB 5: RETURNS
                else -> {
                    val rets = sales.filter {
                        it.createdAt in startMs..endMs &&
                            (it.status == "RETURNED" || it.status == "PARTIAL_RETURN" || it.returnedTotalCents > 0)
                    }
                    val list = buildList {
                        add("Returned Bills" to rets.size.toString())
                        add("Total Refunded" to Money.format(rets.sumOf { if (it.status == "RETURNED") it.grandTotalCents else it.returnedTotalCents }, cur))
                        rets.take(20).forEach { add("${it.invoiceNumber} (${it.status})" to Money.format(it.returnedTotalCents, cur)) }
                    }
                    items(list) { (k, v) -> ReportKeyValRow(k, v) }
                }
            }
        }
    }
}

@Composable
private fun KpiMiniBox(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    PosCard(modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 11.5.sp, color = InkSubtle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontSize = 16.5.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReportKeyValRow(k: String, v: String) {
    PosCard {
        Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                k,
                modifier = Modifier.weight(1f),
                fontWeight = if (k.startsWith("—")) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (k.startsWith("—")) BrandBlue else MaterialTheme.colorScheme.onSurface
            )
            Text(v, fontWeight = FontWeight.Bold, color = if (k.contains("Net Profit")) EmeraldPay else BrandBlue)
        }
    }
}
