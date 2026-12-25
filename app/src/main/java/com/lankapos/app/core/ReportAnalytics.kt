package com.lankapos.app.core

import com.lankapos.app.data.local.ExpenseEntity
import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity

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
}
