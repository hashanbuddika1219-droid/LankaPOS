package com.lankapos.app.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lankapos.app.core.CsvCodec
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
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
        val file = File(cacheDir(context), "lankapos_inventory_${System.currentTimeMillis()}.csv")
        file.writeBytes(CsvCodec.exportExcelCsv(headers, rows))
        shareFile(context, file, "text/csv", "Export Inventory CSV / Excel").getOrThrow()
    }

    fun exportPdfReport(context: Context, title: String, subtitle: String, rows: List<Pair<String, String>>): Result<Unit> = runCatching {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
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
        val file = File(cacheDir(context), "lankapos_report_${System.currentTimeMillis()}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        shareFile(context, file, "application/pdf", "Share PDF Report").getOrThrow()
    }

    fun exportInvoicePdf(context: Context, shop: ShopEntity, sale: SaleEntity, items: List<SaleItemEntity>): Result<Unit> {
        val rows = buildList {
            if (shop.brn.isNotBlank()) add("BRN" to shop.brn)
            if (shop.tin.isNotBlank()) add("TIN" to shop.tin)
            add("Date" to Money.formatDateTime(sale.createdAt, shop.timeZone))
            add("Cashier" to sale.cashierName)
            if (sale.customerName.isNotBlank()) add("Customer" to sale.customerName)
            add("----------------" to "----------------")
            items.forEach { i ->
                add("${i.name} (${Money.formatQty(i.qty)} ${i.unit} × ${Money.formatPlain(i.unitPriceCents)})" to Money.format(i.totalCents, shop.currency))
            }
            add("----------------" to "----------------")
            add("Subtotal" to Money.format(sale.subtotalCents, shop.currency))
            val disc = sale.itemDiscountCents + sale.billDiscountCents
            if (disc > 0L) add("Discount" to "-${Money.format(disc, shop.currency)}")
            if (sale.taxCents > 0L) add("Tax" to Money.format(sale.taxCents, shop.currency))
            add("GRAND TOTAL" to Money.format(sale.grandTotalCents, shop.currency))
            add("Payment (${sale.paymentMethod})" to Money.format(sale.paidAmountCents, shop.currency))
            if (sale.changeAmountCents > 0L) add("Change" to Money.format(sale.changeAmountCents, shop.currency))
            if (sale.creditAmountCents > 0L) add("Balance Due" to Money.format(sale.creditAmountCents, shop.currency))
        }
        return exportPdfReport(context, "${shop.name} — ${sale.invoiceNumber}", shop.address.ifBlank { shop.phone }, rows)
    }

    suspend fun exportJsonBackup(context: Context, db: LankaPosDatabase, shopId: String): Result<Unit> = runCatching {
        val shop = db.shopDao().getShop(shopId)
        val products = db.productDao().getAllNow(shopId)
        val root = JSONObject().apply {
            put("app", "LankaPOS")
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("shopName", shop?.name ?: "")
            put("products", JSONArray().apply {
                products.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id); put("name", p.name); put("barcode", p.barcode); put("sku", p.sku)
                        put("category", p.category); put("brand", p.brand); put("unit", p.unit)
                        put("purchasePriceCents", p.purchasePriceCents); put("sellingPriceCents", p.sellingPriceCents)
                        put("wholesalePriceCents", p.wholesalePriceCents); put("stockQty", p.stockQty); put("minStock", p.minStock)
                    })
                }
            })
        }
        val file = File(cacheDir(context), "lankapos_backup_${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2), Charsets.UTF_8)
        shareFile(context, file, "application/json", "Save LankaPOS Backup").getOrThrow()
    }
}
