package com.lankapos.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CartState
import kotlinx.coroutines.launch

/**
 * Refined v1.2 Ultra-Fast POS screen:
 * - Single clean camera scan button (no duplicate icon inside search bar)
 * - Short unclipped search placeholder + keyboard Search/Enter barcode match
 * - Unified clean blue PosChip filters (no random green Material3 defaults)
 * - Compact 3-column-friendly product tiles (zero wasted blank whitespace!)
 *   showing wholesale prices cleanly when Wholesale mode is active
 * - Single-step QuickCheckoutSheet honoring autoPrint, with customer search & live receipt preview
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    categories: List<String>,
    customers: List<CustomerEntity>,
    heldBills: List<HeldBillEntity>,
    cart: CartState,
    isGridMode: Boolean,
    isCheckingOut: Boolean,
    canApplyDiscount: Boolean,
    onToggleGrid: () -> Unit,
    onOpenScanner: () -> Unit,
    onBarcodeEntered: (String) -> Unit,
    onAddProduct: (ProductEntity) -> Unit,
    onAddManualItem: (String, Long, Double) -> Unit,
    onUpdateQty: (Int, Double) -> Unit,
    onUpdateLine: (Int, Double, Long, Long) -> Unit,
    onSetCustomer: (CustomerEntity?) -> Unit,
    onToggleWholesale: () -> Unit,
    onSetBillDiscount: (Double, Boolean) -> Unit,
    onHoldBill: (String) -> Unit,
    onResumeBill: (HeldBillEntity) -> Unit,
    onDeleteHeldBill: (String) -> Unit,
    onClearCart: () -> Unit,
    onCompleteSale: (String, Long, Long, Long, String, Boolean, (SaleEntity, List<SaleItemEntity>) -> Unit) -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency

    var search by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf("All") }
    var visibleLimit by remember(search, selectedCat) { mutableIntStateOf(90) }
    var showCheckout by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showHeldDialog by remember { mutableStateOf(false) }
    var editLineIndex by remember { mutableIntStateOf(-1) }
    var completedPair by remember { mutableStateOf<Pair<SaleEntity, List<SaleItemEntity>>?>(null) }
    var showCompletedPreview by remember { mutableStateOf(false) }

    var hidBuffer by remember { mutableStateOf("") }
    var hidLastMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(cart.lines.isEmpty()) {
        if (cart.lines.isEmpty()) showCheckout = false
    }

    val qtyInCart = remember(cart.lines) {
        cart.lines.filter { it.productId.isNotBlank() }.groupBy { it.productId }.mapValues { it.value.sumOf { l -> l.qty } }
    }
    val filtered = remember(products, search, selectedCat) {
        val q = search.trim()
        products.filter { p ->
            val catOk = selectedCat == "All" || p.category == selectedCat
            val qOk = q.isEmpty() || p.name.contains(q, true) || p.barcode.contains(q, true) || p.sku.contains(q, true) || p.extraBarcodes.contains(q, true)
            catOk && qOk
        }
    }
    val visible = remember(filtered, visibleLimit) { filtered.take(visibleLimit) }
    val grandTotal = cart.grandTotalCents(shop)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { evt ->
                if (evt.type == KeyEventType.KeyDown) {
                    val now = System.currentTimeMillis()
                    if (now - hidLastMs > 400L) hidBuffer = ""
                    if (evt.key == Key.Enter || evt.key == Key.NumPadEnter) {
                        if (hidBuffer.length >= 4) {
                            onBarcodeEntered(hidBuffer); hidBuffer = ""; return@onPreviewKeyEvent true
                        }
                    } else {
                        val cp = evt.utf16CodePoint
                        if (cp in 32..126) { hidBuffer += cp.toChar(); hidLastMs = now }
                    }
                }
                false
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Crisp compact Search + Single Scan button top bar
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text(s.searchPosHint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue, modifier = Modifier.size(20.dp)) },
                            trailingIcon = if (search.isNotEmpty()) {
                                { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear", modifier = Modifier.size(18.dp)) } }
                            } else null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                val q = search.trim()
                                if (q.isNotEmpty()) {
                                    val exact = products.firstOrNull { it.barcode.equals(q, true) || it.sku.equals(q, true) }
                                    if (exact != null) {
                                        onAddProduct(exact)
                                        search = ""
                                    } else if (filtered.size == 1) {
                                        onAddProduct(filtered.first())
                                        search = ""
                                    } else if (q.length >= 4 && q.all { it.isDigit() }) {
                                        onBarcodeEntered(q)
                                        search = ""
                                    }
                                }
                            }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilledTonalIconButton(
                            onClick = onOpenScanner,
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = BrandBlueTint, contentColor = BrandBlue)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, "Scan Barcode", modifier = Modifier.size(22.dp))
                        }
                    }

                    // Unified crisp blue pills
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        item { PosChip(if (cart.wholesaleMode) s.wholesale else s.retail, cart.wholesaleMode, onToggleWholesale) }
                        item { PosChip("+ Quick", false, { showManualDialog = true }) }
                        if (heldBills.isNotEmpty()) {
                            item { PosChip("${s.heldBills} (${heldBills.size})", false, { showHeldDialog = true }) }
                        }
                        item {
                            IconButton(onClick = onToggleGrid, modifier = Modifier.size(34.dp)) {
                                Icon(if (isGridMode) Icons.Default.ViewAgenda else Icons.Default.GridView, "Toggle View", tint = InkMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                        items(categories, key = { "cat_$it" }) { cat ->
                            PosChip(cat, selectedCat == cat, { selectedCat = cat })
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))

            if (visible.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyBox(
                        icon = Icons.Default.PointOfSale,
                        title = "No items yet",
                        subtitle = if (products.isEmpty()) "Add items in Inventory or tap '+ Quick' to bill right away." else "Try another search or scan a barcode."
                    )
                }
            } else if (isGridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(visible, key = { it.id }) { p ->
                        val inCart = qtyInCart[p.id] ?: 0.0
                        CompactProductTile(p, cur, inCart, cart.wholesaleMode) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddProduct(p)
                        }
                    }
                    if (filtered.size > visible.size) {
                        item {
                            OutlinedButton(onClick = { visibleLimit += 90 }, modifier = Modifier.fillMaxWidth()) {
                                Text("+${filtered.size - visible.size}", fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(visible, key = { it.id }) { p ->
                        val inCart = qtyInCart[p.id] ?: 0.0
                        val displayPrice = if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                        PosCard(
                            borderColor = if (inCart > 0) BrandBlue else null,
                            onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onAddProduct(p) }
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                ProductAvatar(p, sizeDp = 40)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${Money.formatQty(p.stockQty)} ${p.unit}" + if (p.sku.isNotBlank()) " • ${p.sku}" else "",
                                        fontSize = 11.5.sp,
                                        color = if (p.stockQty <= 0) RoseDanger else if (p.stockQty <= p.minStock) AmberWarn else InkSubtle
                                    )
                                }
                                if (inCart > 0) {
                                    StatusBadge("×${Money.formatQty(inCart)}", Color.White, BrandBlue)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    "$cur ${Money.formatPlain(displayPrice)}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BrandBlue,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Checkout Bar
        if (cart.lines.isNotEmpty()) {
            Surface(
                color = BrandBlue,
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).clickable { showCheckout = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "${cart.itemCount} ${if (cart.itemCount == 1) "item" else "items"}" +
                                if (cart.exchangeCreditCents > 0L) " • Exch -${Money.formatPlain(cart.exchangeCreditCents)}" else "",
                            color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp
                        )
                        Text(
                            Money.format(grandTotal, cur), color = Color.White,
                            fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
                        )
                    }
                    Surface(color = EmeraldPay, shape = RoundedCornerShape(11.dp)) {
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.checkout.uppercase(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showCheckout && cart.lines.isNotEmpty()) {
        QuickCheckoutSheet(
            shop = shop, cart = cart, customers = customers, isCheckingOut = isCheckingOut,
            canApplyDiscount = canApplyDiscount, onDismiss = { showCheckout = false },
            onHold = { onHoldBill("Bill ${heldBills.size + 1}"); showCheckout = false },
            onClear = { onClearCart(); showCheckout = false },
            onSetCustomer = onSetCustomer, onSetBillDiscount = onSetBillDiscount,
            onUpdateQty = onUpdateQty, onEditLine = { editLineIndex = it },
            onPay = { method, cashC, cardC, bankC, notes, printNow ->
                onCompleteSale(method, cashC, cardC, bankC, notes, printNow) { sale, items ->
                    showCheckout = false
                    completedPair = sale to items
                }
            }
        )
    }

    if (editLineIndex in cart.lines.indices) {
        val line = cart.lines[editLineIndex]
        var qtyTxt by remember(editLineIndex) { mutableStateOf(Money.formatQty(line.qty)) }
        var priceTxt by remember(editLineIndex) { mutableStateOf(Money.formatInput(line.unitPriceCents)) }
        var discTxt by remember(editLineIndex) { mutableStateOf(Money.formatInput(line.discountCents)) }
        AlertDialog(
            onDismissRequest = { editLineIndex = -1 },
            title = { Text(line.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = qtyTxt, onValueChange = { qtyTxt = it }, label = { Text("Qty (${line.unit})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(value = priceTxt, onValueChange = { priceTxt = it }, label = { Text("Unit Price ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(value = discTxt, onValueChange = { discTxt = it }, label = { Text("Item Discount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            } },
            confirmButton = { Button(onClick = { onUpdateLine(editLineIndex, qtyTxt.toDoubleOrNull() ?: line.qty, Money.parseToCents(priceTxt), Money.parseToCents(discTxt)); editLineIndex = -1 }) { Text(s.save) } },
            dismissButton = { TextButton(onClick = { onUpdateQty(editLineIndex, 0.0); editLineIndex = -1 }) { Text(s.delete, color = RoseDanger) } }
        )
    }

    if (showManualDialog) {
        var name by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Add Quick Item") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name") }, singleLine = true)
                OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            } },
            confirmButton = { Button(enabled = name.isNotBlank() && Money.parseToCents(price) > 0L, onClick = { onAddManualItem(name, Money.parseToCents(price), qty.toDoubleOrNull() ?: 1.0); showManualDialog = false }) { Text(s.add) } },
            dismissButton = { TextButton(onClick = { showManualDialog = false }) { Text(s.cancel) } }
        )
    }

    if (showHeldDialog) {
        AlertDialog(
            onDismissRequest = { showHeldDialog = false },
            title = { Text(s.heldBills) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                heldBills.forEach { hb ->
                    PosCard(onClick = { onResumeBill(hb); showHeldDialog = false }) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(hb.label, fontWeight = FontWeight.Bold); Text(Money.format(hb.estimatedTotalCents, cur), fontSize = 11.sp, color = BrandBlue) }
                            IconButton(onClick = { onDeleteHeldBill(hb.id) }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                        }
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { showHeldDialog = false }) { Text(s.close) } }
        )
    }

    // Completed Sale Dialog with Preview, Print, PDF, and WhatsApp Share!
    completedPair?.let { (sale, items) ->
        AlertDialog(
            onDismissRequest = { completedPair = null; showCompletedPreview = false },
            icon = { Icon(Icons.Default.CheckCircle, null, tint = EmeraldPay, modifier = Modifier.size(40.dp)) },
            title = { Text(s.saleCompleted, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                ) {
                    Text(sale.invoiceNumber, color = BrandBlue, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(Money.format(sale.grandTotalCents, cur), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                    if (sale.changeAmountCents > 0L) StatusBadge("Change: ${Money.format(sale.changeAmountCents, cur)}", EmeraldPay, EmeraldBg)
                    if (sale.creditAmountCents > 0L) StatusBadge("Balance Due: ${Money.format(sale.creditAmountCents, cur)}", RoseDanger, RoseBg)
                    TextButton(onClick = { showCompletedPreview = !showCompletedPreview }) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (showCompletedPreview) "Hide Receipt Preview" else "View Receipt Preview", fontSize = 12.sp)
                    }
                    if (showCompletedPreview) {
                        ReceiptPreviewCard(shop = shop, sale = sale, items = items)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                ThermalPrinter.printReceipt(context, shop, sale, items)
                                    .onSuccess { onNotify(s.receiptPrinted) }
                                    .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                            }
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(Icons.Default.Print, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("Print", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = {
                            ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items).onFailure { onNotify("PDF failed") }
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("PDF", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = {
                            ReceiptAndReportExporter.shareReceiptText(context, shop, sale, items)
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(Icons.Default.Share, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text("Share", fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { completedPair = null; showCompletedPreview = false }, modifier = Modifier.fillMaxWidth()) { Text("Next Sale") } }
        )
    }
}

/**
 * Bold, full-fill compact 3-column POS tile: keeps the compact box size
 * while making product name and price large, crisp, and effortless to read during rush hour.
 */
@Composable
private fun CompactProductTile(p: ProductEntity, cur: String, inCartQty: Double, wholesaleMode: Boolean, onClick: () -> Unit) {
    val stockColor = when { p.stockQty <= 0.0 -> RoseDanger; p.stockQty <= p.minStock -> AmberWarn; else -> EmeraldPay }
    val stockBg = when { p.stockQty <= 0.0 -> RoseBg; p.stockQty <= p.minStock -> AmberBg; else -> EmeraldBg }
    val useWs = wholesaleMode && p.wholesalePriceCents > 0L
    val displayPrice = if (useWs) p.wholesalePriceCents else p.sellingPriceCents
    val priceText = if (displayPrice % 100L == 0L) "$cur ${displayPrice / 100L}" else "$cur ${Money.formatPlain(displayPrice)}"
    val priceFontSp = when {
        priceText.length <= 8 -> 16.5.sp
        priceText.length <= 10 -> 14.5.sp
        else -> 12.5.sp
    }
    val photoBmp = remember(p.imagePath) { if (p.imagePath.isNotBlank()) MediaStoreHelper.loadBitmap(p.imagePath) else null }

    PosCard(
        borderColor = if (inCartQty > 0.0) BrandBlue else null,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 104.dp)
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: optional real product photo + crisp stock/cart qty pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (photoBmp != null) {
                    Image(
                        bitmap = photoBmp.asImageBitmap(),
                        contentDescription = p.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp))
                    )
                } else {
                    Text(
                        text = if (useWs) "WS" else p.unit.take(4),
                        color = if (useWs) EmeraldPay else InkSubtle,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
                if (inCartQty > 0.0) {
                    Surface(color = BrandBlue, shape = CircleShape) {
                        Text(
                            "×${Money.formatQty(inCartQty)}",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Surface(color = stockBg, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            if (p.stockQty <= 0.0) "Out" else Money.formatQty(p.stockQty),
                            color = stockColor,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            // Center: Large bold product name filling tile cleanly
            Text(
                text = p.name,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            )

            // Bottom: Full-width bold price pill filling the bottom edge
            Surface(
                color = if (inCartQty > 0.0) BrandBlue else BrandBlueSoft,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = priceText,
                    fontSize = priceFontSp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (inCartQty > 0.0) Color.White else BrandBlueDark,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun ProductAvatar(p: ProductEntity, sizeDp: Int = 34) {
    val bmp = remember(p.imagePath) { if (p.imagePath.isNotBlank()) MediaStoreHelper.loadBitmap(p.imagePath) else null }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = p.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp))
        )
    } else {
        Box(
            modifier = Modifier.size(sizeDp.dp).background(BrandBlueSoft, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                p.name.trim().take(1).uppercase().ifBlank { "•" },
                color = BrandBlue,
                fontSize = (sizeDp * 0.42f).sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickCheckoutSheet(
    shop: ShopEntity,
    cart: CartState,
    customers: List<CustomerEntity>,
    isCheckingOut: Boolean,
    canApplyDiscount: Boolean,
    onDismiss: () -> Unit,
    onHold: () -> Unit,
    onClear: () -> Unit,
    onSetCustomer: (CustomerEntity?) -> Unit,
    onSetBillDiscount: (Double, Boolean) -> Unit,
    onUpdateQty: (Int, Double) -> Unit,
    onEditLine: (Int) -> Unit,
    onPay: (String, Long, Long, Long, String, Boolean) -> Unit
) {
    val s = LocalAppStrings.current
    val cur = shop.currency
    val total = cart.grandTotalCents(shop)
    var method by remember { mutableStateOf(shop.defaultPaymentMethod.ifBlank { "CASH" }) }
    var cashEdited by remember { mutableStateOf(false) }
    var cashStr by remember { mutableStateOf(if (method == "CASH") Money.formatInput(total) else "") }
    var cardStr by remember { mutableStateOf(if (method == "CARD") Money.formatInput(total) else "") }
    var bankStr by remember { mutableStateOf(if (method == "BANK") Money.formatInput(total) else "") }
    var notes by remember { mutableStateOf("") }
    var customerQuery by remember { mutableStateOf("") }
    var discStr by remember { mutableStateOf(if (cart.billDiscountRaw > 0.0) cart.billDiscountRaw.toString() else "") }
    var discPct by remember { mutableStateOf(cart.billDiscountIsPercent) }
    var showItems by remember { mutableStateOf(cart.lines.size <= 3) }

    LaunchedEffect(total, method) {
        if (!cashEdited) {
            when (method) {
                "CASH" -> cashStr = Money.formatInput(total)
                "CARD" -> cardStr = Money.formatInput(total)
                "BANK" -> bankStr = Money.formatInput(total)
                "CREDIT" -> { cashStr = ""; cardStr = ""; bankStr = "" }
            }
        }
    }

    val cashC = if (method == "CASH" || method == "SPLIT") Money.parseToCents(cashStr) else 0L
    val cardC = if (method == "CARD" || method == "SPLIT") Money.parseToCents(cardStr) else 0L
    val bankC = if (method == "BANK" || method == "SPLIT") Money.parseToCents(bankStr) else 0L
    val tendered = cashC + cardC + bankC
    val change = Money.changeCents(tendered, total)
    val due = Money.creditDueCents(tendered, total)
    val needsCustomer = due > 0L && cart.selectedCustomer == null
    val hasPrinter = shop.printerType != "NONE" && shop.printerAddress.isNotBlank()

    val filteredCustomers = remember(customers, customerQuery) {
        val q = customerQuery.trim()
        if (q.isEmpty()) customers.take(25)
        else customers.filter { it.name.contains(q, true) || it.phone.contains(q, true) }.take(25)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Checkout (${cart.itemCount})", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Row {
                    TextButton(onClick = onHold) { Text(s.holdBill) }
                    TextButton(onClick = onClear) { Text(s.clearCart, color = RoseDanger) }
                }
            }

            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(s.total, fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f))
                            if (cart.exchangeCreditCents > 0L) Text("Exchange -${Money.format(cart.exchangeCreditCents, cur)}", fontSize = 11.sp, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            Text("Profit: ${Money.format(cart.profitCents(), cur)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f))
                        }
                        Text(Money.format(total, cur), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CASH" to s.cash, "CARD" to s.card, "BANK" to s.bank, "CREDIT" to s.credit, "SPLIT" to s.split).forEach { (code, label) ->
                        item { PosChip(label, method == code, { method = code; cashEdited = false }) }
                    }
                }

                if (method == "CASH" || method == "SPLIT") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PosChip(s.exact, false, { cashEdited = true; cashStr = Money.formatInput(total) }) }
                        listOf(500L, 1000L, 2000L, 5000L, 10000L).forEach { note ->
                            item { PosChip(note.toString(), false, { cashEdited = true; cashStr = note.toString() }) }
                        }
                    }
                    OutlinedTextField(
                        value = cashStr,
                        onValueChange = { cashEdited = true; cashStr = it },
                        label = { Text("${s.cash} ${s.tendered} ($cur)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                    )
                }
                if (method == "CARD" || method == "SPLIT") {
                    OutlinedTextField(value = cardStr, onValueChange = { cashEdited = true; cardStr = it }, label = { Text("${s.card} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                }
                if (method == "BANK" || method == "SPLIT") {
                    OutlinedTextField(value = bankStr, onValueChange = { cashEdited = true; bankStr = it }, label = { Text("${s.bank} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                }

                if (change > 0L) {
                    Surface(color = EmeraldBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.change, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            Text(Money.format(change, cur), color = EmeraldPay, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                } else if (due > 0L) {
                    Surface(color = RoseBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.balanceDue, color = RoseDanger, fontWeight = FontWeight.Bold)
                            Text(Money.format(due, cur), color = RoseDanger, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                if (customers.isNotEmpty() || needsCustomer) {
                    Text(if (needsCustomer) "Select Customer (Required for Credit)*" else "Customer", fontSize = 12.sp, color = if (needsCustomer) RoseDanger else InkMuted, fontWeight = FontWeight.SemiBold)
                    if (customers.size > 6) {
                        OutlinedTextField(
                            value = customerQuery,
                            onValueChange = { customerQuery = it },
                            placeholder = { Text("Filter customer by name/phone", fontSize = 13.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { PosChip(s.walkIn, cart.selectedCustomer == null, { onSetCustomer(null) }) }
                        items(filteredCustomers, key = { it.id }) { c -> PosChip(c.name, cart.selectedCustomer?.id == c.id, { onSetCustomer(c) }) }
                    }
                }

                TextButton(onClick = { showItems = !showItems }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (showItems) "Hide items" else "Review ${cart.itemCount} items", color = BrandBlue, fontSize = 13.sp)
                }
                if (showItems) {
                    cart.lines.forEachIndexed { idx, line ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onEditLine(idx) }) {
                                Text(line.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${Money.formatPlain(line.unitPriceCents)} × ${Money.formatQty(line.qty)} ${line.unit}", fontSize = 11.sp, color = InkSubtle)
                            }
                            IconButton(onClick = { onUpdateQty(idx, line.qty - 1.0) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Remove, null, modifier = Modifier.size(16.dp)) }
                            Text(Money.formatPlain(line.lineTotalCents), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { onUpdateQty(idx, line.qty + 1.0) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }

                if (canApplyDiscount) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        PosChip(cur, !discPct, { discPct = false; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, false) })
                        PosChip("%", discPct, { discPct = true; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, true) })
                        OutlinedTextField(
                            value = discStr,
                            onValueChange = { discStr = it; onSetBillDiscount(it.toDoubleOrNull() ?: 0.0, discPct) },
                            label = { Text(s.discount) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Note (optional)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onPay(method, cashC, cardC, bankC, notes, shop.autoPrint && hasPrinter) },
                    enabled = !needsCustomer && !isCheckingOut,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.3f).height(52.dp)
                ) {
                    Text(
                        when {
                            isCheckingOut -> "Saving..."
                            shop.autoPrint && hasPrinter -> s.completeAndPrint
                            else -> s.completeSale
                        },
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                if (hasPrinter && !shop.autoPrint) {
                    Button(
                        onClick = { onPay(method, cashC, cardC, bankC, notes, true) },
                        enabled = !needsCustomer && !isCheckingOut,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Icon(Icons.Default.Print, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)); Text("Print", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
