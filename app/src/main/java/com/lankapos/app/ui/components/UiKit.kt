package com.lankapos.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import android.graphics.Bitmap
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads a product/logo thumbnail off the main UI thread backed by MediaStoreHelper's LruCache.
 * Returns immediately on cache hit (zero flicker) and decodes downsampled RGB_565 on Dispatchers.IO otherwise.
 */
@Composable
fun rememberCachedBitmap(path: String, maxPx: Int = 180): Bitmap? {
    val cached = remember(path, maxPx) {
        if (path.isBlank()) null else MediaStoreHelper.getCachedBitmap(path, maxPx)
    }
    val loaded by produceState(initialValue = cached, key1 = path, key2 = maxPx) {
        if (path.isBlank()) {
            value = null
        } else if (value == null) {
            value = withContext(Dispatchers.IO) { MediaStoreHelper.loadBitmap(path, maxPx) }
        }
    }
    return loaded
}

data class PosDropdownOption(
    val value: String,
    val label: String = value,
    val subtitle: String = ""
)

/**
 * Clean, reliable dropdown selector with a clear ▼ arrow icon.
 * Opens a crisp white picker dialog with optional search & custom entry so it works smoothly
 * inside nested LazyColumns, bottom sheets, and full-screen forms without clipping.
 */
@Composable
fun PosDropdownField(
    label: String,
    selectedLabel: String,
    options: List<PosDropdownOption>,
    onSelect: (PosDropdownOption) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    allowCustom: Boolean = false,
    customHint: String = "Type new value",
    customValues: Set<String> = emptySet(),
    onAddCustomOption: ((String) -> Unit)? = null,
    onDeleteCustomOption: ((String) -> Unit)? = null,
    onOpenAddCustomDialog: (() -> Unit)? = null,
    isError: Boolean = false
) {
    val s = com.lankapos.app.i18n.LocalAppStrings.current
    val resolvedPlaceholder = placeholder.ifBlank { s.selectOption }
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = if (label.isNotBlank()) ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
            placeholder = { Text(resolvedPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                Icon(Icons.Default.ArrowDropDown, contentDescription = "Select $label", tint = InkMuted)
            },
            isError = isError,
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
        )
    }

    if (expanded) {
        var query by remember { mutableStateOf("") }
        val filtered = remember(options, query) {
            val q = query.trim()
            if (q.isEmpty()) options
            else options.filter { it.label.contains(q, true) || it.subtitle.contains(q, true) || it.value.contains(q, true) }
        }
        AlertDialog(
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(label.ifBlank { resolvedPlaceholder }, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onOpenAddCustomDialog != null) {
                        TextButton(
                            onClick = {
                                expanded = false
                                onOpenAddCustomDialog()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+ ${s.add}", color = BrandBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (options.size > 5 || allowCustom || onAddCustomOption != null) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(if (allowCustom || onAddCustomOption != null) "${s.search} / $customHint" else "${s.search}...") },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = InkSubtle, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (query.isNotEmpty()) {
                                { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, s.clear, modifier = Modifier.size(16.dp)) } }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val trimmedQ = query.trim()
                    if ((allowCustom || onAddCustomOption != null) && trimmedQ.isNotBlank() && options.none { it.label.equals(trimmedQ, true) || it.value.equals(trimmedQ, true) }) {
                        Surface(
                            onClick = {
                                onAddCustomOption?.invoke(trimmedQ)
                                onSelect(PosDropdownOption(trimmedQ, trimmedQ))
                                expanded = false
                            },
                            color = BrandBlueSoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BrandBlueTint),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "+ ${s.save} \"$trimmedQ\"",
                                color = BrandBlueDark,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        Text(s.noMatchingOptions, color = InkSubtle, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filtered, key = { "${it.value}_${it.label}" }) { opt ->
                                val isSelected = opt.label == selectedLabel || opt.value == selectedLabel
                                val isCustomItem = opt.value in customValues || opt.label in customValues
                                Surface(
                                    onClick = {
                                        onSelect(opt)
                                        expanded = false
                                    },
                                    color = if (isSelected) BrandBlueSoft else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                opt.label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) BrandBlueDark else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (opt.subtitle.isNotBlank()) {
                                                Text(opt.subtitle, style = MaterialTheme.typography.labelSmall, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (isCustomItem && onDeleteCustomOption != null) {
                                                IconButton(
                                                    onClick = { onDeleteCustomOption(opt.value) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Default.Close, s.delete, tint = InkSubtle, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                            if (isSelected) {
                                                Icon(Icons.Default.Check, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { expanded = false }) { Text(s.close) } }
        )
    }
}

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
        color = borderColor ?: MaterialTheme.colorScheme.outline.copy(alpha = 0.78f)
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

/** Balanced chip: neutral light-gray/outlined when unselected, BrandBlue accent strictly when selected. */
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
        color = if (selected) BrandBlue else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, if (selected) BrandBlue else MaterialTheme.colorScheme.outline),
        modifier = modifier.heightIn(min = 34.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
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

/** Neutral light-gray badge for metadata tags (Emp No, counts, secondary info). */
@Composable
fun NeutralBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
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
    val logoBmp = rememberCachedBitmap(if (shop.showLogo) shop.logoPath else "", maxPx = 240)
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
    val effectivePaperMm = remember(shop.paperWidthMm, shop.printerName, shop.printerAddress, shop.printerType) {
        com.lankapos.app.hardware.ThermalPrinter.resolveEffectiveReceiptWidthMm(shop)
    }

    val totalQty = remember(items) { items.sumOf { it.qty } }
    val paymentLabel = when (sale.paymentMethod.uppercase()) {
        "BANK" -> "LankaQR"
        "CASH" -> "Cash"
        "CARD" -> "Card"
        "CREDIT" -> "Credit"
        "SPLIT" -> "Split"
        else -> sale.paymentMethod
    }
    val isPaid = sale.creditAmountCents <= 0L
    val totalDisc = sale.itemDiscountCents + sale.billDiscountCents
    val footerText = when {
        shop.receiptFooter.isBlank() || shop.receiptFooter.trim() == "Thank you! Come again." ->
            "Thank you! Come again."
        else -> shop.receiptFooter
    }

    val shopTitle = shop.name.ifBlank { "My Shop" }
    val titleBonusSp = when {
        shopTitle.length > 26 -> 2.5f
        shopTitle.length > 18 -> 3.5f
        else -> 4.5f
    }
    val hasHeaderDetails = shop.headerNote.isNotBlank() ||
        (shop.showAddress && shop.address.isNotBlank()) ||
        (shop.showPhone && shop.phone.isNotBlank()) ||
        (shop.showBrn && shop.brn.isNotBlank()) ||
        (shop.showTin && shop.tin.isNotBlank())
    val topPadDp = when {
        logoBmp != null -> 18.dp
        !hasHeaderDetails -> 22.dp
        else -> 20.dp
    }

    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 4.dp,
        modifier = modifier
            .widthIn(max = if (effectivePaperMm >= 80) 360.dp else 320.dp)
            .fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Subtle crisp brand top accent strip
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(BrandBlue)
            )
            Column(
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = topPadDp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = headerHoriz) {
                    if (logoBmp != null) {
                        Image(
                            bitmap = logoBmp.asImageBitmap(),
                            contentDescription = "Shop Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .heightIn(max = logoHeightDp)
                                .fillMaxWidth(0.68f)
                                .clip(RoundedCornerShape(4.dp))
                                .padding(bottom = 6.dp)
                        )
                    }
                    Text(
                        text = shopTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (baseSp + titleBonusSp).sp,
                        color = Color(0xFF0F172A),
                        textAlign = headerAlign
                    )
                    if (shop.headerNote.isNotBlank()) {
                        Text(shop.headerNote, fontSize = (baseSp - 0.5f).sp, color = Color(0xFF334155), textAlign = headerAlign)
                    }
                    if (shop.showAddress && shop.address.isNotBlank()) {
                        Text(shop.address, fontSize = (baseSp - 0.5f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                    }
                    if (shop.showPhone && shop.phone.isNotBlank()) {
                        Text("Tel: ${shop.phone}", fontSize = (baseSp - 0.5f).sp, color = Color(0xFF475569), textAlign = headerAlign)
                    }
                    val regParts = buildList {
                        if (shop.showBrn && shop.brn.isNotBlank()) add("BRN: ${shop.brn}")
                        if (shop.showTin && shop.tin.isNotBlank()) add("TIN: ${shop.tin}")
                    }
                    if (regParts.isNotEmpty()) {
                        Text(regParts.joinToString("  •  "), fontSize = (baseSp - 1.5f).sp, color = Color(0xFF64748B), textAlign = headerAlign)
                    }
                }

                HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(vertical = 6.dp))

                // Two-column metadata header + crisp PAID / CREDIT badge
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("BILL", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                        Text("#${sale.invoiceNumber}", fontSize = (baseSp - 0.5f).sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                    }
                    Surface(
                        color = if (isPaid) Color(0xFFECFDF5) else Color(0xFFFEF2F2),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (isPaid) Color(0xFFA7F3D0) else Color(0xFFFECACA))
                    ) {
                        Text(
                            text = if (isPaid) "✓ PAID" else "CREDIT DUE",
                            color = if (isPaid) Color(0xFF047857) else Color(0xFFDC2626),
                            fontSize = (baseSp - 2f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (shop.showDateTime) {
                        Column(Modifier.weight(1f)) {
                            Text("DATE & TIME", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                            Text(Money.formatDateTime(sale.createdAt, shop.timeZone), fontSize = (baseSp - 0.5f).sp, fontFamily = FontFamily.Monospace, color = Color(0xFF0F172A))
                        }
                    } else if (shop.showCashier && sale.cashierName.isNotBlank()) {
                        Column(Modifier.weight(1f)) {
                            Text("CASHIER", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                            Text(sale.cashierName, fontSize = (baseSp - 0.5f).sp, fontWeight = FontWeight.Medium, color = Color(0xFF0F172A))
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("PAYMENT", fontSize = (baseSp - 2.5f).sp, color = Color(0xFF64748B), fontWeight = FontWeight.Bold)
                        Text(
                            if (shop.showCashier && sale.cashierName.isNotBlank() && shop.showDateTime) "$paymentLabel • ${sale.cashierName}" else paymentLabel,
                            fontSize = (baseSp - 0.5f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                    }
                }
                if (shop.showCustomer && sale.customerName.isNotBlank()) {
                    Text("Customer: ${sale.customerName}", fontSize = (baseSp - 0.5f).sp, fontWeight = FontWeight.Medium, color = Color(0xFF334155))
                }

                HorizontalDivider(color = Color(0xFFCBD5E1), modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ITEM", fontSize = (baseSp - 1.5f).sp, fontWeight = FontWeight.Bold, color = Color(0xFF475569))
                    Text("AMOUNT ($cur)", fontSize = (baseSp - 1.5f).sp, fontWeight = FontWeight.Bold, color = Color(0xFF475569))
                }
                HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(bottom = 2.dp))

                items.forEach { line ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.5.dp)) {
                        Text(line.name, fontSize = (baseSp + 0.5f).sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${Money.formatQty(line.qty)} ${if (line.unit != "pcs") line.unit + " " else ""}× ${Money.formatPlain(line.unitPriceCents)}" +
                                    if (shop.showDiscounts && line.discountCents > 0) " (-${Money.formatPlain(line.discountCents)})" else "",
                                fontSize = (baseSp - 1f).sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFF475569)
                            )
                            Text(
                                Money.formatPlain(line.totalCents),
                                fontSize = fontSizeSp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A)
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFF0F172A), thickness = 1.2.dp, modifier = Modifier.padding(vertical = 4.dp))
                if ((shop.showDiscounts && totalDisc > 0L) || sale.taxCents > 0L) {
                    ReceiptRow("Subtotal", Money.formatPlain(sale.subtotalCents), fontSizeSp)
                }
                if (shop.showDiscounts && totalDisc > 0L) {
                    ReceiptRow("Discount", "-${Money.formatPlain(totalDisc)}", fontSizeSp)
                }
                if (sale.taxCents > 0L) {
                    ReceiptRow("Tax (${shop.taxRate}%)", Money.formatPlain(sale.taxCents), fontSizeSp)
                }

                // Crisp highlighted TOTAL box so the final amount is unmistakable
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("TOTAL", fontSize = (baseSp + 3.5f).sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A))
                        Text(
                            Money.format(sale.grandTotalCents, cur),
                            fontSize = (baseSp + 4.5f).sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF0F172A)
                        )
                    }
                }

                if (shop.showPaymentBreakdown) {
                    Spacer(Modifier.height(2.dp))
                    if (sale.cashPaidCents > 0L) ReceiptRow("Cash tendered", Money.formatPlain(sale.cashPaidCents), fontSizeSp)
                    if (sale.cardPaidCents > 0L) ReceiptRow("Card paid", Money.formatPlain(sale.cardPaidCents), fontSizeSp)
                    if (sale.bankPaidCents > 0L) ReceiptRow("LankaQR / Bank", Money.formatPlain(sale.bankPaidCents), fontSizeSp)
                    if (sale.changeAmountCents > 0L) ReceiptRow("Change", Money.formatPlain(sale.changeAmountCents), (baseSp + 1.5f).sp, bold = true)
                    if (sale.creditAmountCents > 0L) ReceiptRow("Balance Due", Money.formatPlain(sale.creditAmountCents), (baseSp + 1.5f).sp, bold = true)
                }

                if (shop.showDiscounts && totalDisc > 0L) {
                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                    ) {
                        Text(
                            text = "★ You Saved ${Money.format(totalDisc, cur)} today!",
                            color = Color(0xFF047857),
                            fontSize = (baseSp - 0.5f).sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }

                DashedLine()
                Text(
                    text = "Items: ${items.size}  •  Qty: ${Money.formatQty(totalQty)}",
                    fontSize = (baseSp - 1f).sp,
                    color = Color(0xFF64748B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = footerText,
                    fontSize = (baseSp - 0.5f).sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF1E293B),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                )
                if (shop.showAppBranding) {
                    Text(
                        "Powered by BILLQIVA",
                        fontSize = 9.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                }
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
