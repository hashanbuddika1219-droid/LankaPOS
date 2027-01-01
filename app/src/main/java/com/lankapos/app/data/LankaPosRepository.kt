package com.lankapos.app.data

import androidx.room.withTransaction
import com.lankapos.app.core.CsvProductRow
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import java.util.UUID

data class CartLine(
    val productId: String,
    val name: String,
    val barcode: String = "",
    val unit: String = "pcs",
    val qty: Double,
    val purchasePriceCents: Long,
    val unitPriceCents: Long,
    val discountCents: Long = 0L
) {
    val lineSubtotalCents: Long get() = Money.multiplyQtyCents(qty, unitPriceCents)
    val lineTotalCents: Long get() = Money.lineTotalCents(qty, unitPriceCents, discountCents)
    val lineCostCents: Long get() = Money.multiplyQtyCents(qty, purchasePriceCents)
}

/**
 * Offline-first repository using Room SQLite as the single source of truth.
 * All financial mutations execute inside atomic Room transactions.
 */
class LankaPosRepository(val db: LankaPosDatabase) {
    private fun id(prefix: String) = "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    suspend fun ensureDefaultShop(): ShopEntity {
        val existing = db.shopDao().getShop("default_shop")
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val shop = ShopEntity(
            id = "default_shop",
            name = "My BILLQIVA Shop",
            businessType = "Grocery & Retail",
            currency = Money.DEFAULT_CURRENCY,
            timeZone = Money.DEFAULT_TIMEZONE,
            dateFormat = Money.DEFAULT_DATE_FORMAT,
            invoicePrefix = "INV",
            taxEnabled = false,
            taxRate = 0.0,
            updatedAt = now
        )
        db.withTransaction {
            db.shopDao().upsert(shop)
            db.branchDao().upsert(
                BranchEntity(id = "main", shopId = shop.id, name = "Main Branch", isDefault = true, updatedAt = now)
            )
            // Keep catalog clean & empty on fresh installs
        }
        return shop
    }

    /**
     * Resolves and activates the strictly isolated local shop workspace for [targetUid]
     * (blank = offline guest). Never exposes another Gmail account's shops or data.
     */
    suspend fun ensureWorkspaceForAccount(
        targetUid: String,
        displayName: String,
        email: String,
        lastSignedInUid: String,
        rememberedShopIdForTarget: String
    ): ShopEntity {
        val uid = targetUid.trim()
        val now = System.currentTimeMillis()
        lateinit var resolvedShop: ShopEntity
        db.withTransaction {
            val allLocal = db.shopDao().getAllShopsNow()
            val decision = com.lankapos.app.core.AccountIsolation.resolveWorkspace(
                targetUid = uid,
                allLocalShops = allLocal.map { com.lankapos.app.core.AccountIsolation.ShopOwnershipSummary(it.id, it.ownerUid) },
                lastSignedInUid = lastSignedInUid,
                rememberedShopIdForTarget = rememberedShopIdForTarget
            )
            when (decision) {
                is com.lankapos.app.core.AccountIsolation.WorkspaceResolution.UseExistingShop -> {
                    if (decision.claimUnownedForUid && uid.isNotEmpty()) {
                        db.shopDao().claimUnownedShops(uid)
                        // Remove any empty accidental v1.16.1 shadow shops (`u_<prefix>_...`) so user only sees their real shops
                        allLocal.filter {
                            it.ownerUid == uid &&
                                it.id != decision.shopId &&
                                com.lankapos.app.core.AccountIsolation.isShadowCloudShopId(it.id)
                        }.forEach { shadow ->
                            if (isShopLocallyEmptyNow(shadow.id)) {
                                db.shopDao().deleteShopById(shadow.id)
                            }
                        }
                    }
                    resolvedShop = db.shopDao().getShop(decision.shopId)
                        ?: db.shopDao().getShopsForOwner(uid).first()
                }
                is com.lankapos.app.core.AccountIsolation.WorkspaceResolution.CreateIsolatedShop -> {
                    val ownName = if (uid.isNotEmpty()) {
                        displayName.trim().ifBlank { email.substringBefore('@').trim() }.ifBlank { "My BILLQIVA Shop" }
                    } else {
                        "My BILLQIVA Shop"
                    }
                    val freshShop = ShopEntity(
                        id = decision.newShopId,
                        name = ownName.take(120),
                        businessType = "Grocery & Retail",
                        currency = Money.DEFAULT_CURRENCY,
                        timeZone = Money.DEFAULT_TIMEZONE,
                        dateFormat = Money.DEFAULT_DATE_FORMAT,
                        invoicePrefix = "INV",
                        taxEnabled = false,
                        taxRate = 0.0,
                        ownerUid = decision.ownerUid,
                        activeBranchId = "main_${decision.newShopId}",
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING
                    )
                    db.shopDao().upsert(freshShop)
                    db.branchDao().upsert(
                        BranchEntity(
                            id = "main_${decision.newShopId}",
                            shopId = freshShop.id,
                            name = "Main Branch",
                            isDefault = true,
                            updatedAt = now
                        )
                    )
                    resolvedShop = freshShop
                }
            }
        }
        return resolvedShop
    }

    suspend fun isShopLocallyEmptyNow(shopId: String): Boolean {
        val prods = runCatching { db.productDao().getProductCountNow(shopId) }.getOrDefault(0)
        if (prods > 0) return false
        val sales = runCatching { db.saleDao().getSalesCountNow(shopId) }.getOrDefault(0)
        if (sales > 0) return false
        val custs = runCatching { db.partyDao().getCustomerCountNow(shopId) }.getOrDefault(0)
        if (custs > 0) return false
        val students = runCatching { db.tuitionDao().countAllStudents(shopId) }.getOrDefault(0)
        return students == 0
    }

    suspend fun deleteEmptyShopIfUnused(shopId: String) {
        if (isShopLocallyEmptyNow(shopId)) {
            db.shopDao().deleteShopById(shopId)
        }
    }

    suspend fun reclaimShopForOwner(shopId: String, newOwnerUid: String): ShopEntity? {
        if (shopId.isBlank() || newOwnerUid.isBlank()) return null
        db.shopDao().reassignShopOwner(shopId, newOwnerUid)
        return db.shopDao().getShop(shopId)
    }

    suspend fun findProductByBarcode(shopId: String, code: String): ProductEntity? {
        val clean = code.trim()
        if (clean.isEmpty()) return null
        val candidates = db.productDao().findByBarcodeCandidates(shopId, clean)
        return candidates.firstOrNull {
            it.barcode.equals(clean, true) ||
                it.sku.equals(clean, true) ||
                it.extraBarcodes.split(",").any { extra -> extra.trim().equals(clean, true) }
        }
    }

    suspend fun saveProduct(product: ProductEntity, openingStockDeltaNote: String? = null, actorName: String = "Owner") {
        val now = System.currentTimeMillis()
        val doc = product.copy(
            id = product.id.ifBlank { id("prd") },
            updatedAt = now,
            syncStatus = SyncStatus.PENDING
        )
        db.withTransaction {
            val prev = db.productDao().getById(doc.id)
            db.productDao().upsert(doc)
            if (prev == null && doc.stockQty != 0.0) {
                db.stockDao().insertMovement(
                    StockMovementEntity(
                        id = id("mov"), shopId = doc.shopId, branchId = doc.branchId,
                        productId = doc.id, productName = doc.name, type = "OPENING",
                        qtyDelta = doc.stockQty, reason = openingStockDeltaNote ?: "Opening stock",
                        actorName = actorName, createdAt = now
                    )
                )
            }
            db.auditAndSyncDao().enqueue(SyncRecordEntity(id("syn"), "products", doc.id, "UPSERT", createdAt = now))
        }
    }

    /** Inserts or updates an entire batch of products in ONE atomic SQLite transaction (instant even at 50k+ rows). */
    suspend fun saveProductsBatchAtomic(products: List<ProductEntity>, actorName: String = "Owner") {
        if (products.isEmpty()) return
        val now = System.currentTimeMillis()
        val docs = products.mapIndexed { i, p ->
            p.copy(
                id = p.id.ifBlank { id("prd") },
                updatedAt = now + i,
                syncStatus = SyncStatus.PENDING
            )
        }
        db.withTransaction {
            val existingIds = docs.map { it.id }.chunked(400).flatMap { db.productDao().getByIds(it) }.map { it.id }.toHashSet()
            docs.chunked(400).forEach { db.productDao().upsertAll(it) }
            val movements = docs.filter { it.id !in existingIds && it.stockQty != 0.0 }.map { doc ->
                StockMovementEntity(
                    id = id("mov"), shopId = doc.shopId, branchId = doc.branchId,
                    productId = doc.id, productName = doc.name, type = "OPENING",
                    qtyDelta = doc.stockQty, reason = "Opening stock",
                    actorName = actorName, createdAt = now
                )
            }
            if (movements.isNotEmpty()) {
                movements.chunked(400).forEach { db.stockDao().insertMovements(it) }
            }
        }
    }

    suspend fun adjustStockAtomic(product: ProductEntity, delta: Double, reason: String, actorName: String) {
        if (delta == 0.0) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.productDao().adjustStock(product.id, delta, 0.0, now)
            db.stockDao().insertMovement(
                StockMovementEntity(
                    id = id("mov"), shopId = product.shopId, branchId = product.branchId,
                    productId = product.id, productName = product.name, type = "ADJUST",
                    qtyDelta = delta, reason = reason.ifBlank { "Manual adjustment" },
                    actorName = actorName, createdAt = now
                )
            )
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), product.shopId, actorName, "STOCK_ADJUST", "${product.name}: $delta ($reason)", now)
            )
        }
    }

    suspend fun bulkImportCsv(shopId: String, rows: List<CsvProductRow>, actorName: String): Int {
        if (rows.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val existing = db.productDao().getAllNow(shopId)
        val byBarcode = existing.filter { it.barcode.isNotBlank() }.associateBy { it.barcode.lowercase() }
        val bySku = existing.filter { it.sku.isNotBlank() }.associateBy { it.sku.lowercase() }
        val byName = existing.associateBy { it.name.lowercase() }
        val toSave = rows.map { r ->
            val match = r.barcode.takeIf { it.isNotBlank() }?.lowercase()?.let { byBarcode[it] }
                ?: r.sku.takeIf { it.isNotBlank() }?.lowercase()?.let { bySku[it] }
                ?: byName[r.name.lowercase()]
            ProductEntity(
                id = match?.id ?: id("prd"),
                shopId = shopId,
                branchId = match?.branchId ?: "main",
                name = r.name,
                barcode = r.barcode,
                sku = r.sku,
                category = r.category.ifBlank { "General" },
                brand = r.brand,
                unit = r.unit.ifBlank { "pcs" },
                purchasePriceCents = r.purchasePriceCents,
                sellingPriceCents = r.sellingPriceCents,
                wholesalePriceCents = r.wholesalePriceCents,
                stockQty = r.stockQty,
                minStock = r.minStock,
                supplierName = r.supplierName,
                updatedAt = now,
                syncStatus = SyncStatus.PENDING
            )
        }
        db.withTransaction {
            db.productDao().upsertAll(toSave)
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shopId, actorName, "CSV_IMPORT", "Imported ${toSave.size} products", now)
            )
        }
        return toSave.size
    }

    suspend fun completeSaleAtomic(
        shop: ShopEntity,
        branchName: String,
        cashierName: String,
        customer: CustomerEntity?,
        items: List<CartLine>,
        subtotalCents: Long,
        itemDiscountCents: Long,
        billDiscountCents: Long,
        billDiscountPercent: Double,
        taxCents: Long,
        grandTotalCents: Long,
        totalCostCents: Long,
        profitCents: Long,
        paymentMethod: String,
        cashPaidCents: Long,
        cardPaidCents: Long,
        bankPaidCents: Long,
        notes: String,
        exchangeRefInvoiceNumber: String = "",
        heldBillIdToDelete: String? = null
    ): Pair<SaleEntity, List<SaleItemEntity>> {
        require(items.isNotEmpty()) { "Cart is empty" }
        val now = System.currentTimeMillis()
        val tendered = cashPaidCents + cardPaidCents + bankPaidCents
        val paid = Money.paidTowardCents(tendered, grandTotalCents)
        val change = Money.changeCents(tendered, grandTotalCents)
        val credit = Money.creditDueCents(tendered, grandTotalCents)

        if (credit > 0L && customer == null) {
            error("Select a customer for credit or partial sales.")
        }
        if (credit > 0L && customer != null && customer.creditLimitCents > 0L) {
            if (customer.outstandingCents + credit > customer.creditLimitCents) {
                error("Credit limit exceeded (${Money.format(customer.creditLimitCents, shop.currency)}).")
            }
        }

        val status = when {
            credit >= grandTotalCents && grandTotalCents > 0L -> "CREDIT"
            credit > 0L -> "PARTIAL"
            else -> "COMPLETED"
        }

        lateinit var savedSale: SaleEntity
        lateinit var savedItems: List<SaleItemEntity>

        db.withTransaction {
            val freshShop = db.shopDao().getShop(shop.id) ?: shop
            val nextSeq = freshShop.lastBillNumber + 1L
            db.shopDao().incrementBillNumber(shop.id, now)
            val invNum = Money.generateInvoiceNumber(
                prefix = freshShop.invoicePrefix,
                sequence = nextSeq,
                epochMillis = now,
                timeZoneId = freshShop.timeZone
            )
            val saleId = id("sal")
            savedItems = items.map { line ->
                SaleItemEntity(
                    id = id("sli"), saleId = saleId, shopId = shop.id,
                    productId = line.productId, name = line.name, barcode = line.barcode, unit = line.unit,
                    qty = line.qty, purchasePriceCents = line.purchasePriceCents,
                    unitPriceCents = line.unitPriceCents, discountCents = line.discountCents,
                    totalCents = line.lineTotalCents
                )
            }
            val effectiveNotes = notes.trim().ifBlank {
                com.lankapos.app.core.SaleItemsCodec.encodeItemsToNote(savedItems)
            }
            savedSale = SaleEntity(
                id = saleId, shopId = shop.id, branchId = freshShop.activeBranchId, branchName = branchName,
                invoiceNumber = invNum, status = status,
                customerId = customer?.id.orEmpty(), customerName = customer?.name.orEmpty(),
                cashierName = cashierName,
                subtotalCents = subtotalCents, itemDiscountCents = itemDiscountCents,
                billDiscountCents = billDiscountCents, billDiscountPercent = billDiscountPercent,
                taxCents = taxCents, grandTotalCents = grandTotalCents,
                totalCostCents = totalCostCents, profitCents = profitCents,
                paymentMethod = paymentMethod,
                cashPaidCents = cashPaidCents, cardPaidCents = cardPaidCents, bankPaidCents = bankPaidCents,
                paidAmountCents = paid, creditAmountCents = credit, changeAmountCents = change,
                exchangeRefInvoiceNumber = exchangeRefInvoiceNumber, notes = effectiveNotes,
                createdAt = now, updatedAt = now, syncStatus = SyncStatus.PENDING
            )
            db.saleDao().insertSale(savedSale)
            db.saleDao().insertSaleItems(savedItems)

            // Record payments breakdown
            val netCash = (cashPaidCents - change).coerceAtLeast(0L)
            if (netCash > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "CUSTOMER", customer?.id.orEmpty(), "CASH", netCash, invNum, cashierName, now))
            if (cardPaidCents > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "CUSTOMER", customer?.id.orEmpty(), "CARD", cardPaidCents, invNum, cashierName, now))
            if (bankPaidCents > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "CUSTOMER", customer?.id.orEmpty(), "BANK", bankPaidCents, invNum, cashierName, now))

            // Decrement stock + log movements
            for (line in items) {
                if (line.productId.isBlank()) continue
                db.productDao().adjustStock(line.productId, -line.qty, line.qty, now)
                db.stockDao().insertMovement(
                    StockMovementEntity(
                        id = id("mov"), shopId = shop.id, branchId = freshShop.activeBranchId,
                        productId = line.productId, productName = line.name, type = "SALE",
                        qtyDelta = -line.qty, reason = "Sale $invNum", referenceId = saleId,
                        actorName = cashierName, createdAt = now
                    )
                )
            }

            // Update customer ledger
            if (customer != null) {
                db.partyDao().updateCustomerTotals(customer.id, grandTotalCents, paid, credit, now)
                if (credit > 0L) {
                    db.partyDao().insertLedger(
                        LedgerEntryEntity(
                            id = id("led"), shopId = shop.id, partyType = "CUSTOMER", partyId = customer.id,
                            partyName = customer.name, entryType = "SALE_CREDIT", amountCents = credit,
                            balanceAfterCents = customer.outstandingCents + credit, reference = invNum,
                            notes = "Credit sale", createdAt = now
                        )
                    )
                }
            }

            // Update open cash drawer session
            val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
            if (openShift != null && netCash > 0L) {
                db.expenseAndDrawerDao().upsertSession(openShift.copy(cashSalesCents = openShift.cashSalesCents + netCash))
            }

            if (!heldBillIdToDelete.isNullOrBlank()) {
                db.saleDao().deleteHeldBill(heldBillIdToDelete)
            }

            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, cashierName, "SALE", "$invNum • ${Money.format(grandTotalCents, shop.currency)} ($paymentMethod)", now)
            )
            db.auditAndSyncDao().enqueue(SyncRecordEntity(id("syn"), "sales", saleId, "UPSERT", createdAt = now))
        }
        return savedSale to savedItems
    }

    private suspend fun resolveProductIdForRestore(
        shopId: String,
        item: SaleItemEntity,
        cachedProducts: MutableList<ProductEntity>?
    ): Pair<String?, MutableList<ProductEntity>?> {
        if (item.productId.isNotBlank()) {
            val direct = db.productDao().getById(item.productId)
            if (direct != null && !direct.isDeleted) {
                return direct.id to cachedProducts
            }
        }
        val list = cachedProducts ?: db.productDao().getAllNow(shopId).toMutableList()
        val matched = com.lankapos.app.core.SaleItemsCodec.findMatchingProduct(item.name, item.barcode, list)
        return matched?.id to list
    }

    suspend fun returnSaleItemsAtomic(
        shop: ShopEntity,
        sale: SaleEntity,
        returnQtyByItemId: Map<String, Double>,
        reason: String,
        isExchange: Boolean,
        actorName: String
    ): Long {
        val now = System.currentTimeMillis()
        var refundTotal = 0L
        db.withTransaction {
            var items = db.saleDao().getSaleItems(sale.id)
            var cachedProds: MutableList<ProductEntity>? = null
            if (items.isEmpty() && sale.notes.isNotBlank()) {
                val prods = db.productDao().getAllNow(shop.id).toMutableList()
                cachedProds = prods
                val parsed = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
                    saleId = sale.id,
                    shopId = shop.id,
                    notes = sale.notes,
                    products = prods,
                    expectedSubtotalCents = sale.subtotalCents
                )
                if (parsed.isNotEmpty()) {
                    db.saleDao().insertSaleItems(parsed)
                    items = parsed
                }
            }
            for (item in items) {
                val remaining = (item.qty - item.returnedQty).coerceAtLeast(0.0)
                val rQty = (returnQtyByItemId[item.id] ?: 0.0).coerceIn(0.0, remaining)
                if (rQty <= 0.0001) continue
                val ratio = if (item.qty > 0.0) rQty / item.qty else 0.0
                val lineRefund = (item.totalCents * ratio).toLong()
                refundTotal += lineRefund
                db.saleDao().addReturnedQty(item.id, rQty)
                val (resolvedPid, nextCache) = resolveProductIdForRestore(shop.id, item, cachedProds)
                cachedProds = nextCache
                if (!resolvedPid.isNullOrBlank()) {
                    db.productDao().adjustStock(resolvedPid, rQty, -rQty, now)
                    db.stockDao().insertMovement(
                        StockMovementEntity(
                            id = id("mov"), shopId = shop.id, branchId = sale.branchId,
                            productId = resolvedPid, productName = item.name,
                            type = if (isExchange) "EXCHANGE" else "RETURN",
                            qtyDelta = rQty, reason = "${if (isExchange) "Exchange" else "Return"} ${sale.invoiceNumber}: $reason",
                            referenceId = sale.id, actorName = actorName, createdAt = now
                        )
                    )
                }
            }
            if (refundTotal <= 0L) return@withTransaction
            val newReturnedTotal = (sale.returnedTotalCents + refundTotal).coerceAtMost(sale.grandTotalCents)
            val newStatus = if (newReturnedTotal >= sale.grandTotalCents - 1L) "RETURNED" else "PARTIAL_RETURN"
            db.saleDao().updateSale(sale.copy(status = newStatus, returnedTotalCents = newReturnedTotal, updatedAt = now, syncStatus = SyncStatus.PENDING))
            db.saleDao().insertReturn(ReturnEntity(id("ret"), shop.id, sale.id, sale.invoiceNumber, refundTotal, isExchange, reason, actorName, now))

            if (sale.customerId.isNotBlank() && sale.creditAmountCents > 0L) {
                val reduceDue = refundTotal.coerceAtMost(sale.creditAmountCents)
                val cust = db.partyDao().getCustomer(sale.customerId)
                if (cust != null) {
                    db.partyDao().updateCustomerTotals(cust.id, 0L, 0L, -reduceDue, now)
                    db.partyDao().insertLedger(
                        LedgerEntryEntity(id("led"), shop.id, "CUSTOMER", cust.id, cust.name, "RETURN", reduceDue, (cust.outstandingCents - reduceDue).coerceAtLeast(0L), sale.invoiceNumber, reason, now)
                    )
                }
            }

            if (!isExchange) {
                val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (openShift != null) {
                    db.expenseAndDrawerDao().upsertSession(openShift.copy(refundCents = openShift.refundCents + refundTotal))
                    db.expenseAndDrawerDao().insertEntry(
                        CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "REFUND", refundTotal, "Refund ${sale.invoiceNumber}", actorName, now)
                    )
                }
            }
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, if (isExchange) "EXCHANGE" else "RETURN", "${sale.invoiceNumber} • ${Money.format(refundTotal, shop.currency)}", now)
            )
        }
        return refundTotal
    }

    suspend fun payCustomerDebtAtomic(shop: ShopEntity, customer: CustomerEntity, amountCents: Long, method: String, notes: String, actorName: String) {
        if (amountCents <= 0L) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.partyDao().updateCustomerTotals(customer.id, 0L, amountCents, -amountCents, now)
            val newBal = (customer.outstandingCents - amountCents).coerceAtLeast(0L)
            db.partyDao().insertLedger(
                LedgerEntryEntity(id("led"), shop.id, "CUSTOMER", customer.id, customer.name, "PAYMENT", amountCents, newBal, method, notes, now)
            )
            db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, "", "CUSTOMER", customer.id, method, amountCents, notes, actorName, now))
            if (method == "CASH") {
                val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (openShift != null) {
                    db.expenseAndDrawerDao().upsertSession(openShift.copy(cashInCents = openShift.cashInCents + amountCents))
                    db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "CASH_IN", amountCents, "Debt paid: ${customer.name}", actorName, now))
                }
            }
        }
    }

    suspend fun paySupplierDebtAtomic(shop: ShopEntity, supplier: SupplierEntity, amountCents: Long, method: String, notes: String, actorName: String) {
        if (amountCents <= 0L) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.partyDao().updateSupplierTotals(supplier.id, 0L, amountCents, -amountCents, now)
            // FIFO-settle open Purchase Order balances so PO Balance Due stays 100% synced with Supplier Due!
            var remaining = amountCents
            val unpaidPos = db.purchaseDao().getUnpaidPurchasesForSupplier(shop.id, supplier.id)
            for (po in unpaidPos) {
                if (remaining <= 0L) break
                val apply = remaining.coerceAtMost(po.outstandingCents)
                if (apply > 0L) {
                    db.purchaseDao().upsert(
                        po.copy(
                            paidCents = po.paidCents + apply,
                            outstandingCents = (po.outstandingCents - apply).coerceAtLeast(0L),
                            updatedAt = now,
                            syncStatus = SyncStatus.PENDING
                        )
                    )
                    remaining -= apply
                }
            }
            val newBal = (supplier.outstandingCents - amountCents).coerceAtLeast(0L)
            db.partyDao().insertLedger(
                LedgerEntryEntity(id("led"), shop.id, "SUPPLIER", supplier.id, supplier.name, "PAYMENT", amountCents, newBal, method, notes, now)
            )
            db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, "", "SUPPLIER", supplier.id, method, amountCents, notes, actorName, now))
            if (method == "CASH") {
                val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (openShift != null) {
                    db.expenseAndDrawerDao().upsertSession(openShift.copy(cashOutCents = openShift.cashOutCents + amountCents))
                    db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "CASH_OUT", amountCents, "Paid supplier: ${supplier.name}", actorName, now))
                }
            }
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, "SUPPLIER_PAY", "${supplier.name} • ${Money.format(amountCents, shop.currency)} ($method)", now)
            )
        }
    }

    suspend fun payPurchaseOrderAtomic(shop: ShopEntity, po: PurchaseEntity, amountCents: Long, method: String, notes: String, actorName: String) {
        val payAmt = amountCents.coerceIn(0L, po.outstandingCents)
        if (payAmt <= 0L) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.purchaseDao().upsert(
                po.copy(
                    paidCents = po.paidCents + payAmt,
                    outstandingCents = (po.outstandingCents - payAmt).coerceAtLeast(0L),
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            val sup = db.partyDao().getSupplier(po.supplierId)
            if (sup != null) {
                db.partyDao().updateSupplierTotals(sup.id, 0L, payAmt, -payAmt, now)
                val newBal = (sup.outstandingCents - payAmt).coerceAtLeast(0L)
                db.partyDao().insertLedger(
                    LedgerEntryEntity(id("led"), shop.id, "SUPPLIER", sup.id, sup.name, "PAYMENT", payAmt, newBal, po.purchaseNumber, notes.ifBlank { "Paid ${po.purchaseNumber}" }, now)
                )
            }
            db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, po.id, "SUPPLIER", po.supplierId, method, payAmt, notes.ifBlank { po.purchaseNumber }, actorName, now))
            if (method == "CASH") {
                val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (openShift != null) {
                    db.expenseAndDrawerDao().upsertSession(openShift.copy(cashOutCents = openShift.cashOutCents + payAmt))
                    db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "CASH_OUT", payAmt, "Paid ${po.purchaseNumber} (${po.supplierName})", actorName, now))
                }
            }
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, "PO_PAY", "${po.purchaseNumber} • ${Money.format(payAmt, shop.currency)} ($method)", now)
            )
        }
    }

    suspend fun cancelSaleAtomic(shop: ShopEntity, sale: SaleEntity, reason: String, actorName: String): Double {
        if (sale.status == "CANCELLED" || sale.status == "RETURNED") return 0.0
        val now = System.currentTimeMillis()
        var restoredTotalQty = 0.0
        db.withTransaction {
            var items = db.saleDao().getSaleItems(sale.id)
            var cachedProds: MutableList<ProductEntity>? = null
            if (items.isEmpty() && sale.notes.isNotBlank()) {
                val prods = db.productDao().getAllNow(shop.id).toMutableList()
                cachedProds = prods
                val parsed = com.lankapos.app.core.SaleItemsCodec.parseItemsFromNote(
                    saleId = sale.id,
                    shopId = shop.id,
                    notes = sale.notes,
                    products = prods,
                    expectedSubtotalCents = sale.subtotalCents
                )
                if (parsed.isNotEmpty()) {
                    db.saleDao().insertSaleItems(parsed)
                    items = parsed
                }
            }
            for (item in items) {
                val remaining = (item.qty - item.returnedQty).coerceAtLeast(0.0)
                if (remaining <= 0.0001) continue
                db.saleDao().addReturnedQty(item.id, remaining)
                val (resolvedPid, nextCache) = resolveProductIdForRestore(shop.id, item, cachedProds)
                cachedProds = nextCache
                if (!resolvedPid.isNullOrBlank()) {
                    db.productDao().adjustStock(resolvedPid, remaining, -remaining, now)
                    restoredTotalQty += remaining
                    db.stockDao().insertMovement(
                        StockMovementEntity(
                            id = id("mov"), shopId = shop.id, branchId = sale.branchId,
                            productId = resolvedPid, productName = item.name, type = "CANCEL",
                            qtyDelta = remaining, reason = "Cancelled ${sale.invoiceNumber}: $reason",
                            referenceId = sale.id, actorName = actorName, createdAt = now
                        )
                    )
                }
            }
            val refundCents = (sale.grandTotalCents - sale.returnedTotalCents).coerceAtLeast(0L)
            db.saleDao().updateSale(sale.copy(status = "CANCELLED", returnedTotalCents = sale.grandTotalCents, updatedAt = now, syncStatus = SyncStatus.PENDING))
            db.saleDao().insertReturn(ReturnEntity(id("ret"), shop.id, sale.id, sale.invoiceNumber, refundCents, false, "CANCELLED: $reason", actorName, now))
            if (sale.customerId.isNotBlank() && sale.creditAmountCents > 0L) {
                val reduceDue = refundCents.coerceAtMost(sale.creditAmountCents)
                val cust = db.partyDao().getCustomer(sale.customerId)
                if (cust != null) {
                    db.partyDao().updateCustomerTotals(cust.id, 0L, 0L, -reduceDue, now)
                    db.partyDao().insertLedger(
                        LedgerEntryEntity(id("led"), shop.id, "CUSTOMER", cust.id, cust.name, "CANCEL", reduceDue, (cust.outstandingCents - reduceDue).coerceAtLeast(0L), sale.invoiceNumber, reason, now)
                    )
                }
            }
            val netCashPaid = (sale.cashPaidCents - sale.changeAmountCents).coerceAtLeast(0L)
            if (netCashPaid > 0L) {
                val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (openShift != null) {
                    val drawerRefund = netCashPaid.coerceAtMost(refundCents)
                    db.expenseAndDrawerDao().upsertSession(openShift.copy(refundCents = openShift.refundCents + drawerRefund))
                    db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "REFUND", drawerRefund, "Cancelled ${sale.invoiceNumber}", actorName, now))
                }
            }
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, "SALE_CANCEL", "${sale.invoiceNumber} • $reason", now)
            )
        }
        return restoredTotalQty
    }

    suspend fun createPurchaseAtomic(
        shop: ShopEntity,
        supplier: SupplierEntity,
        items: List<Pair<ProductEntity, Pair<Double, Long>>>, // product to (qty, unitCostCents)
        paidCents: Long,
        receiveImmediately: Boolean,
        notes: String,
        actorName: String,
        purchaseDateMs: Long = System.currentTimeMillis()
    ) {
        val now = System.currentTimeMillis()
        val poTime = if (purchaseDateMs > 0L) purchaseDateMs else now
        val total = items.sumOf { Money.multiplyQtyCents(it.second.first, it.second.second) }
        val safePaid = paidCents.coerceIn(0L, total)
        val due = (total - safePaid).coerceAtLeast(0L)
        val poId = id("po")
        val poNum = "PO-${(now % 1_000_000L).toString().padStart(6, '0')}"
        db.withTransaction {
            db.purchaseDao().upsert(
                PurchaseEntity(
                    id = poId, shopId = shop.id, branchId = shop.activeBranchId, purchaseNumber = poNum,
                    supplierId = supplier.id, supplierName = supplier.name,
                    status = if (receiveImmediately) "CONFIRMED" else "ORDERED",
                    totalCents = total, paidCents = safePaid, outstandingCents = due,
                    notes = notes, createdAt = poTime, updatedAt = now
                )
            )
            db.purchaseDao().insertItems(
                items.map { (p, qAndC) ->
                    PurchaseItemEntity(id("poi"), poId, shop.id, p.id, p.name, qAndC.first, qAndC.second, Money.multiplyQtyCents(qAndC.first, qAndC.second))
                }
            )
            if (receiveImmediately) {
                items.forEach { (p, qAndC) ->
                    db.productDao().adjustStock(p.id, qAndC.first, 0.0, now)
                    if (qAndC.second > 0L && qAndC.second != p.purchasePriceCents) {
                        db.productDao().updatePurchasePrice(p.id, qAndC.second, now)
                    }
                    db.stockDao().insertMovement(
                        StockMovementEntity(id("mov"), shop.id, shop.activeBranchId, p.id, p.name, "PURCHASE", qAndC.first, poNum, poId, actorName, now)
                    )
                }
                db.partyDao().updateSupplierTotals(supplier.id, total, safePaid, due, now)
                if (safePaid > 0L) {
                    val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
                    if (openShift != null) {
                        db.expenseAndDrawerDao().upsertSession(openShift.copy(cashOutCents = openShift.cashOutCents + safePaid))
                        db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, openShift.id, "CASH_OUT", safePaid, "Purchase $poNum (${supplier.name})", actorName, now))
                    }
                }
            }
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, if (receiveImmediately) "PURCHASE_RECEIVED" else "PO_CREATED", "$poNum • ${supplier.name} • ${Money.format(total, shop.currency)}", now)
            )
        }
    }

    suspend fun receivePurchaseOrderAtomic(shop: ShopEntity, po: PurchaseEntity, actorName: String) {
        if (po.status == "CONFIRMED" || po.status == "RETURNED" || po.status == "CANCELLED") return
        val now = System.currentTimeMillis()
        db.withTransaction {
            val items = db.purchaseDao().getItems(po.id)
            items.forEach { item ->
                db.productDao().adjustStock(item.productId, item.qty, 0.0, now)
                if (item.unitCostCents > 0L) {
                    db.productDao().updatePurchasePrice(item.productId, item.unitCostCents, now)
                }
                db.stockDao().insertMovement(
                    StockMovementEntity(id("mov"), shop.id, po.branchId, item.productId, item.productName, "PURCHASE", item.qty, "Received ${po.purchaseNumber}", po.id, actorName, now)
                )
            }
            db.purchaseDao().upsert(po.copy(status = "CONFIRMED", updatedAt = now, syncStatus = SyncStatus.PENDING))
            db.partyDao().updateSupplierTotals(po.supplierId, po.totalCents, po.paidCents, po.outstandingCents, now)
            db.auditAndSyncDao().insertAudit(AuditLogEntity(id("aud"), shop.id, actorName, "PO_RECEIVED", po.purchaseNumber, now))
        }
    }

    suspend fun returnOrCancelPurchaseAtomic(shop: ShopEntity, po: PurchaseEntity, reason: String, actorName: String) {
        if (po.status == "RETURNED" || po.status == "CANCELLED") return
        val now = System.currentTimeMillis()
        val wasConfirmed = po.status == "CONFIRMED"
        val nextStatus = if (wasConfirmed) "RETURNED" else "CANCELLED"
        db.withTransaction {
            if (wasConfirmed) {
                val items = db.purchaseDao().getItems(po.id)
                items.forEach { item ->
                    if (item.productId.isNotBlank() && item.qty > 0.0) {
                        db.productDao().adjustStock(item.productId, -item.qty, 0.0, now)
                        db.stockDao().insertMovement(
                            StockMovementEntity(id("mov"), shop.id, po.branchId, item.productId, item.productName, "RETURN", -item.qty, "PO Return ${po.purchaseNumber}: $reason", po.id, actorName, now)
                        )
                    }
                }
                if (po.outstandingCents > 0L) {
                    val sup = db.partyDao().getSupplier(po.supplierId)
                    if (sup != null) {
                        db.partyDao().updateSupplierTotals(sup.id, 0L, 0L, -po.outstandingCents, now)
                        db.partyDao().insertLedger(
                            LedgerEntryEntity(id("led"), shop.id, "SUPPLIER", sup.id, sup.name, "RETURN", po.outstandingCents, (sup.outstandingCents - po.outstandingCents).coerceAtLeast(0L), po.purchaseNumber, reason, now)
                        )
                    }
                }
            }
            db.purchaseDao().upsert(
                po.copy(
                    status = nextStatus,
                    outstandingCents = 0L,
                    notes = listOf(po.notes, "$nextStatus: $reason").filter { it.isNotBlank() }.joinToString(" • "),
                    updatedAt = now,
                    syncStatus = SyncStatus.PENDING
                )
            )
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, actorName, "PO_$nextStatus", "${po.purchaseNumber} • ${po.supplierName} • $reason", now)
            )
        }
    }

    suspend fun addExpenseAtomic(shop: ShopEntity, category: String, description: String, amountCents: Long, deductFromDrawer: Boolean, actorName: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val expId = id("exp")
            db.expenseAndDrawerDao().insertExpense(
                ExpenseEntity(expId, shop.id, shop.activeBranchId, category, description, amountCents, deductFromDrawer, actorName, now)
            )
            if (deductFromDrawer) {
                val open = db.expenseAndDrawerDao().getOpenSession(shop.id)
                if (open != null) {
                    db.expenseAndDrawerDao().upsertSession(open.copy(cashOutCents = open.cashOutCents + amountCents))
                    db.expenseAndDrawerDao().insertEntry(CashDrawerEntryEntity(id("cde"), shop.id, open.id, "EXPENSE", amountCents, "$category: $description", actorName, now))
                }
            }
            db.auditAndSyncDao().insertAudit(AuditLogEntity(id("aud"), shop.id, actorName, "EXPENSE", "$category • ${Money.format(amountCents, shop.currency)}", now))
        }
    }

    suspend fun recordTransferAtomic(shop: ShopEntity, from: BranchEntity, to: BranchEntity, product: ProductEntity, qty: Double, notes: String, actorName: String) {
        require(from.id != to.id && qty > 0.0)
        val now = System.currentTimeMillis()
        val trId = id("trf")
        db.withTransaction {
            db.stockDao().insertTransfer(StockTransferEntity(trId, shop.id, from.id, from.name, to.id, to.name, product.id, product.name, qty, notes, actorName, now))
            db.stockDao().insertMovement(StockMovementEntity(id("mov"), shop.id, from.id, product.id, product.name, "TRANSFER_OUT", -qty, "To ${to.name}: $notes", trId, actorName, now))
            db.stockDao().insertMovement(StockMovementEntity(id("mov"), shop.id, to.id, product.id, product.name, "TRANSFER_IN", qty, "From ${from.name}: $notes", trId, actorName, now))
            db.auditAndSyncDao().insertAudit(AuditLogEntity(id("aud"), shop.id, actorName, "TRANSFER", "${product.name} ×$qty: ${from.name} → ${to.name}", now))
        }
    }

    /**
     * Records a Tuition/Academy class fee payment atomically AND creates a linked SaleEntity +
     * Cash Drawer entry so Today's Income, Reports, Cash-in-Hand & Thermal Receipts stay 100% in sync!
     */
    suspend fun recordTuitionFeePaymentAtomic(
        shop: ShopEntity,
        branchName: String,
        cashierName: String,
        student: TuitionStudentEntity,
        cls: TuitionClassEntity,
        monthKey: String,
        amountCents: Long,
        paymentMethod: String,
        note: String = ""
    ): Triple<TuitionFeePaymentEntity, SaleEntity, List<SaleItemEntity>> {
        val now = System.currentTimeMillis()
        val safeAmt = amountCents.coerceAtLeast(0L)
        val method = paymentMethod.uppercase().ifBlank { "CASH" }
        val monthLabel = com.lankapos.app.core.TuitionHelpers.formatMonthLabel(monthKey)

        lateinit var savedPayment: TuitionFeePaymentEntity
        lateinit var savedSale: SaleEntity
        lateinit var savedItems: List<SaleItemEntity>

        db.withTransaction {
            val freshShop = db.shopDao().getShop(shop.id) ?: shop
            val nextSeq = freshShop.lastBillNumber + 1L
            db.shopDao().incrementBillNumber(shop.id, now)
            val prefix = freshShop.invoicePrefix.ifBlank { "FEE" }
            val receiptNo = Money.generateInvoiceNumber(
                prefix = prefix,
                sequence = nextSeq,
                epochMillis = now,
                timeZoneId = freshShop.timeZone
            )

            val saleId = id("sal")
            val feeId = id("tfp")
            val itemLabel = "${cls.name} — $monthLabel Fee"
            val summaryNote = buildString {
                append("Student: ${student.name} (${student.studentCode})")
                if (cls.grade.isNotBlank()) append(" • ${cls.grade}")
                if (note.isNotBlank()) append(" • ${note.trim()}")
            }.take(950)

            val cashCents = if (method == "CASH") safeAmt else 0L
            val cardCents = if (method == "CARD") safeAmt else 0L
            val bankCents = if (method == "BANK") safeAmt else 0L

            savedSale = SaleEntity(
                id = saleId,
                shopId = shop.id,
                branchId = freshShop.activeBranchId,
                branchName = branchName,
                invoiceNumber = receiptNo,
                status = "COMPLETED",
                customerId = student.id,
                customerName = "${student.name} (${student.studentCode})",
                cashierName = cashierName,
                subtotalCents = safeAmt,
                itemDiscountCents = 0L,
                billDiscountCents = 0L,
                billDiscountPercent = 0.0,
                taxCents = 0L,
                grandTotalCents = safeAmt,
                totalCostCents = 0L,
                profitCents = safeAmt,
                paymentMethod = method,
                cashPaidCents = cashCents,
                cardPaidCents = cardCents,
                bankPaidCents = bankCents,
                paidAmountCents = safeAmt,
                creditAmountCents = 0L,
                changeAmountCents = 0L,
                exchangeRefInvoiceNumber = "",
                notes = summaryNote,
                createdAt = now,
                updatedAt = now,
                syncStatus = SyncStatus.PENDING
            )
            savedItems = listOf(
                SaleItemEntity(
                    id = id("sli"),
                    saleId = saleId,
                    shopId = shop.id,
                    productId = "",
                    name = itemLabel,
                    barcode = student.studentCode,
                    unit = "month",
                    qty = 1.0,
                    purchasePriceCents = 0L,
                    unitPriceCents = safeAmt,
                    discountCents = 0L,
                    totalCents = safeAmt
                )
            )

            db.saleDao().insertSale(savedSale)
            db.saleDao().insertSaleItems(savedItems)
            if (cashCents > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "STUDENT", student.id, "CASH", cashCents, receiptNo, cashierName, now))
            if (cardCents > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "STUDENT", student.id, "CARD", cardCents, receiptNo, cashierName, now))
            if (bankCents > 0L) db.saleDao().insertPayment(PaymentEntity(id("pay"), shop.id, saleId, "STUDENT", student.id, "BANK", bankCents, receiptNo, cashierName, now))

            val openShift = db.expenseAndDrawerDao().getOpenSession(shop.id)
            if (openShift != null && cashCents > 0L) {
                db.expenseAndDrawerDao().upsertSession(openShift.copy(cashSalesCents = openShift.cashSalesCents + cashCents))
            }

            savedPayment = TuitionFeePaymentEntity(
                id = feeId,
                shopId = shop.id,
                studentId = student.id,
                studentCode = student.studentCode,
                studentName = student.name,
                classId = cls.id,
                className = cls.name,
                monthKey = monthKey,
                amountCents = safeAmt,
                paymentMethod = method,
                receiptNumber = receiptNo,
                saleId = saleId,
                note = note.trim(),
                paidAt = now,
                syncStatus = SyncStatus.PENDING
            )
            db.tuitionDao().insertFeePayment(savedPayment)
            db.auditAndSyncDao().insertAudit(
                AuditLogEntity(id("aud"), shop.id, cashierName, "TUITION_FEE", "$receiptNo • ${student.name} • ${cls.name} ($monthLabel) • ${Money.format(safeAmt, shop.currency)}", now)
            )
            db.auditAndSyncDao().enqueue(SyncRecordEntity(id("syn"), "sales", saleId, "UPSERT", createdAt = now))
        }
        return Triple(savedPayment, savedSale, savedItems)
    }
}
