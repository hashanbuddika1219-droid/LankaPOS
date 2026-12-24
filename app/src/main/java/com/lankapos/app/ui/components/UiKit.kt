package com.lankapos.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.ui.theme.*

@Composable
fun PosCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val border = BorderStroke(
        width = if (borderColor != null) 1.5.dp else 1.dp,
        color = borderColor ?: MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)
    )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            shadowElevation = 0.5.dp,
            modifier = modifier
        ) { Column(content = content) }
    } else {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            shadowElevation = 0.5.dp,
            modifier = modifier
        ) { Column(content = content) }
    }
}

/** Unified blue-tinted chip so ZERO random green Material3 defaults appear in the white/blue theme. */
@Composable
fun PosChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) BrandBlue else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) BrandBlue else MaterialTheme.colorScheme.outline),
        modifier = modifier.heightIn(min = 34.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun StatusBadge(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, shape = RoundedCornerShape(999.dp), modifier = modifier) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun TopBarHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                } else {
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun EmptyBox(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(60.dp).background(BrandBlueSoft, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(28.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkSubtle, textAlign = TextAlign.Center)
    }
}

/** Realistic thermal receipt live preview card reflecting every shop customization setting. */
@Composable
fun ReceiptPreviewCard(
    shop: ShopEntity,
    sale: SaleEntity,
    items: List<SaleItemEntity>,
    modifier: Modifier = Modifier
) {
    val logoBmp = remember(shop.logoPath, shop.showLogo) {
        if (shop.showLogo && shop.logoPath.isNotBlank()) MediaStoreHelper.loadBitmap(shop.logoPath) else null
    }
    val barcodeBmp = remember(sale.invoiceNumber, shop.showBarcode) {
        if (shop.showBarcode) BarcodeUtils.generateBarcodeBitmap(sale.invoiceNumber, 360, 68) else null
    }
    val baseSp = when (shop.receiptFontSize) {
        "COMPACT" -> 10f
        "LARGE" -> 13f
        else -> 11.5f
    }
    val fontSizeSp = baseSp.sp
    val logoHeightDp = when (shop.logoSize) {
        "SMALL" -> 36.dp
        "LARGE" -> 76.dp
        else -> 54.dp
    }
    val headerAlign = if (shop.headerAlign == "LEFT") TextAlign.Start else TextAlign.Center
    val headerHoriz = if (shop.headerAlign == "LEFT") Alignment.Start else Alignment.CenterHorizontally
    val cur = shop.currency

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 2.dp,
        modifier = modifier
            .widthIn(max = if (shop.paperWidthMm >= 80) 340.dp else 276.dp)
            .fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = headerHoriz) {
                if (logoBmp != null) {
                    Image(
                        bitmap = logoBmp.asImageBitmap(),
                        contentDescription = "Shop Logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .height(logoHeightDp)
                            .clip(RoundedCornerShape(4.dp))
                            .padding(bottom = 4.dp)
                    )
                }
                Text(
                    text = shop.name.ifBlank { "My Shop" },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (baseSp + 3f).sp,
                    color = Color(0xFF0F172A),
                    textAlign = headerAlign
                )
                if (shop.headerNote.isNotBlank()) {
                    Text(shop.headerNote, fontSize = (baseSp - 1f).sp, color = Color(0xFF334155), textAlign = headerAlign)
                }
                if (shop.showAddress && shop.address.isNotBlank()) {
                    Text(shop.address, fontSize = (baseSp - 1f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                }
                if (shop.showPhone && shop.phone.isNotBlank()) {
                    Text("Tel: ${shop.phone}", fontSize = (baseSp - 1f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                }
                val regParts = buildList {
                    if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
                    if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
                }
                if (regParts.isNotEmpty()) {
                    Text(regParts.joinToString("  "), fontSize = (baseSp - 1.5f).sp, color = Color(0xFF64748B), textAlign = headerAlign)
                }
            }

            DashedLine()
            Text("Inv: ${sale.invoiceNumber}", fontSize = (baseSp - 0.5f).sp, fontFamily = FontFamily.Monospace, color = Color.Black)
            if (shop.showDateTime) {
                Text("Date: ${Money.formatDateTime(sale.createdAt, shop.timeZone)}", fontSize = (baseSp - 1f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF334155))
            }
            if (shop.showCashier && sale.cashierName.isNotBlank()) {
                Text("Cashier: ${sale.cashierName}", fontSize = (baseSp - 1f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF334155))
            }
            if (shop.showCustomer && sale.customerName.isNotBlank()) {
                Text("Customer: ${sale.customerName}", fontSize = (baseSp - 1f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF334155))
            }
            DashedLine()

            items.forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(line.name, fontSize = fontSizeSp, fontWeight = FontWeight.Medium, color = Color.Black, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Money.formatPlain(line.totalCents), fontSize = fontSizeSp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = Color.Black)
                }
                Text(
                    "  ${Money.formatQty(line.qty)} ${line.unit} × ${Money.formatPlain(line.unitPriceCents)}" +
                        if (shop.showDiscounts && line.discountCents > 0) "  (-${Money.formatPlain(line.discountCents)})" else "",
                    fontSize = (baseSp - 1.5f).sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF475569)
                )
            }

            DashedLine()
            ReceiptRow("Subtotal", Money.format(sale.subtotalCents, cur), fontSizeSp)
            val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
            if (shop.showDiscounts && totalDisc > 0L) {
                ReceiptRow("Discount", "-${Money.format(totalDisc, cur)}", fontSizeSp)
            }
            if (sale.taxCents > 0L) {
                ReceiptRow("Tax (${shop.taxRate}%)", Money.format(sale.taxCents, cur), fontSizeSp)
            }
            ReceiptRow("TOTAL", Money.format(sale.grandTotalCents, cur), (baseSp + 1.5f).sp, bold = true)

            if (shop.showPaymentBreakdown) {
                DashedLine()
                if (sale.cashPaidCents > 0L) ReceiptRow("Cash", Money.format(sale.cashPaidCents, cur), (baseSp - 0.5f).sp)
                if (sale.cardPaidCents > 0L) ReceiptRow("Card", Money.format(sale.cardPaidCents, cur), (baseSp - 0.5f).sp)
                if (sale.bankPaidCents > 0L) ReceiptRow("Bank", Money.format(sale.bankPaidCents, cur), (baseSp - 0.5f).sp)
                if (sale.changeAmountCents > 0L) ReceiptRow("Change", Money.format(sale.changeAmountCents, cur), fontSizeSp, bold = true)
                if (sale.creditAmountCents > 0L) ReceiptRow("Balance Due", Money.format(sale.creditAmountCents, cur), fontSizeSp, bold = true)
            }

            if (barcodeBmp != null) {
                Spacer(Modifier.height(4.dp))
                Image(
                    bitmap = barcodeBmp.asImageBitmap(),
                    contentDescription = "Invoice Barcode",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                )
            }

            if (shop.receiptFooter.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(shop.receiptFooter, fontSize = (baseSp - 0.5f).sp, color = Color(0xFF334155), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (shop.showAppBranding) {
                Text("Powered by LankaPOS", fontSize = 9.sp, color = Color(0xFF94A3B8), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun ReceiptRow(left: String, right: String, size: androidx.compose.ui.unit.TextUnit, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left, fontSize = size, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal, fontFamily = FontFamily.Monospace, color = Color.Black)
        Text(right, fontSize = size, fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal, fontFamily = FontFamily.Monospace, color = Color.Black)
    }
}

@Composable
private fun DashedLine() {
    Text(
        "- - - - - - - - - - - - - - - - - - - - - - -",
        color = Color(0xFF94A3B8),
        fontSize = 9.sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}
