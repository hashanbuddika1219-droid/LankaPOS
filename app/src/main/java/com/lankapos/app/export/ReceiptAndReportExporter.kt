package com.lankapos.app.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ReceiptAndReportExporter {
    private fun cacheDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun shareFile(context: Context, file: File, mime: String, title: String): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareReceiptText(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> = runCatching {
        val cur = shop.currency
        val txt = buildString {
            appendLine("*${shop.name}*")
            if (shop.headerNote.isNotBlank()) appendLine(shop.headerNote)
            if (shop.showAddress && shop.address.isNotBlank()) appendLine(shop.address)
            if (shop.showPhone && shop.phone.isNotBlank()) appendLine("Tel: ${shop.phone}")
            appendLine("Invoice: ${sale.invoiceNumber}")
            if (shop.showDateTime) appendLine("Date: ${Money.formatDateTime(sale.createdAt, shop.timeZone)}")
            appendLine("------------------------")
            items.forEach {
                appendLine("${it.name} (${Money.formatQty(it.qty)} ${it.unit}) — ${Money.format(it.totalCents, cur)}")
            }
            appendLine("------------------------")
            appendLine("*TOTAL: ${Money.format(sale.grandTotalCents, cur)}*")
            if (sale.changeAmountCents > 0L) appendLine("Change: ${Money.format(sale.changeAmountCents, cur)}")
            if (sale.creditAmountCents > 0L) appendLine("Balance Due: ${Money.format(sale.creditAmountCents, cur)}")
            if (shop.receiptFooter.isNotBlank()) appendLine(shop.receiptFooter)
            if (shop.showAppBranding) appendLine("Powered by ZELVO")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, txt)
        }
        context.startActivity(Intent.createChooser(intent, "Share Receipt").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun exportInventoryExcelCsv(context: Context, products: List<ProductEntity>): Result<Unit> = runCatching {
        val headers = listOf("Name", "Barcode", "SKU", "Category", "Brand", "Purchase Price", "Selling Price", "Wholesale Price", "Stock", "Min Stock", "Unit", "Supplier")
        val rows = products.map {
            listOf(
                it.name, it.barcode, it.sku, it.category, it.brand,
                Money.formatPlain(it.purchasePriceCents), Money.formatPlain(it.sellingPriceCents),
                Money.formatPlain(it.wholesalePriceCents), Money.formatQty(it.stockQty),
                Money.formatQty(it.minStock), it.unit, it.supplierName
            )
        }
        val file = File(cacheDir(context), "zelvo_inventory_${System.currentTimeMillis()}.csv")
        file.writeBytes(CsvCodec.exportExcelCsv(headers, rows))
        shareFile(context, file, "text/csv", "Export Inventory CSV / Excel").getOrThrow()
    }

    fun exportPdfReport(context: Context, title: String, subtitle: String, rows: List<Pair<String, String>>): Result<Unit> = runCatching {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 18f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 11f }
        val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f }
        val pBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        var y = 48f
        c.drawText(title, 36f, y, pTitle); y += 20f
        c.drawText(subtitle, 36f, y, pSub); y += 24f
        c.drawLine(36f, y, 559f, y, pSub); y += 20f
        for ((label, value) in rows.take(36)) {
            c.drawText(label.take(48), 36f, y, pText)
            c.drawText(value.take(28), 559f, y, pBold)
            y += 19f
        }
        doc.finishPage(page)
        val file = File(cacheDir(context), "zelvo_report_${System.currentTimeMillis()}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Share PDF Report").getOrThrow()
    }

    fun exportInvoicePdf(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> = runCatching {
        val cur = shop.currency
        val pageW = 595
        val pageH = 842
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
        val c = page.canvas
        val align = if (shop.headerAlign == "LEFT") Paint.Align.LEFT else Paint.Align.CENTER
        val xHeader = if (shop.headerAlign == "LEFT") 40f else pageW / 2f
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D4ED8"); textSize = 20f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); textAlign = align }
        val pMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 11f; textAlign = align }
        val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11.5f }
        val pRight = Paint(pText).apply { textAlign = Paint.Align.RIGHT }
        val pBoldR = Paint(pRight).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        val pLine = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }
        var y = 40f

        if (shop.showLogo && shop.logoPath.isNotBlank()) {
            MediaStoreHelper.loadBitmapUncached(shop.logoPath)?.let { bmp ->
                val lh = when (shop.logoSize) { "SMALL" -> 48; "LARGE" -> 92; else -> 68 }
                val lw = ((bmp.width.toFloat() / bmp.height.coerceAtLeast(1)) * lh).toInt().coerceIn(48, 220)
                val left = if (shop.headerAlign == "LEFT") 40 else (pageW - lw) / 2
                c.drawBitmap(bmp, null, Rect(left, y.toInt(), left + lw, y.toInt() + lh), null)
                bmp.recycle()
                y += lh + 16f
            }
        }
        c.drawText(shop.name, xHeader, y, pTitle); y += 18f
        if (shop.headerNote.isNotBlank()) { c.drawText(shop.headerNote, xHeader, y, pMeta); y += 14f }
        if (shop.showAddress && shop.address.isNotBlank()) { c.drawText(shop.address, xHeader, y, pMeta); y += 14f }
        if (shop.showPhone && shop.phone.isNotBlank()) { c.drawText("Tel: ${shop.phone}", xHeader, y, pMeta); y += 14f }
        val reg = buildList {
            if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
            if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
        }.joinToString("  •  ")
        if (reg.isNotBlank()) { c.drawText(reg, xHeader, y, pMeta); y += 14f }
        y += 8f; c.drawLine(40f, y, 555f, y, pLine); y += 18f

        c.drawText("Invoice: ${sale.invoiceNumber}", 40f, y, pText)
        if (shop.showDateTime) c.drawText(Money.formatDateTime(sale.createdAt, shop.timeZone), 555f, y, pRight)
        y += 16f
        if (shop.showCashier) { c.drawText("Cashier: ${sale.cashierName}", 40f, y, pText); y += 16f }
        if (shop.showCustomer && sale.customerName.isNotBlank()) { c.drawText("Customer: ${sale.customerName}", 40f, y, pText); y += 16f }
        c.drawLine(40f, y, 555f, y, pLine); y += 18f

        items.take(28).forEach { it ->
            c.drawText("${it.name} (${Money.formatQty(it.qty)} ${it.unit} × ${Money.formatPlain(it.unitPriceCents)})".take(54), 40f, y, pText)
            c.drawText(Money.format(it.totalCents, cur), 555f, y, pBoldR)
            y += 18f
        }
        c.drawLine(40f, y, 555f, y, pLine); y += 20f
        c.drawText("Subtotal", 40f, y, pText); c.drawText(Money.format(sale.subtotalCents, cur), 555f, y, pRight); y += 16f
        val disc = sale.itemDiscountCents + sale.billDiscountCents
        if (shop.showDiscounts && disc > 0L) { c.drawText("Discount", 40f, y, pText); c.drawText("-${Money.format(disc, cur)}", 555f, y, pRight); y += 16f }
        if (sale.taxCents > 0L) { c.drawText("Tax (${shop.taxRate}%)", 40f, y, pText); c.drawText(Money.format(sale.taxCents, cur), 555f, y, pRight); y += 16f }
        val pTot = Paint(pBoldR).apply { textSize = 15f; color = Color.parseColor("#1D4ED8") }
        val pTotL = Paint(pText).apply { textSize = 15f; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
        c.drawText("GRAND TOTAL", 40f, y + 4f, pTotL); c.drawText(Money.format(sale.grandTotalCents, cur), 555f, y + 4f, pTot); y += 26f
        if (shop.showPaymentBreakdown) {
            c.drawText("Paid (${sale.paymentMethod})", 40f, y, pText); c.drawText(Money.format(sale.paidAmountCents, cur), 555f, y, pRight); y += 16f
            if (sale.changeAmountCents > 0L) { c.drawText("Change", 40f, y, pText); c.drawText(Money.format(sale.changeAmountCents, cur), 555f, y, pRight); y += 16f }
            if (sale.creditAmountCents > 0L) { c.drawText("Balance Due", 40f, y, pText); c.drawText(Money.format(sale.creditAmountCents, cur), 555f, y, pRight); y += 16f }
        }
        if (shop.showBarcode) {
            BarcodeUtils.generateBarcodeBitmap(sale.invoiceNumber, 260, 56)?.let { bar ->
                y += 10f
                c.drawBitmap(bar, (pageW - 260) / 2f, y, null)
                bar.recycle()
                y += 66f
            }
        }
        val pCenter = Paint(pMeta).apply { textAlign = Paint.Align.CENTER }
        if (shop.receiptFooter.isNotBlank()) { c.drawText(shop.receiptFooter, pageW / 2f, y + 8f, pCenter); y += 18f }
        if (shop.showAppBranding) c.drawText("Powered by ZELVO", pageW / 2f, y + 8f, pCenter)

        doc.finishPage(page)
        val file = File(cacheDir(context), "zelvo_inv_${sale.invoiceNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Share Invoice PDF").getOrThrow()
    }

    fun exportCustomerStatementPdf(context: Context, shop: ShopEntity, customer: CustomerEntity, ledger: List<LedgerEntryEntity>): Result<Unit> {
        val rows = buildList {
            add("Customer" to customer.name)
            if (customer.phone.isNotBlank()) add("Phone" to customer.phone)
            add("Total Purchases" to Money.format(customer.totalPurchasesCents, shop.currency))
            add("Total Paid" to Money.format(customer.totalPaidCents, shop.currency))
            add("Balance Due" to Money.format(customer.outstandingCents, shop.currency))
            add("----" to "----")
            ledger.take(28).forEach { e ->
                add("${Money.formatDate(e.createdAt)} • ${e.entryType}" to Money.format(e.amountCents, shop.currency))
            }
        }
        return exportPdfReport(context, "${shop.name} — Customer Statement", customer.name, rows)
    }

    suspend fun exportJsonBackup(context: Context, db: LankaPosDatabase, shopId: String): Result<Unit> = runCatching {
        val shop = db.shopDao().getShop(shopId)
        val products = db.productDao().getAllNow(shopId)
        val allCustomers = db.partyDao().observeCustomers(shopId).firstOrNull() ?: emptyList()
        val allSuppliers = db.partyDao().observeSuppliers(shopId).firstOrNull() ?: emptyList()
        val root = JSONObject().apply {
            put("app", "ZELVO"); put("version", 4); put("exportedAt", System.currentTimeMillis())
            put("shopName", shop?.name ?: "")
            if (shop != null) {
                put("shop", JSONObject().apply {
                    put("name", shop.name); put("businessType", shop.businessType)
                    put("address", shop.address); put("phone", shop.phone)
                    put("brn", shop.brn); put("tin", shop.tin)
                    put("invoicePrefix", shop.invoicePrefix); put("receiptFooter", shop.receiptFooter)
                    put("headerNote", shop.headerNote)
                })
            }
            put("products", JSONArray().apply {
                products.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id); put("name", p.name); put("barcode", p.barcode); put("sku", p.sku)
                        put("extraBarcodes", p.extraBarcodes); put("category", p.category); put("brand", p.brand); put("unit", p.unit)
                        put("purchasePriceCents", p.purchasePriceCents); put("sellingPriceCents", p.sellingPriceCents)
                        put("wholesalePriceCents", p.wholesalePriceCents); put("wholesaleMinQty", p.wholesaleMinQty)
                        put("stockQty", p.stockQty); put("minStock", p.minStock); put("supplierName", p.supplierName)
                    })
                }
            })
            put("customers", JSONArray().apply {
                allCustomers.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id); put("name", c.name); put("phone", c.phone); put("address", c.address)
                        put("creditLimitCents", c.creditLimitCents); put("discountPercent", c.discountPercent)
                        put("totalPurchasesCents", c.totalPurchasesCents); put("totalPaidCents", c.totalPaidCents)
                        put("outstandingCents", c.outstandingCents)
                    })
                }
            })
            put("suppliers", JSONArray().apply {
                allSuppliers.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("name", s.name); put("phone", s.phone); put("address", s.address)
                        put("totalPurchasedCents", s.totalPurchasedCents); put("totalPaidCents", s.totalPaidCents)
                        put("outstandingCents", s.outstandingCents)
                    })
                }
            })
        }
        val file = File(cacheDir(context), "zelvo_backup_${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2), Charsets.UTF_8)
        shareFile(context, file, "application/json", "Save ZELVO Backup").getOrThrow()
    }

    suspend fun importJsonBackup(rawJson: String, db: LankaPosDatabase, shopId: String): Result<String> = runCatching {
        val root = JSONObject(rawJson)
        val appTag = root.optString("app")
        require(appTag == "ZELVO" || appTag == "LankaPOS" || root.has("products")) { "Not a valid ZELVO backup JSON file." }
        val now = System.currentTimeMillis()
        var prodCount = 0; var custCount = 0; var supCount = 0

        root.optJSONObject("shop")?.let { so ->
            val cur = db.shopDao().getShop(shopId)
            if (cur != null) {
                db.shopDao().upsert(
                    cur.copy(
                        name = so.optString("name", cur.name).ifBlank { cur.name },
                        businessType = so.optString("businessType", cur.businessType),
                        address = so.optString("address", cur.address),
                        phone = so.optString("phone", cur.phone),
                        brn = so.optString("brn", cur.brn),
                        tin = so.optString("tin", cur.tin),
                        invoicePrefix = so.optString("invoicePrefix", cur.invoicePrefix).ifBlank { cur.invoicePrefix },
                        receiptFooter = so.optString("receiptFooter", cur.receiptFooter),
                        headerNote = so.optString("headerNote", cur.headerNote),
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
        }

        root.optJSONArray("products")?.let { arr ->
            val list = mutableListOf<ProductEntity>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                list.add(
                    ProductEntity(
                        id = o.optString("id").ifBlank { "prd_imp_${now}_$i" },
                        shopId = shopId,
                        name = name,
                        barcode = o.optString("barcode"),
                        sku = o.optString("sku"),
                        extraBarcodes = o.optString("extraBarcodes"),
                        category = o.optString("category", "General").ifBlank { "General" },
                        brand = o.optString("brand"),
                        unit = o.optString("unit", "pcs").ifBlank { "pcs" },
                        purchasePriceCents = o.optLong("purchasePriceCents", 0L).coerceAtLeast(0L),
                        sellingPriceCents = o.optLong("sellingPriceCents", 0L).coerceAtLeast(0L),
                        wholesalePriceCents = o.optLong("wholesalePriceCents", 0L).coerceAtLeast(0L),
                        wholesaleMinQty = o.optDouble("wholesaleMinQty", 0.0).coerceAtLeast(0.0),
                        stockQty = o.optDouble("stockQty", 0.0),
                        minStock = o.optDouble("minStock", 5.0).coerceAtLeast(0.0),
                        supplierName = o.optString("supplierName"),
                        updatedAt = now,
                        syncStatus = SyncStatus.PENDING
                    )
                )
            }
            if (list.isNotEmpty()) {
                db.productDao().upsertAll(list)
                prodCount = list.size
            }
        }

        root.optJSONArray("customers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                db.partyDao().upsertCustomer(
                    CustomerEntity(
                        id = o.optString("id").ifBlank { "cus_imp_${now}_$i" },
                        shopId = shopId, name = name, phone = o.optString("phone"), address = o.optString("address"),
                        creditLimitCents = o.optLong("creditLimitCents", 0L).coerceAtLeast(0L),
                        discountPercent = o.optDouble("discountPercent", 0.0).coerceIn(0.0, 100.0),
                        totalPurchasesCents = o.optLong("totalPurchasesCents", 0L).coerceAtLeast(0L),
                        totalPaidCents = o.optLong("totalPaidCents", 0L).coerceAtLeast(0L),
                        outstandingCents = o.optLong("outstandingCents", 0L).coerceAtLeast(0L),
                        updatedAt = now, syncStatus = SyncStatus.PENDING
                    )
                )
                custCount++
            }
        }

        root.optJSONArray("suppliers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isBlank()) continue
                db.partyDao().upsertSupplier(
                    SupplierEntity(
                        id = o.optString("id").ifBlank { "sup_imp_${now}_$i" },
                        shopId = shopId, name = name, phone = o.optString("phone"), address = o.optString("address"),
                        totalPurchasedCents = o.optLong("totalPurchasedCents", 0L).coerceAtLeast(0L),
                        totalPaidCents = o.optLong("totalPaidCents", 0L).coerceAtLeast(0L),
                        outstandingCents = o.optLong("outstandingCents", 0L).coerceAtLeast(0L),
                        updatedAt = now, syncStatus = SyncStatus.PENDING
                    )
                )
                supCount++
            }
        }
        "Restored $prodCount products, $custCount customers, $supCount suppliers"
    }
}
