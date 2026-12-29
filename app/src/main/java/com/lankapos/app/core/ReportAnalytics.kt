package com.lankapos.app.core

import com.lankapos.app.data.local.*

data class CategorySalesRow(
    val category: String,
    val itemCount: Int,
    val qtySold: Double,
    val revenueCents: Long,
    val costCents: Long,
    val profitCents: Long,
    val sharePercent: Double,
    val marginPercent: Double
)

data class CategoryReportData(
    val periodLabel: String,
    val startMillis: Long,
    val endMillis: Long,
    val billsCount: Int,
    val totalQtySold: Double,
    val netRevenueCents: Long,
    val totalCostCents: Long,
    val grossProfitCents: Long,
    val expensesCents: Long,
    val netProfitCents: Long,
    val marginPercent: Double,
    val cashCents: Long,
    val cardCents: Long,
    val bankCents: Long,
    val creditCents: Long,
    val categories: List<CategorySalesRow>,
    val filteredSales: List<SaleEntity>
)

data class ReportFilterOptions(
    val category: String = "All",
    val paymentMethod: String = "All",
    val supplierName: String = "All",
    val staffName: String = "All"
) {
    fun summaryTag(): String {
        val parts = buildList {
            if (category != "All" && category.isNotBlank()) add("Cat: $category")
            if (paymentMethod != "All" && paymentMethod.isNotBlank()) add("Pay: $paymentMethod")
            if (supplierName != "All" && supplierName.isNotBlank()) add("Supplier: $supplierName")
            if (staffName != "All" && staffName.isNotBlank()) add("Staff: $staffName")
        }
        return if (parts.isEmpty()) "All Filters" else parts.joinToString(" • ")
    }
}

data class ItemSalesPerformanceRow(
    val productId: String,
    val name: String,
    val category: String,
    val unit: String,
    val qtySold: Double,
    val revenueCents: Long,
    val costCents: Long,
    val profitCents: Long,
    val discountCents: Long
)

data class StaffPerformanceRow(
    val staffName: String,
    val billsCount: Int,
    val netSalesCents: Long,
    val discountCents: Long,
    val returnedCents: Long,
    val voidedCount: Int,
    val avgBillCents: Long
)

data class StockValuationSummary(
    val totalItems: Int,
    val totalUnits: Double,
    val totalCostValueCents: Long,
    val totalRetailValueCents: Long,
    val potentialProfitCents: Long,
    val lowStockItems: List<ProductEntity>,
    val outOfStockItems: List<ProductEntity>,
    val expiringProducts: List<ProductEntity>,
    val expiredProducts: List<ProductEntity>,
    val expiringBatches: List<ProductBatchEntity>,
    val expiredBatches: List<ProductBatchEntity>,
    val filteredProducts: List<ProductEntity>
)

data class ReceivablesPayablesSummary(
    val totalCustomerReceivableCents: Long,
    val totalSupplierPayableCents: Long,
    val netPositionCents: Long,
    val debtorCustomers: List<CustomerEntity>,
    val creditorSuppliers: List<SupplierEntity>
)

data class CashDrawerZReport(
    val sessionCount: Int,
    val totalOpeningCents: Long,
    val totalCashSalesCents: Long,
    val totalCardSalesCents: Long,
    val totalBankSalesCents: Long,
    val totalCreditSalesCents: Long,
    val totalCashInCents: Long,
    val totalCashOutCents: Long,
    val totalRefundCents: Long,
    val totalExpectedCashCents: Long,
    val totalCountedCashCents: Long,
    val totalVarianceCents: Long,
    val sessions: List<CashDrawerSessionEntity>,
    val entries: List<CashDrawerEntryEntity>
)

data class TaxVatSummary(
    val taxRatePercent: Double,
    val taxableBillsCount: Int,
    val totalBillsCount: Int,
    val taxableSalesExTaxCents: Long,
    val totalTaxCollectedCents: Long,
    val grossSalesInclTaxCents: Long,
    val effectiveTaxPercent: Double,
    val taxedSales: List<SaleEntity>
)

data class ExpenseCategoryRow(
    val category: String,
    val count: Int,
    val totalCents: Long,
    val sharePercent: Double
)

data class PnlSummary(
    val grossSalesCents: Long,
    val totalDiscountCents: Long,
    val totalReturnedCents: Long,
    val voidedBillsCount: Int,
    val voidedAmountCents: Long,
    val netRevenueExTaxCents: Long,
    val cogsCents: Long,
    val grossProfitCents: Long,
    val grossMarginPercent: Double,
    val totalExpensesCents: Long,
    val netProfitCents: Long,
    val netMarginPercent: Double,
    val expenseByCategory: List<ExpenseCategoryRow>,
    val filteredExpenses: List<ExpenseEntity>
)

data class ComprehensiveBusinessReport(
    val periodLabel: String,
    val filters: ReportFilterOptions,
    val categoryReport: CategoryReportData,
    val itemSales: List<ItemSalesPerformanceRow>,
    val allPeriodSales: List<SaleEntity>,
    val returnedSales: List<SaleEntity>,
    val voidedSales: List<SaleEntity>,
    val totalDiscountCents: Long,
    val totalReturnedCents: Long,
    val staffPerformance: List<StaffPerformanceRow>,
    val stockValuation: StockValuationSummary,
    val receivablesPayables: ReceivablesPayablesSummary,
    val zReport: CashDrawerZReport,
    val taxSummary: TaxVatSummary,
    val pnl: PnlSummary
)

object ReportAnalytics {

    fun computeCategoryReport(
        periodLabel: String,
        startMillis: Long,
        endMillis: Long,
        sales: List<SaleEntity>,
        saleItems: List<SaleItemEntity>,
        products: List<ProductEntity>,
        expenses: List<ExpenseEntity>
    ): CategoryReportData {
        val validSales = sales.filter {
            it.createdAt in startMillis..endMillis &&
                it.status != "CANCELLED" &&
                it.status != "RETURNED"
        }
        val periodExpenses = expenses.filter { it.createdAt in startMillis..endMillis }
        val validSaleIds = validSales.map { it.id }.toSet()
        val prodById = products.associateBy { it.id }
        val prodByName = products.associateBy { it.name.trim().lowercase() }

        val itemsBySale = saleItems.filter { it.saleId in validSaleIds }.groupBy { it.saleId }

        data class Bucket(
            val name: String,
            val distinctItems: MutableSet<String> = mutableSetOf(),
            var qty: Double = 0.0,
            var revenue: Long = 0L,
            var cost: Long = 0L
        )

        val map = linkedMapOf<String, Bucket>()
        fun getBucket(catName: String): Bucket {
            val clean = catName.trim().ifBlank { "General" }
            return map.getOrPut(clean) { Bucket(clean) }
        }

        for (sale in validSales) {
            val netSaleRev = (sale.grandTotalCents - sale.returnedTotalCents - sale.taxCents).coerceAtLeast(0L)
            val lines = itemsBySale[sale.id].orEmpty()
            if (lines.isNotEmpty()) {
                var sumRawRev = 0L
                val lineStats = lines.mapNotNull { ln ->
                    val netQty = (ln.qty - ln.returnedQty).coerceAtLeast(0.0)
                    if (netQty <= 0.0) return@mapNotNull null
                    val rawRev = if (ln.qty > 0.0) Math.round(ln.totalCents * (netQty / ln.qty)) else ln.totalCents
                    sumRawRev += rawRev
                    Triple(ln, netQty, rawRev)
                }
                val denom = sumRawRev.coerceAtLeast(1L).toDouble()
                for ((ln, netQty, rawRev) in lineStats) {
                    val cat = prodById[ln.productId]?.category
                        ?: prodByName[ln.name.trim().lowercase()]?.category
                        ?: "General"
                    val scaledRev = Math.round(netSaleRev.toDouble() * (rawRev.toDouble() / denom))
                    val costCents = Money.multiplyQtyCents(netQty, ln.purchasePriceCents)
                    val b = getBucket(cat)
                    b.distinctItems.add(ln.productId.ifBlank { ln.name.lowercase() })
                    b.qty += netQty
                    b.revenue += scaledRev
                    b.cost += costCents
                }
            } else if (netSaleRev > 0L) {
                val b = getBucket("General")
                b.distinctItems.add(sale.id)
                b.qty += 1.0
                b.revenue += netSaleRev
                b.cost += sale.totalCostCents
            }
        }

        val totalNetRev = validSales.sumOf { (it.grandTotalCents - it.returnedTotalCents - it.taxCents).coerceAtLeast(0L) }
        val totalCost = validSales.sumOf { it.totalCostCents }
        val grossProfit = totalNetRev - totalCost
        val expTotal = periodExpenses.sumOf { it.amountCents }
        val netProfit = grossProfit - expTotal

        val revBase = map.values.sumOf { it.revenue }.coerceAtLeast(1L).toDouble()
        val catRows = map.values
            .sortedByDescending { it.revenue }
            .map { b ->
                val prof = b.revenue - b.cost
                val share = (b.revenue.toDouble() * 100.0) / revBase
                val margin = if (b.revenue > 0L) (prof.toDouble() * 100.0) / b.revenue.toDouble() else 0.0
                CategorySalesRow(
                    category = b.name,
                    itemCount = b.distinctItems.size,
                    qtySold = b.qty,
                    revenueCents = b.revenue,
                    costCents = b.cost,
                    profitCents = prof,
                    sharePercent = share,
                    marginPercent = margin
                )
            }

        return CategoryReportData(
            periodLabel = periodLabel,
            startMillis = startMillis,
            endMillis = endMillis,
            billsCount = validSales.size,
            totalQtySold = catRows.sumOf { it.qtySold },
            netRevenueCents = totalNetRev,
            totalCostCents = totalCost,
            grossProfitCents = grossProfit,
            expensesCents = expTotal,
            netProfitCents = netProfit,
            marginPercent = if (totalNetRev > 0L) (grossProfit.toDouble() * 100.0) / totalNetRev.toDouble() else 0.0,
            cashCents = validSales.sumOf { (it.cashPaidCents - it.changeAmountCents).coerceAtLeast(0L) },
            cardCents = validSales.sumOf { it.cardPaidCents },
            bankCents = validSales.sumOf { it.bankPaidCents },
            creditCents = validSales.sumOf { it.creditAmountCents },
            categories = catRows,
            filteredSales = validSales
        )
    }

    /**
     * Computes all 6 business report sections consistently with active filters
     * (Date Range + Category + Payment Method + Supplier + Staff).
     */
    fun computeComprehensiveReport(
        periodLabel: String,
        startMillis: Long,
        endMillis: Long,
        filters: ReportFilterOptions,
        shopTaxRate: Double,
        products: List<ProductEntity>,
        batches: List<ProductBatchEntity>,
        sales: List<SaleEntity>,
        saleItems: List<SaleItemEntity>,
        expenses: List<ExpenseEntity>,
        customers: List<CustomerEntity>,
        suppliers: List<SupplierEntity>,
        sessions: List<CashDrawerSessionEntity>,
        drawerEntries: List<CashDrawerEntryEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): ComprehensiveBusinessReport {
        val prodById = products.associateBy { it.id }
        val prodByName = products.associateBy { it.name.trim().lowercase() }

        fun matchesProductFilter(p: ProductEntity?): Boolean {
            val catOk = filters.category == "All" || filters.category.isBlank() ||
                (p?.category?.equals(filters.category, ignoreCase = true) == true)
            val supOk = filters.supplierName == "All" || filters.supplierName.isBlank() ||
                (p?.supplierName?.equals(filters.supplierName, ignoreCase = true) == true)
            return catOk && supOk
        }

        // Filter products for Stock Valuation & Category/Supplier matching
        val filteredProducts = products.filter { matchesProductFilter(it) }
        val hasProdFilter = (filters.category != "All" && filters.category.isNotBlank()) ||
            (filters.supplierName != "All" && filters.supplierName.isNotBlank())

        // Filter sales by date, payment method, staff, and (if set) category/supplier
        val periodSalesBase = sales.filter { sl ->
            val inPeriod = sl.createdAt in startMillis..endMillis
            val payOk = filters.paymentMethod == "All" || filters.paymentMethod.isBlank() ||
                sl.paymentMethod.equals(filters.paymentMethod, ignoreCase = true)
            val staffOk = filters.staffName == "All" || filters.staffName.isBlank() ||
                sl.cashierName.equals(filters.staffName, ignoreCase = true)
            inPeriod && payOk && staffOk
        }

        val itemsBySaleAll = saleItems.groupBy { it.saleId }
        val periodSales = if (!hasProdFilter) {
            periodSalesBase
        } else {
            periodSalesBase.filter { sl ->
                val lines = itemsBySaleAll[sl.id].orEmpty()
                lines.any { ln ->
                    val p = prodById[ln.productId] ?: prodByName[ln.name.trim().lowercase()]
                    matchesProductFilter(p)
                }
            }
        }

        val periodSaleIds = periodSales.map { it.id }.toSet()
        val scopedSaleItems = saleItems.filter { ln ->
            ln.saleId in periodSaleIds && (!hasProdFilter || matchesProductFilter(prodById[ln.productId] ?: prodByName[ln.name.trim().lowercase()]))
        }

        val periodExpenses = expenses.filter { e ->
            e.createdAt in startMillis..endMillis &&
                (filters.staffName == "All" || filters.staffName.isBlank() || e.actorName.equals(filters.staffName, ignoreCase = true))
        }

        val categoryReport = computeCategoryReport(
            periodLabel = periodLabel,
            startMillis = startMillis,
            endMillis = endMillis,
            sales = periodSales,
            saleItems = scopedSaleItems,
            products = products,
            expenses = periodExpenses
        )

        val validSales = categoryReport.filteredSales
        val validIds = validSales.map { it.id }.toSet()
        val voidedSales = periodSales.filter { it.status == "CANCELLED" }
        val returnedSales = periodSales.filter { it.status == "RETURNED" || it.status == "PARTIAL_RETURN" || it.returnedTotalCents > 0L }

        // 1. Item-Wise Sales Performance
        data class ItemAcc(
            val productId: String,
            val name: String,
            val category: String,
            val unit: String,
            var qty: Double = 0.0,
            var rev: Long = 0L,
            var cost: Long = 0L,
            var disc: Long = 0L
        )
        val itemMap = linkedMapOf<String, ItemAcc>()
        scopedSaleItems.filter { it.saleId in validIds }.forEach { ln ->
            val netQty = (ln.qty - ln.returnedQty).coerceAtLeast(0.0)
            if (netQty <= 0.0) return@forEach
            val prod = prodById[ln.productId] ?: prodByName[ln.name.trim().lowercase()]
            val key = ln.productId.ifBlank { ln.name.trim().lowercase() }
            val acc = itemMap.getOrPut(key) {
                ItemAcc(
                    productId = ln.productId,
                    name = ln.name,
                    category = prod?.category?.ifBlank { "General" } ?: "General",
                    unit = ln.unit.ifBlank { prod?.unit ?: "pcs" }
                )
            }
            val rev = if (ln.qty > 0.0) Math.round(ln.totalCents * (netQty / ln.qty)) else ln.totalCents
            acc.qty += netQty
            acc.rev += rev
            acc.cost += Money.multiplyQtyCents(netQty, ln.purchasePriceCents)
            acc.disc += ln.discountCents
        }
        val itemSales = itemMap.values
            .map { a ->
                ItemSalesPerformanceRow(
                    productId = a.productId,
                    name = a.name,
                    category = a.category,
                    unit = a.unit,
                    qtySold = a.qty,
                    revenueCents = a.rev,
                    costCents = a.cost,
                    profitCents = a.rev - a.cost,
                    discountCents = a.disc
                )
            }
            .sortedByDescending { it.revenueCents }

        // 2. Staff / Cashier Performance
        val staffPerf = periodSales
            .groupBy { it.cashierName.trim().ifBlank { "Owner" } }
            .map { (name, list) ->
                val ok = list.filter { it.status != "CANCELLED" && it.status != "RETURNED" }
                val net = ok.sumOf { (it.grandTotalCents - it.returnedTotalCents).coerceAtLeast(0L) }
                val disc = ok.sumOf { it.itemDiscountCents + it.billDiscountCents }
                val ret = list.sumOf { it.returnedTotalCents }
                val voids = list.count { it.status == "CANCELLED" }
                StaffPerformanceRow(
                    staffName = name,
                    billsCount = ok.size,
                    netSalesCents = net,
                    discountCents = disc,
                    returnedCents = ret,
                    voidedCount = voids,
                    avgBillCents = if (ok.isEmpty()) 0L else net / ok.size
                )
            }
            .sortedByDescending { it.netSalesCents }

        // 3. Stock / Inventory Valuation & Alerts
        val expHorizon = nowMillis + 30L * 86_400_000L
        val totalCostVal = filteredProducts.sumOf { Money.multiplyQtyCents(it.stockQty.coerceAtLeast(0.0), it.purchasePriceCents) }
        val totalRetailVal = filteredProducts.sumOf { Money.multiplyQtyCents(it.stockQty.coerceAtLeast(0.0), it.sellingPriceCents) }
        val lowStock = filteredProducts.filter { it.stockQty > 0.0 && it.stockQty <= it.minStock }.sortedBy { it.stockQty }
        val outOfStock = filteredProducts.filter { it.stockQty <= 0.0 }.sortedBy { it.name }
        val expiredProds = filteredProducts.filter { val e = it.expiryDateMillis; e != null && e < nowMillis }.sortedBy { it.expiryDateMillis }
        val expiringProds = filteredProducts.filter { val e = it.expiryDateMillis; e != null && e in nowMillis..expHorizon }.sortedBy { it.expiryDateMillis }

        val filteredProdIds = filteredProducts.map { it.id }.toSet()
        val scopedBatches = batches.filter { it.qty > 0.0 && (!hasProdFilter || it.productId in filteredProdIds) }
        val expiredBatches = scopedBatches.filter { val e = it.expiryDateMillis; e != null && e < nowMillis }.sortedBy { it.expiryDateMillis }
        val expiringBatches = scopedBatches.filter { val e = it.expiryDateMillis; e != null && e in nowMillis..expHorizon }.sortedBy { it.expiryDateMillis }

        val stockValuation = StockValuationSummary(
            totalItems = filteredProducts.size,
            totalUnits = filteredProducts.sumOf { it.stockQty.coerceAtLeast(0.0) },
            totalCostValueCents = totalCostVal,
            totalRetailValueCents = totalRetailVal,
            potentialProfitCents = totalRetailVal - totalCostVal,
            lowStockItems = lowStock,
            outOfStockItems = outOfStock,
            expiringProducts = expiringProds,
            expiredProducts = expiredProds,
            expiringBatches = expiringBatches,
            expiredBatches = expiredBatches,
            filteredProducts = filteredProducts
        )

        // 4. Customer Receivables & Supplier Payables
        val debtorCustomers = customers.filter { it.outstandingCents > 0L }.sortedByDescending { it.outstandingCents }
        val creditorSuppliers = suppliers
            .filter {
                it.outstandingCents > 0L &&
                    (filters.supplierName == "All" || filters.supplierName.isBlank() || it.name.equals(filters.supplierName, ignoreCase = true))
            }
            .sortedByDescending { it.outstandingCents }
        val totalCustDue = debtorCustomers.sumOf { it.outstandingCents }
        val totalSupDue = creditorSuppliers.sumOf { it.outstandingCents }
        val recPay = ReceivablesPayablesSummary(
            totalCustomerReceivableCents = totalCustDue,
            totalSupplierPayableCents = totalSupDue,
            netPositionCents = totalCustDue - totalSupDue,
            debtorCustomers = debtorCustomers,
            creditorSuppliers = creditorSuppliers
        )

        // 5. Cash Drawer / Day-End Z-Report
        val periodSessions = sessions.filter { s ->
            s.openedAt in startMillis..endMillis &&
                (filters.staffName == "All" || filters.staffName.isBlank() || s.cashierName.equals(filters.staffName, ignoreCase = true))
        }.sortedByDescending { it.openedAt }
        val sessionIds = periodSessions.map { it.id }.toSet()
        val periodEntries = drawerEntries.filter { it.sessionId in sessionIds || it.createdAt in startMillis..endMillis }
            .sortedByDescending { it.createdAt }

        val openingTotal = periodSessions.sumOf { it.openingCashCents }
        val cashInTotal = periodSessions.sumOf { it.cashInCents }
        val cashOutTotal = periodSessions.sumOf { it.cashOutCents }
        val drawerRefundTotal = periodSessions.sumOf { it.refundCents }
        val drawerCashSales = if (periodSessions.isNotEmpty()) periodSessions.sumOf { it.cashSalesCents } else categoryReport.cashCents
        val expectedCash = periodSessions.sumOf {
            it.expectedCashCents ?: (it.openingCashCents + it.cashSalesCents + it.cashInCents - it.cashOutCents - it.refundCents)
        }.let { if (periodSessions.isEmpty()) categoryReport.cashCents else it }
        val countedCash = periodSessions.sumOf { it.closingCashCents ?: 0L }
        val varianceCash = periodSessions.sumOf { it.varianceCents }

        val zReport = CashDrawerZReport(
            sessionCount = periodSessions.size,
            totalOpeningCents = openingTotal,
            totalCashSalesCents = drawerCashSales,
            totalCardSalesCents = categoryReport.cardCents,
            totalBankSalesCents = categoryReport.bankCents,
            totalCreditSalesCents = categoryReport.creditCents,
            totalCashInCents = cashInTotal,
            totalCashOutCents = cashOutTotal,
            totalRefundCents = drawerRefundTotal,
            totalExpectedCashCents = expectedCash,
            totalCountedCashCents = countedCash,
            totalVarianceCents = varianceCash,
            sessions = periodSessions,
            entries = periodEntries
        )

        // 6. Tax / VAT Summary
        val taxedSales = validSales.filter { it.taxCents > 0L }
        val totalTax = validSales.sumOf { it.taxCents }
        val grossInclTax = validSales.sumOf { (it.grandTotalCents - it.returnedTotalCents).coerceAtLeast(0L) }
        val taxableExTax = (grossInclTax - totalTax).coerceAtLeast(0L)
        val effTaxPct = if (taxableExTax > 0L) (totalTax.toDouble() * 100.0) / taxableExTax.toDouble() else 0.0
        val taxSummary = TaxVatSummary(
            taxRatePercent = shopTaxRate,
            taxableBillsCount = taxedSales.size,
            totalBillsCount = validSales.size,
            taxableSalesExTaxCents = taxableExTax,
            totalTaxCollectedCents = totalTax,
            grossSalesInclTaxCents = grossInclTax,
            effectiveTaxPercent = effTaxPct,
            taxedSales = taxedSales
        )

        // 7. Expense & P&L Breakdown
        val totalDisc = validSales.sumOf { it.itemDiscountCents + it.billDiscountCents }
        val totalRet = periodSales.sumOf { it.returnedTotalCents }
        val grossSales = validSales.sumOf { it.subtotalCents }
        val expSum = periodExpenses.sumOf { it.amountCents }.coerceAtLeast(0L)
        val expBase = expSum.coerceAtLeast(1L).toDouble()
        val expRows = periodExpenses
            .groupBy { it.category.trim().ifBlank { "OTHER" } }
            .map { (cat, list) ->
                val amt = list.sumOf { it.amountCents }
                ExpenseCategoryRow(
                    category = cat,
                    count = list.size,
                    totalCents = amt,
                    sharePercent = (amt.toDouble() * 100.0) / expBase
                )
            }
            .sortedByDescending { it.totalCents }

        val netRevExTax = categoryReport.netRevenueCents
        val cogs = categoryReport.totalCostCents
        val gp = netRevExTax - cogs
        val np = gp - expSum
        val pnl = PnlSummary(
            grossSalesCents = grossSales,
            totalDiscountCents = totalDisc,
            totalReturnedCents = totalRet,
            voidedBillsCount = voidedSales.size,
            voidedAmountCents = voidedSales.sumOf { it.grandTotalCents },
            netRevenueExTaxCents = netRevExTax,
            cogsCents = cogs,
            grossProfitCents = gp,
            grossMarginPercent = if (netRevExTax > 0L) (gp.toDouble() * 100.0) / netRevExTax.toDouble() else 0.0,
            totalExpensesCents = expSum,
            netProfitCents = np,
            netMarginPercent = if (netRevExTax > 0L) (np.toDouble() * 100.0) / netRevExTax.toDouble() else 0.0,
            expenseByCategory = expRows,
            filteredExpenses = periodExpenses
        )

        return ComprehensiveBusinessReport(
            periodLabel = periodLabel,
            filters = filters,
            categoryReport = categoryReport,
            itemSales = itemSales,
            allPeriodSales = periodSales,
            returnedSales = returnedSales,
            voidedSales = voidedSales,
            totalDiscountCents = totalDisc,
            totalReturnedCents = totalRet,
            staffPerformance = staffPerf,
            stockValuation = stockValuation,
            receivablesPayables = recPay,
            zReport = zReport,
            taxSummary = taxSummary,
            pnl = pnl
        )
    }
}
