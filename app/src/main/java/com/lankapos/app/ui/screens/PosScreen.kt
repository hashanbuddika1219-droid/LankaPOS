package com.lankapos.app.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.Money
import com.lankapos.app.data.CartLine
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CartState
import kotlinx.coroutines.launch

/**
 * ULTRA-FAST 1-TAP POS BILLING SCREEN built for rush-hour Sri Lankan retail:
 * - Instant search bar with embedded Camera Barcode Scanner icon
 * - Automatic external Bluetooth / USB HID barcode scanner keystroke interception
 * - Single tap on any product card adds +1 instantly with haptic click (no slow popups!)
 * - Clean sticky bottom checkout bar showing item count, live total, and big PAY button
 * - Single-step Quick Checkout Sheet with Exact / 500 / 1000 / 2000 / 5000 cash presets,
 *   giant green Change display, and 1-tap Pay & Print!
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
    var visibleLimit by remember(search, selectedCat) { mutableIntStateOf(60) }
    var showCheckout by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showHeldDialog by remember { mutableStateOf(false) }
    var editLineIndex by remember { mutableIntStateOf(-1) }
    var completedPair by remember { mutableStateOf<Pair<SaleEntity, List<SaleItemEntity>>?>(null) }

    // External Bluetooth / USB HID barcode buffer
    var hidBuffer by remember { mutableStateOf("") }
    var hidLastMs by remember { mutableLongStateOf(0L) }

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
                    val key = evt.key
                    if (key == Key.Enter || key == Key.NumPadEnter) {
                        if (hidBuffer.length >= 4) {
                            onBarcodeEntered(hidBuffer)
                            hidBuffer = ""
                            return@onPreviewKeyEvent true
                        }
                    } else {
                        val cp = evt.utf16CodePoint
                        if (cp in 32..126) {
                            hidBuffer += cp.toChar()
                            hidLastMs = now
                        }
                    }
                }
                false
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Crisp white Search + Scan top bar
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = { Text(s.searchPosHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                            trailingIcon = {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                                } else {
                                    IconButton(onClick = onOpenScanner) {
                                        Icon(Icons.Default.QrCodeScanner, s.scanBarcode, tint = BrandBlue)
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(
                            onClick = onOpenScanner,
                            modifier = Modifier.size(52.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = BrandBlueTint, contentColor = BrandBlue)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, "Camera Scan")
                        }
                    }

                    // Compact control chips row
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        item {
                            FilterChip(
                                selected = cart.wholesaleMode,
                                onClick = onToggleWholesale,
                                label = { Text(if (cart.wholesaleMode) s.wholesale else s.retail, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                        item {
                            AssistChip(onClick = { showManualDialog = true }, label = { Text("+ Quick Item") })
                        }
                        if (heldBills.isNotEmpty()) {
                            item {
                                AssistChip(onClick = { showHeldDialog = true }, label = { Text("${s.heldBills} (${heldBills.size})") })
                            }
                        }
                        item {
                            IconButton(onClick = onToggleGrid, modifier = Modifier.size(36.dp)) {
                                Icon(if (isGridMode) Icons.Default.ViewAgenda else Icons.Default.GridView, "Toggle View")
                            }
                        }
                        items(categories, key = { "cat_$it" }) { cat ->
                            FilterChip(
                                selected = selectedCat == cat,
                                onClick = { selectedCat = cat },
                                label = { Text(cat, maxLines = 1) }
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            // Fast Product Catalog
            if (visible.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyBox(
                        icon = Icons.Default.PointOfSale,
                        title = "No products found",
                        subtitle = if (products.isEmpty()) "Add items in Inventory or tap '+ Quick Item' to bill immediately." else "Try a different search or scan a barcode."
                    )
                }
            } else if (isGridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(visible, key = { it.id }) { p ->
                        val inCart = qtyInCart[p.id] ?: 0.0
                        ProductGridTile(p, cur, inCart) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddProduct(p)
                        }
                    }
                    if (filtered.size > visible.size) {
                        item {
                            OutlinedButton(onClick = { visibleLimit += 60 }, modifier = Modifier.fillMaxWidth()) {
                                Text("More (${visible.size}/${filtered.size})")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(visible, key = { it.id }) { p ->
                        val inCart = qtyInCart[p.id] ?: 0.0
                        PosCard(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddProduct(p)
                        }) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${Money.formatQty(p.stockQty)} ${p.unit} in stock", style = MaterialTheme.typography.labelSmall, color = if (p.stockQty <= 0) RoseDanger else InkSubtle)
                                }
                                if (inCart > 0) {
                                    StatusBadge("×${Money.formatQty(inCart)}", Color.White, BrandBlue)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(Money.format(p.sellingPriceCents, cur), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"), color = BrandBlue)
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom Checkout Bar (ALWAYS visible when cart has items!)
        if (cart.lines.isNotEmpty()) {
            Surface(
                color = BrandBlue,
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clickable { showCheckout = true }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "${cart.itemCount} ${if (cart.itemCount == 1) "item" else "items"}" +
                                if (cart.exchangeCreditCents > 0L) " • Exchange -${Money.formatPlain(cart.exchangeCreditCents)}" else "",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            Money.format(grandTotal, cur),
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum")
                        )
                    }
                    Surface(color = EmeraldPay, shape = RoundedCornerShape(12.dp)) {
                        Row(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.checkout.uppercase(), color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Default.ArrowForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    // Single-Step Fast Checkout Sheet
    if (showCheckout && cart.lines.isNotEmpty()) {
        QuickCheckoutSheet(
            shop = shop,
            cart = cart,
            customers = customers,
            isCheckingOut = isCheckingOut,
            canApplyDiscount = canApplyDiscount,
            onDismiss = { showCheckout = false },
            onHold = { onHoldBill("Bill ${heldBills.size + 1}"); showCheckout = false },
            onClear = { onClearCart(); showCheckout = false },
            onSetCustomer = onSetCustomer,
            onSetBillDiscount = onSetBillDiscount,
            onUpdateQty = onUpdateQty,
            onEditLine = { editLineIndex = it },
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
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = qtyTxt, onValueChange = { qtyTxt = it }, label = { Text("Qty (${line.unit})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = priceTxt, onValueChange = { priceTxt = it }, label = { Text("Unit Price ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = discTxt, onValueChange = { discTxt = it }, label = { Text("Item Discount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateLine(editLineIndex, qtyTxt.toDoubleOrNull() ?: line.qty, Money.parseToCents(priceTxt), Money.parseToCents(discTxt))
                    editLineIndex = -1
                }) { Text(s.save) }
            },
            dismissButton = {
                TextButton(onClick = { onUpdateQty(editLineIndex, 0.0); editLineIndex = -1 }) { Text(s.delete, color = RoseDanger) }
            }
        )
    }

    if (showManualDialog) {
        var name by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Add Quick Item") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name") }, singleLine = true)
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onAddManualItem(name, Money.parseToCents(price), qty.toDoubleOrNull() ?: 1.0)
                    showManualDialog = false
                }, enabled = name.isNotBlank() && Money.parseToCents(price) > 0L) { Text(s.add) }
            },
            dismissButton = { TextButton(onClick = { showManualDialog = false }) { Text(s.cancel) } }
        )
    }

    if (showHeldDialog) {
        AlertDialog(
            onDismissRequest = { showHeldDialog = false },
            title = { Text(s.heldBills) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    heldBills.forEach { hb ->
                        PosCard(onClick = { onResumeBill(hb); showHeldDialog = false }) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(hb.label, fontWeight = FontWeight.Bold)
                                    Text(Money.format(hb.estimatedTotalCents, cur), style = MaterialTheme.typography.labelSmall, color = BrandBlue)
                                }
                                IconButton(onClick = { onDeleteHeldBill(hb.id) }) { Icon(Icons.Default.DeleteOutline, "Delete", tint = RoseDanger) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHeldDialog = false }) { Text(s.close) } }
        )
    }

    // Sale Success + Print / PDF Share Dialog
    completedPair?.let { (sale, items) ->
        AlertDialog(
            onDismissRequest = { completedPair = null },
            icon = { Icon(Icons.Default.CheckCircle, null, tint = EmeraldPay, modifier = Modifier.size(44.dp)) },
            title = { Text(s.saleCompleted, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(sale.invoiceNumber, style = MaterialTheme.typography.titleMedium, color = BrandBlue)
                    Text(Money.format(sale.grandTotalCents, cur), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                    if (sale.changeAmountCents > 0L) {
                        StatusBadge("Change: ${Money.format(sale.changeAmountCents, cur)}", EmeraldPay, EmeraldBg)
                    }
                    if (sale.creditAmountCents > 0L) {
                        StatusBadge("Credit Due: ${Money.format(sale.creditAmountCents, cur)}", RoseDanger, RoseBg)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                ThermalPrinter.printReceipt(context, shop, sale, items)
                                    .onSuccess { onNotify(s.receiptPrinted) }
                                    .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                            }
                        }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Print")
                        }
                        OutlinedButton(onClick = {
                            ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items)
                                .onFailure { onNotify(it.localizedMessage ?: "PDF failed") }
                        }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF")
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { completedPair = null }, modifier = Modifier.fillMaxWidth()) { Text("Next Sale") }
            }
        )
    }
}

@Composable
private fun ProductGridTile(p: ProductEntity, cur: String, inCartQty: Double, onClick: () -> Unit) {
    PosCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    p.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    Money.format(p.sellingPriceCents, cur),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
                    color = BrandBlue,
                    maxLines = 1
                )
                Text(
                    "${Money.formatQty(p.stockQty)} ${p.unit}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (p.stockQty <= 0.0) RoseDanger else if (p.stockQty <= p.minStock) AmberWarn else InkSubtle
                )
            }
            if (inCartQty > 0.0) {
                Surface(
                    color = BrandBlue,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        Money.formatQty(inCartQty),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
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
    var cashStr by remember(total, method) { mutableStateOf(if (method == "CASH") Money.formatInput(total) else "") }
    var cardStr by remember(total, method) { mutableStateOf(if (method == "CARD") Money.formatInput(total) else "") }
    var bankStr by remember(total, method) { mutableStateOf(if (method == "BANK") Money.formatInput(total) else "") }
    var notes by remember { mutableStateOf("") }
    var discStr by remember { mutableStateOf(if (cart.billDiscountRaw > 0.0) cart.billDiscountRaw.toString() else "") }
    var discPct by remember { mutableStateOf(cart.billDiscountIsPercent) }
    var showItems by remember { mutableStateOf(cart.lines.size <= 3) }

    val cashC = if (method == "CASH" || method == "SPLIT") Money.parseToCents(cashStr) else 0L
    val cardC = if (method == "CARD" || method == "SPLIT") Money.parseToCents(cardStr) else 0L
    val bankC = if (method == "BANK" || method == "SPLIT") Money.parseToCents(bankStr) else 0L
    val tendered = cashC + cardC + bankC
    val change = Money.changeCents(tendered, total)
    val due = Money.creditDueCents(tendered, total)
    val needsCustomer = due > 0L && cart.selectedCustomer == null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Checkout (${cart.itemCount} items)", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                Row {
                    TextButton(onClick = onHold) { Text(s.holdBill) }
                    TextButton(onClick = onClear) { Text(s.clearCart, color = RoseDanger) }
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Big crisp Total banner
                Surface(color = BrandBlueSoft, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(s.total, style = MaterialTheme.typography.labelLarge, color = InkMuted)
                            if (cart.exchangeCreditCents > 0L) {
                                Text("Exchange credit -${Money.format(cart.exchangeCreditCents, cur)}", style = MaterialTheme.typography.labelSmall, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(Money.format(total, cur), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"), color = BrandBlue)
                    }
                }

                // 1-tap Payment Method pills
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("CASH" to s.cash, "CARD" to s.card, "BANK" to s.bank, "CREDIT" to s.credit, "SPLIT" to s.split).forEach { (code, label) ->
                        item {
                            FilterChip(selected = method == code, onClick = { method = code }, label = { Text(label, fontWeight = FontWeight.Bold) })
                        }
                    }
                }

                // Cash Presets + Big Received Input
                if (method == "CASH" || method == "SPLIT") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { AssistChip(onClick = { cashStr = Money.formatInput(total) }, label = { Text(s.exact) }) }
                        listOf(500L, 1000L, 2000L, 5000L, 10000L).forEach { note ->
                            item {
                                AssistChip(onClick = { cashStr = note.toString() }, label = { Text(note.toString()) })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = cashStr,
                        onValueChange = { cashStr = it },
                        label = { Text("${s.cash} ${s.tendered} ($cur)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (method == "CARD" || method == "SPLIT") {
                    OutlinedTextField(value = cardStr, onValueChange = { cardStr = it }, label = { Text("${s.card} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (method == "BANK" || method == "SPLIT") {
                    OutlinedTextField(value = bankStr, onValueChange = { bankStr = it }, label = { Text("${s.bank} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }

                // Giant live Change / Balance Due readout
                if (change > 0L) {
                    Surface(color = EmeraldBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.change, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            Text(Money.format(change, cur), color = EmeraldPay, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                        }
                    }
                } else if (due > 0L) {
                    Surface(color = RoseBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.balanceDue, color = RoseDanger, fontWeight = FontWeight.Bold)
                            Text(Money.format(due, cur), color = RoseDanger, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                        }
                    }
                }

                // Customer quick selector (required for credit/partial)
                if (customers.isNotEmpty() || needsCustomer) {
                    Text(if (needsCustomer) "Select Customer (Required for Credit)*" else "Customer", style = MaterialTheme.typography.labelLarge, color = if (needsCustomer) RoseDanger else InkMuted)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = cart.selectedCustomer == null, onClick = { onSetCustomer(null) }, label = { Text(s.walkIn) }) }
                        items(customers.take(20), key = { it.id }) { c ->
                            FilterChip(selected = cart.selectedCustomer?.id == c.id, onClick = { onSetCustomer(c) }, label = { Text(c.name) })
                        }
                    }
                }

                // Expandable Bill Items List
                TextButton(onClick = { showItems = !showItems }) {
                    Text(if (showItems) "Hide items" else "Review ${cart.itemCount} items", color = BrandBlue)
                }
                if (showItems) {
                    cart.lines.forEachIndexed { idx, line ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onEditLine(idx) }) {
                                Text(line.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${Money.formatPlain(line.unitPriceCents)} × ${Money.formatQty(line.qty)} ${line.unit}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                            }
                            IconButton(onClick = { onUpdateQty(idx, line.qty - 1.0) }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Remove, null) }
                            Text(Money.formatPlain(line.lineTotalCents), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                            IconButton(onClick = { onUpdateQty(idx, line.qty + 1.0) }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Add, null) }
                        }
                    }
                }

                // Discount + Note
                if (canApplyDiscount) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !discPct, onClick = { discPct = false; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, false) }, label = { Text(cur) })
                        FilterChip(selected = discPct, onClick = { discPct = true; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, true) }, label = { Text("%") })
                        OutlinedTextField(
                            value = discStr,
                            onValueChange = { discStr = it; onSetBillDiscount(it.toDoubleOrNull() ?: 0.0, discPct) },
                            label = { Text(s.discount) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onPay(method, cashC, cardC, bankC, notes, false) },
                    enabled = !needsCustomer && !isCheckingOut,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                    modifier = Modifier.weight(1.3f).height(54.dp)
                ) {
                    Text(if (isCheckingOut) "Saving..." else s.completeSale, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold))
                }
                if (shop.printerType != "NONE" && shop.printerAddress.isNotBlank()) {
                    Button(
                        onClick = { onPay(method, cashC, cardC, bankC, notes, true) },
                        enabled = !needsCustomer && !isCheckingOut,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) {
                        Icon(Icons.Default.Print, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Print", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
