package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Backspace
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lankapos.app.core.Money
import com.lankapos.app.core.UnitUtils
import com.lankapos.app.data.CartLine
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.EmbeddedBarcodeScanner
import com.lankapos.app.hardware.PrinterWorkMode
import com.lankapos.app.hardware.ScannerFeedbackBanner
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CartState
import com.lankapos.app.ui.viewmodel.LastScanFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * BILLQIVA v1.8.0 Flagship POS Screen:
 * 1. Split-Screen Live Scan & Current Active Order (top compact live QR/Barcode camera with
 *    loud crisp Tick sound + strict 2.0s anti-double-scan cooldown, crisp rounded Active Order
 *    sheet underneath with ⭐ Pinned Fast-Access strip, big item cards, − / qty tap / + controls)
 * 2. 1-Tap switch to full Catalog Browse mode with ⭐ Star-Pin buttons & ★ Pinned filter
 * 3. Dedicated full-screen Payment Settlement screen (Cash / LankaQR / Card / Credit / Split)
 * 4. Dedicated full-screen Receipt Preview screen (instant print + 1-tap Receipt/Label switch, share, PDF, and New Sale)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    pinnedProducts: List<ProductEntity>,
    totalMatches: Int,
    totalCatalogCount: Int,
    search: String,
    selectedCat: String,
    categories: List<String>,
    customers: List<CustomerEntity>,
    heldBills: List<HeldBillEntity>,
    cart: CartState,
    isGridMode: Boolean,
    scanMode: Boolean,
    lastScanFeedback: LastScanFeedback?,
    isCheckingOut: Boolean,
    canApplyDiscount: Boolean,
    printerWorkMode: PrinterWorkMode = PrinterWorkMode.AUTO,
    onTogglePrinterMode: () -> Unit = {},
    onSetScanMode: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onFindByBarcode: suspend (String) -> ProductEntity?,
    onToggleGrid: () -> Unit,
    onToggleFavorite: (ProductEntity) -> Unit,
    onBarcodeScannedLive: (String) -> Unit,
    onBarcodeEntered: (String) -> Unit,
    onAddUnknownBarcode: (String) -> Unit,
    onAddProduct: (ProductEntity, Double) -> Unit,
    onSetProductLine: (ProductEntity, Double, Long?, Long) -> Unit = { p, q, _, _ -> onAddProduct(p, q) },
    onAddManualItem: (String, Long, Double, String) -> Unit,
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

    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val activeOrderState = rememberLazyListState()

    var showCheckout by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showHeldDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var isPrintingReceipt by remember { mutableStateOf(false) }
    var bulkEntryMode by remember { mutableStateOf(false) }
    var bulkModalProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var editLineIndex by remember { mutableIntStateOf(-1) }
    var quickQtyLineIndex by remember { mutableIntStateOf(-1) }
    var unitPickerProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var completedPair by remember { mutableStateOf<Pair<SaleEntity, List<SaleItemEntity>>?>(null) }
    var highlightedProductId by remember { mutableStateOf<String?>(null) }

    var hidBuffer by remember { mutableStateOf("") }
    var hidLastMs by remember { mutableLongStateOf(0L) }

    fun onTileTapped(p: ProductEntity) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (bulkEntryMode) {
            bulkModalProduct = p
        } else if (UnitUtils.isMeasurableUnit(p.unit)) {
            unitPickerProduct = p
        } else {
            onAddProduct(p, 1.0)
        }
    }

    LaunchedEffect(cart.lines.isEmpty()) {
        if (cart.lines.isEmpty()) showCheckout = false
    }

    // Auto-scroll and briefly highlight whichever item was JUST scanned so cashier sees it instantly!
    LaunchedEffect(lastScanFeedback?.timestampMs) {
        val fb = lastScanFeedback ?: return@LaunchedEffect
        if (fb.found && !fb.productId.isNullOrBlank()) {
            highlightedProductId = fb.productId
            val idx = cart.lines.indexOfFirst { it.productId == fb.productId }
            if (idx >= 0) {
                runCatching { activeOrderState.animateScrollToItem(idx) }
            }
            delay(2800L)
            if (highlightedProductId == fb.productId) {
                highlightedProductId = null
            }
        }
    }

    // Automatic infinite scroll trigger for both Grid and List modes in Catalog view
    val shouldLoadMoreGrid by remember(products.size, totalMatches) {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            products.size < totalMatches && last >= products.size - 12
        }
    }
    LaunchedEffect(shouldLoadMoreGrid) {
        if (shouldLoadMoreGrid) onLoadMore()
    }
    val shouldLoadMoreList by remember(products.size, totalMatches) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            products.size < totalMatches && last >= products.size - 10
        }
    }
    LaunchedEffect(shouldLoadMoreList) {
        if (shouldLoadMoreList) onLoadMore()
    }

    val qtyInCart = remember(cart.lines) {
        cart.lines.filter { it.productId.isNotBlank() }.groupBy { it.productId }.mapValues { it.value.sumOf { l -> l.qty } }
    }
    val discInCart = remember(cart.lines) {
        cart.lines.filter { it.productId.isNotBlank() }.groupBy { it.productId }.mapValues { it.value.sumOf { l -> l.discountCents } }
    }
    val grandTotal = cart.grandTotalCents(shop)
    val scannerPaused = showCheckout || completedPair != null || showManualDialog || showHeldDialog || showClearConfirm || editLineIndex >= 0 || quickQtyLineIndex >= 0 || unitPickerProduct != null || bulkModalProduct != null

    val scannerBanner = remember(lastScanFeedback, cur) {
        lastScanFeedback?.let { fb ->
            if (fb.found && !fb.productName.isNullOrBlank()) {
                ScannerFeedbackBanner(
                    barcode = fb.barcode,
                    title = fb.productName,
                    subtitle = "${Money.format(fb.unitPriceCents, cur)} (×${Money.formatQty(fb.qtyInCart)})",
                    found = true,
                    timestampMs = fb.timestampMs
                )
            } else {
                ScannerFeedbackBanner(
                    barcode = fb.barcode,
                    title = "Not found: ${fb.barcode}",
                    subtitle = "",
                    found = false,
                    timestampMs = fb.timestampMs
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (scanMode) Color(0xFF090D16) else MaterialTheme.colorScheme.background)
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
        if (scanMode) {
            // =========================================================================
            // SPLIT-SCREEN LIVE SCANNER (TOP) + CURRENT ACTIVE ORDER (BOTTOM)
            // =========================================================================
            Column(modifier = Modifier.fillMaxSize()) {
                EmbeddedBarcodeScanner(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.35f)
                        .heightIn(min = 190.dp, max = 270.dp),
                    isPaused = scannerPaused,
                    feedback = scannerBanner,
                    onBarcodeDetected = onBarcodeScannedLive,
                    onOpenCatalog = { onSetScanMode(false) },
                    onAddUnknownBarcode = onAddUnknownBarcode
                )

                // Crisp White Rounded-Top Active Order Sheet
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.65f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp)
                    ) {
                        // Subtle sheet handle pill
                        Box(
                            modifier = Modifier
                                .padding(top = 10.dp, bottom = 6.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.outline)
                                .align(Alignment.CenterHorizontally)
                        )

                        // Header: Current Active Order + Item count + Quick actions
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Current Active Order",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (cart.lines.isEmpty()) "Ready to scan items"
                                    else "${cart.itemCount} ${if (cart.itemCount == 1) "item" else "items"}  •  Qty ${Money.formatQty(cart.lines.sumOf { it.qty })}",
                                    fontSize = 12.5.sp,
                                    color = InkSubtle,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (heldBills.isNotEmpty()) {
                                    Surface(
                                        color = BrandBlueSoft,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier.clickable { showHeldDialog = true }
                                    ) {
                                        Text(
                                            "Held (${heldBills.size})",
                                            color = BrandBlue,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { showManualDialog = true },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Default.AddCircleOutline, "Quick Item", tint = BrandBlue, modifier = Modifier.size(22.dp))
                                }
                                IconButton(
                                    onClick = { onSetScanMode(false) },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Default.Search, "Browse Catalog", tint = InkMuted, modifier = Modifier.size(22.dp))
                                }
                                if (cart.lines.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            if (cart.lines.size >= 2) showClearConfirm = true
                                            else onClearCart()
                                        },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteSweep, "Clear Order", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }

                        // ⭐ Pinned Fast-Moving Items Strip — 1-tap add even while live scanning!
                        if (pinnedProducts.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                contentPadding = PaddingValues(bottom = 8.dp)
                            ) {
                                items(pinnedProducts, key = { "pin_${it.id}" }) { p ->
                                    val priceC = if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                                    val shortP = if (priceC % 100L == 0L) "${priceC / 100L}" else Money.formatPlain(priceC)
                                    val inCart = qtyInCart[p.id] ?: 0.0
                                    Surface(
                                        color = if (inCart > 0.0) BrandBlue else Color(0xFFFFFBEB),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (inCart > 0.0) BrandBlue else Color(0xFFFDE68A)
                                        ),
                                        modifier = Modifier.clickable { onTileTapped(p) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Star,
                                                contentDescription = null,
                                                tint = if (inCart > 0.0) Color(0xFFFDE047) else Color(0xFFF59E0B),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = p.name,
                                                color = if (inCart > 0.0) Color.White else Color(0xFF92400E),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 120.dp)
                                            )
                                            Text(
                                                text = "• $shortP",
                                                color = if (inCart > 0.0) Color.White.copy(alpha = 0.9f) else Color(0xFFB45309),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Active Scanned Items List — clearly visible right beneath the scanner!
                        if (cart.lines.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .background(BrandBlueSoft, RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.QrCodeScanner, null, tint = BrandBlue, modifier = Modifier.size(28.dp))
                                    }
                                    Text(
                                        text = "Point camera above at any item barcode",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "Scanned items appear clearly here right away, or tap ⭐ pinned items & Catalog.",
                                        fontSize = 12.5.sp,
                                        color = InkSubtle,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { onSetScanMode(false) },
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Icon(Icons.Default.GridView, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Browse Catalog", fontWeight = FontWeight.Bold)
                                        }
                                        FilledTonalButton(
                                            onClick = { showManualDialog = true },
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Quick Item", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                state = activeOrderState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(top = 2.dp, bottom = 10.dp)
                            ) {
                                itemsIndexed(
                                    items = cart.lines,
                                    key = { idx, line -> "${line.productId.ifBlank { line.name }}_$idx" }
                                ) { idx, line ->
                                    val isJustScanned = !highlightedProductId.isNullOrBlank() && line.productId == highlightedProductId
                                    ActiveOrderItemRow(
                                        line = line,
                                        cur = cur,
                                        highlighted = isJustScanned,
                                        onTapEdit = { quickQtyLineIndex = idx },
                                        onTapQty = { quickQtyLineIndex = idx },
                                        onDecrement = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val step = if (UnitUtils.isMeasurableUnit(line.unit) && line.qty <= 1.0) 0.25 else 1.0
                                            onUpdateQty(idx, line.qty - step)
                                        },
                                        onIncrement = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val step = if (UnitUtils.isMeasurableUnit(line.unit) && line.qty < 1.0) 0.25 else 1.0
                                            onUpdateQty(idx, line.qty + step)
                                        }
                                    )
                                }
                            }
                        }

                        // Pinned Total & Big Solid Checkout Pill
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PosChip(
                                        label = if (cart.wholesaleMode) s.wholesale else s.retail,
                                        selected = cart.wholesaleMode,
                                        onClick = onToggleWholesale
                                    )
                                    if (cart.lines.isNotEmpty()) {
                                        PosChip(
                                            label = s.holdBill,
                                            selected = false,
                                            onClick = { onHoldBill("Bill ${heldBills.size + 1}") }
                                        )
                                    }
                                }
                                Text(
                                    text = Money.format(grandTotal, cur),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
                                )
                            }

                            Button(
                                onClick = { showCheckout = true },
                                enabled = cart.lines.isNotEmpty(),
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BrandBlue,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Text(
                                    text = if (cart.lines.isEmpty()) "Scan items to start billing"
                                    else "${s.checkout}  •  ${Money.format(grandTotal, cur)}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (cart.lines.isNotEmpty()) {
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // =========================================================================
            // CATALOG BROWSE MODE (Full Search + ★ Pinned + Categories + Bold 3-Column Grid)
            // =========================================================================
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = search,
                                onValueChange = onSearchChange,
                                placeholder = { Text(s.searchPosHint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue, modifier = Modifier.size(20.dp)) },
                                trailingIcon = if (search.isNotEmpty()) {
                                    { IconButton(onClick = { onSearchChange("") }) { Icon(Icons.Default.Close, "Clear", modifier = Modifier.size(18.dp)) } }
                                } else null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    val q = search.trim()
                                    if (q.isNotEmpty()) {
                                        scope.launch {
                                            val exact = onFindByBarcode(q)
                                            if (exact != null) {
                                                onTileTapped(exact)
                                                onSearchChange("")
                                            } else if (products.size == 1 && totalMatches == 1) {
                                                onTileTapped(products.first())
                                                onSearchChange("")
                                            } else if (q.length >= 4 && q.all { it.isDigit() }) {
                                                onBarcodeEntered(q)
                                                onSearchChange("")
                                            }
                                        }
                                    }
                                }),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                            Button(
                                onClick = { onSetScanMode(true) },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.QrCodeScanner, "Live Scan", modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Scan", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            item {
                                PosChip(
                                    label = if (bulkEntryMode) "Qty & Disc ✓" else "Qty & Disc",
                                    selected = bulkEntryMode,
                                    onClick = { bulkEntryMode = !bulkEntryMode }
                                )
                            }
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
                            item(key = "cat_pinned") {
                                PosChip(
                                    label = if (pinnedProducts.isNotEmpty()) "★ Pinned (${pinnedProducts.size})" else "★ Pinned",
                                    selected = selectedCat == "★ Pinned",
                                    onClick = { onCategoryChange(if (selectedCat == "★ Pinned") "All" else "★ Pinned") }
                                )
                            }
                            items(categories, key = { "cat_$it" }) { cat ->
                                PosChip(cat, selectedCat == cat, { onCategoryChange(cat) })
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))

                if (products.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        EmptyBox(
                            icon = if (selectedCat == "★ Pinned") Icons.Default.Star else Icons.Default.PointOfSale,
                            title = if (selectedCat == "★ Pinned") "No pinned items yet" else "No items yet",
                            subtitle = if (selectedCat == "★ Pinned") "Tap the ★ star icon on any fast-moving item to pin it here for instant access."
                            else if (totalCatalogCount == 0) "Add items in Inventory or tap '+ Quick' to bill right away."
                            else "Try another search or switch to Scan mode."
                        )
                    }
                } else if (isGridMode) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(products, key = { it.id }, contentType = { "pos_tile" }) { p ->
                            val inCart = qtyInCart[p.id] ?: 0.0
                            val inCartDisc = discInCart[p.id] ?: 0L
                            CompactProductTile(
                                p = p,
                                cur = cur,
                                inCartQty = inCart,
                                inCartDiscCents = inCartDisc,
                                wholesaleMode = cart.wholesaleMode,
                                onToggleStar = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleFavorite(p)
                                },
                                onOpenBulkQty = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    bulkModalProduct = p
                                },
                                onClick = { onTileTapped(p) }
                            )
                        }
                        if (totalMatches > products.size) {
                            item(key = "load_more_grid") {
                                OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                    Text("+${totalMatches - products.size}", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(products, key = { it.id }, contentType = { "pos_row" }) { p ->
                            val inCart = qtyInCart[p.id] ?: 0.0
                            val inCartDisc = discInCart[p.id] ?: 0L
                            val displayPrice = if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                            PosCard(
                                borderColor = if (inCart > 0) BrandBlue else if (p.isFavorite) Color(0xFFF59E0B) else null,
                                onClick = { onTileTapped(p) }
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleFavorite(p)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            if (p.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                            contentDescription = if (p.isFavorite) "Unpin" else "Pin",
                                            tint = if (p.isFavorite) Color(0xFFF59E0B) else InkSubtle,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    ProductAvatar(p, sizeDp = 38)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                "${Money.formatQty(p.stockQty)} ${p.unit}" + if (p.sku.isNotBlank()) " • ${p.sku}" else "",
                                                fontSize = 11.5.sp,
                                                color = if (p.stockQty <= 0) RoseDanger else if (p.stockQty <= p.minStock) AmberWarn else InkSubtle,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (inCartDisc > 0L) {
                                                Text(
                                                    "-${Money.formatPlain(inCartDisc)}",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = EmeraldPay
                                                )
                                            }
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            bulkModalProduct = p
                                        },
                                        color = if (inCart > 0) BrandBlue else MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            text = if (inCart > 0) "×${Money.formatQty(inCart)} ✎" else "Qty",
                                            color = if (inCart > 0) Color.White else MaterialTheme.colorScheme.primary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "$cur ${Money.formatPlain(displayPrice)}/${p.unit}",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        }
                        if (totalMatches > products.size) {
                            item(key = "load_more_list") {
                                OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                    Text("Load more (${products.size} of $totalMatches)")
                                }
                            }
                        }
                    }
                }
            }

            // Sticky Bottom Checkout Bar in Catalog Mode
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = Color.White.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable { onSetScanMode(true) }
                            ) {
                                Text(
                                    "Order",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                                )
                            }
                            Surface(color = EmeraldPay, shape = RoundedCornerShape(11.dp)) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.checkout.uppercase(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                    Spacer(Modifier.width(5.dp))
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // FULL-SCREEN PAYMENT SETTLEMENT SCREEN (Photo 2)
    // =========================================================================
    if (showCheckout && cart.lines.isNotEmpty()) {
        PaymentSettlementDialog(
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
            onPay = { method, cashC, cardC, bankC, notes, printNow ->
                onCompleteSale(method, cashC, cardC, bankC, notes, printNow) { sale, items ->
                    showCheckout = false
                    completedPair = sale to items
                }
            }
        )
    }

    // =========================================================================
    // FULL-SCREEN RECEIPT RESULT SCREEN (Photo 3)
    // =========================================================================
    completedPair?.let { (sale, items) ->
        ReceiptResultDialog(
            shop = shop,
            sale = sale,
            items = items,
            isPrinting = isPrintingReceipt,
            onPrint = {
                if (!isPrintingReceipt) {
                    scope.launch {
                        isPrintingReceipt = true
                        try {
                            ThermalPrinter.printReceipt(context, shop, sale, items)
                                .onSuccess { onNotify(s.receiptPrinted) }
                                .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                        } finally {
                            isPrintingReceipt = false
                        }
                    }
                }
            },
            onExportPdf = {
                ReceiptAndReportExporter.exportInvoicePdf(context, shop, sale, items)
                    .onFailure { onNotify("PDF failed") }
            },
            onShare = {
                ReceiptAndReportExporter.shareReceiptText(context, shop, sale, items)
            },
            onNewSale = {
                isPrintingReceipt = false
                completedPair = null
            }
        )
    }

    unitPickerProduct?.let { p ->
        val unitRateCents = if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
        val compatUnits = remember(p.unit) { UnitUtils.compatibleUnits(p.unit).map { PosDropdownOption(it, it) } }
        val presets = remember(p.unit) { UnitUtils.quickPresets(p.unit) }
        var byPriceMode by remember(p.id) { mutableStateOf(false) }
        var enteredUnit by remember(p.id) { mutableStateOf(p.unit) }
        var qtyTxt by remember(p.id) { mutableStateOf("1") }
        var budgetTxt by remember(p.id) { mutableStateOf("") }

        val computedBaseQty = if (byPriceMode) {
            UnitUtils.qtyFromBudgetCents(Money.parseToCents(budgetTxt), unitRateCents)
        } else {
            Money.roundQty(UnitUtils.convertQty(qtyTxt.toDoubleOrNull() ?: 0.0, enteredUnit, p.unit))
        }
        val computedTotalCents = if (byPriceMode) {
            Money.parseToCents(budgetTxt)
        } else {
            UnitUtils.priceForQtyCents(qtyTxt.toDoubleOrNull() ?: 0.0, enteredUnit, p.unit, unitRateCents)
        }

        AlertDialog(
            onDismissRequest = { unitPickerProduct = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Column {
                    Text(p.name, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${Money.format(unitRateCents, cur)} / 1 ${p.unit}", style = MaterialTheme.typography.labelMedium, color = BrandBlue, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(presets) { pr ->
                            val prPrice = Money.multiplyQtyCents(pr.qtyInBaseUnit, unitRateCents)
                            val shortPrice = if (prPrice % 100L == 0L) "${prPrice / 100L}" else Money.formatPlain(prPrice)
                            PosChip(
                                label = "${pr.label} • $shortPrice",
                                selected = false,
                                onClick = {
                                    onAddProduct(p, pr.qtyInBaseUnit)
                                    unitPickerProduct = null
                                }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PosChip("By ${p.unit} / Sub-Unit", !byPriceMode, { byPriceMode = false }, modifier = Modifier.weight(1f))
                        PosChip("By Price ($cur)", byPriceMode, { byPriceMode = true }, modifier = Modifier.weight(1f))
                    }

                    if (!byPriceMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = qtyTxt,
                                onValueChange = { qtyTxt = it },
                                label = { Text("Amount") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.2f)
                            )
                            PosDropdownField(
                                label = "Unit",
                                selectedLabel = enteredUnit,
                                options = compatUnits,
                                onSelect = { enteredUnit = it.value },
                                modifier = Modifier.weight(0.95f)
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = budgetTxt,
                            onValueChange = { budgetTxt = it },
                            label = { Text("Customer Amount ($cur)") },
                            placeholder = { Text("e.g. 100") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (computedBaseQty > 0.0) {
                        Surface(color = BrandBlueSoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    UnitUtils.formatQtyWithSubUnit(computedBaseQty, p.unit),
                                    color = BrandBlueDark,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    Money.format(computedTotalCents, cur),
                                    color = BrandBlueDark,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = computedBaseQty > 0.0,
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        onAddProduct(p, computedBaseQty)
                        unitPickerProduct = null
                    }
                ) { Text("Add to Bill", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { unitPickerProduct = null }) { Text(s.cancel) } }
        )
    }

    if (editLineIndex in cart.lines.indices) {
        val line = cart.lines[editLineIndex]
        val compatUnits = remember(line.unit) { UnitUtils.compatibleUnits(line.unit).map { PosDropdownOption(it, it) } }
        var enteredUnit by remember(editLineIndex) { mutableStateOf(line.unit) }
        var qtyTxt by remember(editLineIndex) { mutableStateOf(Money.formatQty(line.qty)) }
        var priceTxt by remember(editLineIndex) { mutableStateOf(Money.formatInput(line.unitPriceCents)) }
        var discTxt by remember(editLineIndex) { mutableStateOf(Money.formatInput(line.discountCents)) }
        val baseQty = Money.roundQty(UnitUtils.convertQty(qtyTxt.toDoubleOrNull() ?: line.qty, enteredUnit, line.unit))
        val previewTotal = Money.lineTotalCents(baseQty, Money.parseToCents(priceTxt), Money.parseToCents(discTxt))
        AlertDialog(
            onDismissRequest = { editLineIndex = -1 },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(line.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = qtyTxt, onValueChange = { qtyTxt = it },
                        label = { Text("Qty ($enteredUnit)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.2f)
                    )
                    if (compatUnits.size > 1) {
                        PosDropdownField(
                            label = "Unit",
                            selectedLabel = enteredUnit,
                            options = compatUnits,
                            onSelect = { opt ->
                                val curVal = qtyTxt.toDoubleOrNull() ?: 0.0
                                if (curVal > 0.0) {
                                    qtyTxt = Money.formatQty(UnitUtils.convertQty(curVal, enteredUnit, opt.value))
                                }
                                enteredUnit = opt.value
                            },
                            modifier = Modifier.weight(0.95f)
                        )
                    }
                }
                OutlinedTextField(value = priceTxt, onValueChange = { priceTxt = it }, label = { Text("Price / 1 ${line.unit} ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = discTxt, onValueChange = { discTxt = it }, label = { Text("Item Discount ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Surface(color = BrandBlueSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(UnitUtils.formatQtyWithSubUnit(baseQty, line.unit), color = BrandBlueDark, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text(Money.format(previewTotal, cur), color = BrandBlueDark, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                }
            } },
            confirmButton = { Button(onClick = { onUpdateLine(editLineIndex, baseQty, Money.parseToCents(priceTxt), Money.parseToCents(discTxt)); editLineIndex = -1 }) { Text(s.save) } },
            dismissButton = { TextButton(onClick = { onUpdateQty(editLineIndex, 0.0); editLineIndex = -1 }) { Text(s.delete, color = RoseDanger) } }
        )
    }

    if (showManualDialog) {
        val unitOptions = remember { UnitUtils.ALL_UNITS.map { PosDropdownOption(it, it) } }
        var name by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        var unit by remember { mutableStateOf("pcs") }
        val breakdown = UnitUtils.breakdownSummary(unit, Money.parseToCents(price), cur)
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Add Quick Item") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price / 1 $unit") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1.25f))
                    PosDropdownField(label = "Unit", selectedLabel = unit, options = unitOptions, allowCustom = true, onSelect = { unit = it.value }, modifier = Modifier.weight(0.9f))
                }
                if (breakdown.isNotBlank()) {
                    Text(breakdown, style = MaterialTheme.typography.labelSmall, color = EmeraldPay, fontWeight = FontWeight.SemiBold)
                }
                OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Qty ($unit)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { Button(enabled = name.isNotBlank() && Money.parseToCents(price) > 0L, onClick = { onAddManualItem(name, Money.parseToCents(price), qty.toDoubleOrNull() ?: 1.0, unit); showManualDialog = false }) { Text(s.add) } },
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

    // Unified Fast Bulk Quantity + Per-Item Discount Dialog (opened from Qty & Disc mode, ×N badge, tile long-press, or Active Order row)
    val bulkEditLine = if (quickQtyLineIndex in cart.lines.indices) cart.lines[quickQtyLineIndex] else null
    val bulkTargetProduct = bulkModalProduct
    if (bulkTargetProduct != null || bulkEditLine != null) {
        val existingLineForProduct = remember(bulkTargetProduct?.id, cart.lines) {
            bulkTargetProduct?.let { tp -> cart.lines.firstOrNull { it.productId == tp.id } }
        }
        val activeLine = bulkEditLine ?: existingLineForProduct
        val itemKey = bulkTargetProduct?.id ?: "line_$quickQtyLineIndex"
        val itemName = bulkEditLine?.name ?: bulkTargetProduct!!.name
        val itemUnit = bulkEditLine?.unit ?: bulkTargetProduct!!.unit
        val defaultUnitPriceCents = bulkEditLine?.unitPriceCents ?: existingLineForProduct?.unitPriceCents ?: run {
            val p = bulkTargetProduct!!
            if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
        }
        val isMeasurable = remember(itemUnit) { UnitUtils.isMeasurableUnit(itemUnit) }
        val unitPresets = remember(itemUnit) { UnitUtils.quickPresets(itemUnit) }
        val hasExisting = activeLine != null

        var byPriceMode by remember(itemKey) { mutableStateOf(false) }
        var qtyInput by remember(itemKey) {
            mutableStateOf(Money.formatQty(activeLine?.qty ?: 1.0))
        }
        var budgetInput by remember(itemKey) { mutableStateOf("") }
        var showPriceEditor by remember(itemKey) { mutableStateOf(false) }
        var unitPriceInput by remember(itemKey) { mutableStateOf(Money.formatPlain(defaultUnitPriceCents)) }
        // 0 = % Off, 1 = LKR Total, 2 = LKR / unit
        var discMode by remember(itemKey) { mutableIntStateOf(if ((activeLine?.discountCents ?: 0L) > 0L) 1 else 0) }
        var discInput by remember(itemKey) {
            mutableStateOf(
                if ((activeLine?.discountCents ?: 0L) > 0L) Money.formatPlain(activeLine!!.discountCents) else ""
            )
        }

        val effectiveUnitPrice = if (showPriceEditor) {
            Money.parseToCents(unitPriceInput).coerceAtLeast(0L)
        } else {
            defaultUnitPriceCents
        }
        val parsedQty = if (byPriceMode && isMeasurable) {
            UnitUtils.qtyFromBudgetCents(Money.parseToCents(budgetInput), effectiveUnitPrice)
        } else {
            (qtyInput.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        }
        val grossCents = if (byPriceMode && isMeasurable) {
            Money.parseToCents(budgetInput)
        } else {
            Money.multiplyQtyCents(parsedQty, effectiveUnitPrice)
        }
        val computedDiscountCents = if (!canApplyDiscount || parsedQty <= 0.0) {
            0L
        } else {
            when (discMode) {
                0 -> {
                    val pct = (discInput.toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0)
                    kotlin.math.round(grossCents * pct / 100.0).toLong().coerceIn(0L, grossCents)
                }
                1 -> Money.parseToCents(discInput).coerceIn(0L, grossCents)
                else -> Money.multiplyQtyCents(parsedQty, Money.parseToCents(discInput)).coerceIn(0L, grossCents)
            }
        }
        val netLineTotal = (grossCents - computedDiscountCents).coerceAtLeast(0L)

        fun dismissBulkDialog() {
            bulkModalProduct = null
            quickQtyLineIndex = -1
        }

        fun applyBulkSave() {
            if (parsedQty <= 0.0) return
            if (bulkTargetProduct != null) {
                onSetProductLine(bulkTargetProduct, parsedQty, effectiveUnitPrice, computedDiscountCents)
            } else if (quickQtyLineIndex in cart.lines.indices) {
                onUpdateLine(quickQtyLineIndex, parsedQty, effectiveUnitPrice, computedDiscountCents)
            }
            dismissBulkDialog()
        }

        AlertDialog(
            onDismissRequest = { dismissBulkDialog() },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(itemName, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${Money.format(effectiveUnitPrice, cur)} / 1 $itemUnit" +
                                (bulkTargetProduct?.let { "  •  Stock: ${Money.formatQty(it.stockQty)}" } ?: ""),
                            fontSize = 12.5.sp,
                            color = BrandBlue,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { showPriceEditor = !showPriceEditor },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (showPriceEditor) "Hide Price" else "Edit Price",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    // Quick Bulk Quantity Presets
                    Text(
                        if (isMeasurable) "Quick Measure ($itemUnit)" else "Quick Bulk Quantity",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isMeasurable && unitPresets.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(unitPresets) { pr ->
                                val prPrice = Money.multiplyQtyCents(pr.qtyInBaseUnit, effectiveUnitPrice)
                                val shortPrice = if (prPrice % 100L == 0L) "${prPrice / 100L}" else Money.formatPlain(prPrice)
                                PosChip(
                                    label = "${pr.label} • $shortPrice",
                                    selected = !byPriceMode && kotlin.math.abs(parsedQty - pr.qtyInBaseUnit) < 0.001,
                                    onClick = {
                                        byPriceMode = false
                                        qtyInput = Money.formatQty(pr.qtyInBaseUnit)
                                    }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PosChip("By $itemUnit", !byPriceMode, { byPriceMode = false }, modifier = Modifier.weight(1f))
                            PosChip("By Price ($cur)", byPriceMode, { byPriceMode = true }, modifier = Modifier.weight(1f))
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(1, 2, 5, 10, 20, 25, 50, 100)) { q ->
                                PosChip(
                                    label = q.toString(),
                                    selected = kotlin.math.abs(parsedQty - q.toDouble()) < 0.001,
                                    onClick = { qtyInput = q.toString() }
                                )
                            }
                        }
                    }

                    // Quantity Stepper + Direct Numeric Input
                    if (byPriceMode && isMeasurable) {
                        OutlinedTextField(
                            value = budgetInput,
                            onValueChange = { budgetInput = it },
                            label = { Text("Customer Amount ($cur)") },
                            placeholder = { Text("e.g. 200") },
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum"
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { applyBulkSave() }),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    val step = if (isMeasurable) 0.25 else 1.0
                                    val next = (parsedQty - step).coerceAtLeast(if (isMeasurable) 0.05 else 1.0)
                                    qtyInput = Money.formatQty(next)
                                },
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(Icons.Default.Remove, "Decrease")
                            }
                            OutlinedTextField(
                                value = qtyInput,
                                onValueChange = { qtyInput = it },
                                label = { Text("Quantity ($itemUnit)") },
                                placeholder = { Text("e.g. 100") },
                                textStyle = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFeatureSettings = "tnum",
                                    textAlign = TextAlign.Center
                                ),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { applyBulkSave() }),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            FilledIconButton(
                                onClick = {
                                    val step = if (isMeasurable) 0.25 else 1.0
                                    qtyInput = Money.formatQty(parsedQty + step)
                                },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = BrandBlue,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.size(46.dp)
                            ) {
                                Icon(Icons.Default.Add, "Increase")
                            }
                        }
                    }

                    // Optional Unit Price Override
                    if (showPriceEditor) {
                        OutlinedTextField(
                            value = unitPriceInput,
                            onValueChange = { unitPriceInput = it },
                            label = { Text("Unit Price ($cur / 1 $itemUnit)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Per-Item Discount Controls (% Off | LKR Total | LKR / unit)
                    if (canApplyDiscount) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "Item Discount (Optional)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            PosChip(
                                label = "% Off",
                                selected = discMode == 0,
                                onClick = { if (discMode != 0) { discMode = 0; discInput = "" } },
                                modifier = Modifier.weight(1f)
                            )
                            PosChip(
                                label = "$cur Total",
                                selected = discMode == 1,
                                onClick = { if (discMode != 1) { discMode = 1; discInput = "" } },
                                modifier = Modifier.weight(1f)
                            )
                            PosChip(
                                label = "$cur/unit",
                                selected = discMode == 2,
                                onClick = { if (discMode != 2) { discMode = 2; discInput = "" } },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val discPresets = when (discMode) {
                            0 -> listOf("0" to "No Disc", "2" to "2%", "5" to "5%", "10" to "10%", "15" to "15%", "20" to "20%")
                            1 -> listOf("0" to "No Disc", "50" to "50", "100" to "100", "250" to "250", "500" to "500", "1000" to "1000")
                            else -> listOf("0" to "No Disc", "5" to "5", "10" to "10", "25" to "25", "50" to "50", "100" to "100")
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(discPresets) { (v, label) ->
                                val selected = if (v == "0") discInput.isBlank() || (discInput.toDoubleOrNull() ?: 0.0) == 0.0 else discInput == v
                                PosChip(
                                    label = label,
                                    selected = selected,
                                    onClick = { discInput = if (v == "0") "" else v }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = discInput,
                            onValueChange = { discInput = it },
                            label = {
                                Text(
                                    when (discMode) {
                                        0 -> "Discount Percentage (%)"
                                        1 -> "Total Item Discount ($cur)"
                                        else -> "Discount Per Unit ($cur / $itemUnit)"
                                    }
                                )
                            },
                            placeholder = { Text(if (discMode == 0) "e.g. 5" else "e.g. 100") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { applyBulkSave() }),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Live Gross / Discount / Line Total Summary Card
                    if (parsedQty > 0.0) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        if (isMeasurable) UnitUtils.formatQtyWithSubUnit(parsedQty, itemUnit)
                                        else "${Money.formatQty(parsedQty)} × ${Money.format(effectiveUnitPrice, cur)}",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        Money.format(grossCents, cur),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (computedDiscountCents > 0L) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            "Item Discount",
                                            color = EmeraldPay,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "-${Money.format(computedDiscountCents, cur)}",
                                            color = EmeraldPay,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        "Line Total",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        Money.format(netLineTotal, cur),
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedQty > 0.0,
                    shape = RoundedCornerShape(12.dp),
                    onClick = { applyBulkSave() }
                ) {
                    Text(
                        if (hasExisting) "Update • ${Money.format(netLineTotal, cur)}"
                        else "Add • ${Money.format(netLineTotal, cur)}",
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasExisting) {
                        TextButton(
                            onClick = {
                                if (bulkTargetProduct != null) {
                                    onSetProductLine(bulkTargetProduct, 0.0, null, 0L)
                                } else if (quickQtyLineIndex in cart.lines.indices) {
                                    onUpdateQty(quickQtyLineIndex, 0.0)
                                }
                                dismissBulkDialog()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = RoseDanger)
                        ) { Text("Remove", fontWeight = FontWeight.Bold) }
                    }
                    TextButton(onClick = { dismissBulkDialog() }) { Text(s.cancel) }
                }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Clear Current Bill?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("Remove all ${cart.itemCount} items (${Money.format(grandTotal, cur)}) from this order?") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearCart()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White)
                ) { Text("Clear Bill", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Keep Order") }
            }
        )
    }
}

/**
 * Large, ultra-readable Active Order item row directly beneath the live camera scanner.
 * Matches the clean card + bold item name + Rs. price + tactile − / tappable qty pill / blue circle + layout.
 */
@Composable
private fun ActiveOrderItemRow(
    line: CartLine,
    cur: String,
    highlighted: Boolean,
    onTapEdit: () -> Unit,
    onTapQty: () -> Unit,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    val bgColor = if (highlighted) BrandBlueSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val border = if (highlighted) BorderStroke(1.8.dp, BrandBlue) else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(16.dp),
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTapEdit)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Item Icon Box
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(11.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Inventory2,
                    contentDescription = null,
                    tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Item Name & Price
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = line.name,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val priceSummary = if (line.qty == 1.0 && line.discountCents == 0L && line.unit == "pcs") {
                    Money.format(line.unitPriceCents, cur)
                } else {
                    "${Money.format(line.unitPriceCents, cur)}  •  ${Money.format(line.lineTotalCents, cur)}"
                }
                Text(
                    text = priceSummary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                )
                if (line.discountCents > 0L) {
                    Text(
                        text = "Disc: -${Money.format(line.discountCents, cur)}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldPay
                    )
                }
            }

            // Crisp tactile −  [tappable qty]  + controls (circular solid blue +)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                IconButton(
                    onClick = onDecrement,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Remove, "Decrease", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier.clickable(onClick = onTapQty)
                ) {
                    Text(
                        text = if (line.unit == "pcs") Money.formatQty(line.qty) else "${Money.formatQty(line.qty)}${line.unit}",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier
                            .widthIn(min = 32.dp)
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
                IconButton(
                    onClick = onIncrement,
                    modifier = Modifier
                        .size(36.dp)
                        .background(BrandBlue, CircleShape)
                ) {
                    Icon(Icons.Default.Add, "Increase", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * Dedicated full-screen Payment Settlement screen (Photo 2):
 * Clean Back Header, Large Cash / LankaQR cards + secondary Card/Credit/Split pills,
 * Subtotal / Discount / Total card, Cash Tendered with Clear + Quick Presets + live Change.
 */
@Composable
private fun PaymentSettlementDialog(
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
    var showDiscountEditor by remember { mutableStateOf(cart.billDiscountRaw > 0.0) }
    var discStr by remember { mutableStateOf(if (cart.billDiscountRaw > 0.0) cart.billDiscountRaw.toString() else "") }
    var discPct by remember { mutableStateOf(cart.billDiscountIsPercent) }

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

    val cashC = when {
        method == "CASH" -> if (cashStr.isBlank()) total else Money.parseToCents(cashStr)
        method == "SPLIT" -> Money.parseToCents(cashStr)
        else -> 0L
    }
    val cardC = when {
        method == "CARD" -> if (cardStr.isBlank()) total else Money.parseToCents(cardStr)
        method == "SPLIT" -> Money.parseToCents(cardStr)
        else -> 0L
    }
    val bankC = when {
        method == "BANK" -> if (bankStr.isBlank()) total else Money.parseToCents(bankStr)
        method == "SPLIT" -> Money.parseToCents(bankStr)
        else -> 0L
    }
    val tendered = cashC + cardC + bankC
    val change = Money.changeCents(tendered, total)
    val due = Money.creditDueCents(tendered, total)
    val needsCustomer = due > 0L && cart.selectedCustomer == null
    val hasPrinter = shop.printerType != "NONE" && shop.printerAddress.isNotBlank()
    val totalDiscCents = cart.itemDiscountCents + cart.billDiscountCents
    val taxCents = cart.taxCents(shop)

    val customerOptions = remember(customers, cur) {
        listOf(PosDropdownOption("", s.walkIn, "Cash / Retail")) + customers.map { c ->
            val sub = buildList {
                if (c.phone.isNotBlank()) add(c.phone)
                if (c.outstandingCents > 0L) add("Due ${Money.format(c.outstandingCents, cur)}")
            }.joinToString(" • ")
            PosDropdownOption(c.id, c.name, sub)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Clean Top Header: ← Payment Settlement
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onBackground)
                        }
                        Column {
                            Text(
                                "Payment Settlement",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                "${shop.name.ifBlank { "Counter A" }}  •  Current order",
                                fontSize = 12.sp,
                                color = InkSubtle
                            )
                        }
                    }
                    Row {
                        TextButton(onClick = onHold) { Text(s.holdBill, fontSize = 12.5.sp) }
                        TextButton(onClick = onClear) { Text("Clear", color = RoseDanger, fontSize = 12.5.sp) }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "${cart.itemCount} ${if (cart.itemCount == 1) "item" else "items"}",
                        fontSize = 12.5.sp,
                        color = InkSubtle,
                        fontWeight = FontWeight.Medium
                    )

                    // Big Primary Payment Cards: Cash & LankaQR (exact Photo 2!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PaymentMethodBigCard(
                            label = "Cash",
                            icon = Icons.Default.Payments,
                            selected = method == "CASH",
                            onClick = { method = "CASH"; cashEdited = false },
                            modifier = Modifier.weight(1f)
                        )
                        PaymentMethodBigCard(
                            label = "LankaQR",
                            icon = Icons.Default.QrCode2,
                            selected = method == "BANK",
                            onClick = { method = "BANK"; cashEdited = false },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Secondary Payment Pills: Card / Credit / Split
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosChip(s.card, method == "CARD", { method = "CARD"; cashEdited = false })
                        PosChip(s.credit, method == "CREDIT", { method = "CREDIT"; cashEdited = false })
                        PosChip(s.split, method == "SPLIT", { method = "SPLIT"; cashEdited = false })
                    }

                    // Soft Tinted Order Summary Card (Subtotal / Discount / Total)
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(s.subtotal, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    Money.format(cart.subtotalCents, cur),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = canApplyDiscount) { showDiscountEditor = !showDiscountEditor },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (canApplyDiscount) "${s.discount} (tap to edit)" else s.discount,
                                    fontSize = 14.sp,
                                    color = if (canApplyDiscount) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (totalDiscCents > 0L) "-${Money.format(totalDiscCents, cur)}" else Money.format(0L, cur),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (totalDiscCents > 0L) EmeraldPay else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                                )
                            }
                            if (taxCents > 0L) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Tax (${shop.taxRate}%)", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(Money.format(taxCents, cur), fontSize = 14.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            if (cart.exchangeCreditCents > 0L) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Exchange Credit", fontSize = 14.sp, color = EmeraldPay, fontWeight = FontWeight.SemiBold)
                                    Text("-${Money.format(cart.exchangeCreditCents, cur)}", fontSize = 14.5.sp, color = EmeraldPay, fontWeight = FontWeight.Bold)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 2.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(s.total, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    Money.format(total, cur),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum")
                                )
                            }
                        }
                    }

                    // Inline Discount Editor when toggled
                    if (showDiscountEditor && canApplyDiscount) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            PosChip(cur, !discPct, { discPct = false; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, false) })
                            PosChip("%", discPct, { discPct = true; onSetBillDiscount(discStr.toDoubleOrNull() ?: 0.0, true) })
                            OutlinedTextField(
                                value = discStr,
                                onValueChange = { discStr = it; onSetBillDiscount(it.toDoubleOrNull() ?: 0.0, discPct) },
                                label = { Text("Bill Discount") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Cash Tendered Section (Photo 2 exact UX!)
                    if (method == "CASH" || method == "SPLIT") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Cash tendered",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { cashEdited = true; cashStr = "" }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Backspace, "Clear", tint = BrandBlue, modifier = Modifier.size(16.dp))
                                    Text("Clear", color = BrandBlue, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            OutlinedTextField(
                                value = cashStr,
                                onValueChange = { cashEdited = true; cashStr = it },
                                prefix = { Text("$cur ", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = InkMuted) },
                                placeholder = { Text(Money.formatInput(total), fontSize = 18.sp) },
                                textStyle = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            val smartCashPresets = remember(total) {
                                val totalRupees = kotlin.math.ceil(total / 100.0).toLong().coerceAtLeast(1L)
                                val candidates = linkedSetOf<Long>()
                                // Next clean Sri Lankan note / rounded cash amounts >= bill total
                                val round100 = ((totalRupees + 99L) / 100L) * 100L
                                val round500 = ((totalRupees + 499L) / 500L) * 500L
                                val round1000 = ((totalRupees + 999L) / 1000L) * 1000L
                                val round5000 = ((totalRupees + 4999L) / 5000L) * 5000L
                                listOf(100L, 200L, 500L, 1000L, 2000L, 5000L, 10000L, round100, round500, round1000, round5000)
                                    .filter { it > totalRupees }
                                    .sorted()
                                    .take(5)
                                    .forEach { candidates.add(it) }
                                candidates.toList()
                            }
                            Text("Quick presets", fontSize = 12.sp, color = InkSubtle, fontWeight = FontWeight.SemiBold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    PosChip(s.exact, false, { cashEdited = true; cashStr = Money.formatInput(total) })
                                }
                                smartCashPresets.forEach { note ->
                                    item(key = "note_$note") {
                                        PosChip("$cur $note", false, { cashEdited = true; cashStr = note.toString() })
                                    }
                                }
                            }
                        }
                    }

                    if (method == "CARD" || method == "SPLIT") {
                        OutlinedTextField(
                            value = cardStr,
                            onValueChange = { cashEdited = true; cardStr = it },
                            label = { Text("${s.card} Amount ($cur)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (method == "BANK" || method == "SPLIT") {
                        OutlinedTextField(
                            value = bankStr,
                            onValueChange = { cashEdited = true; bankStr = it },
                            label = { Text("LankaQR / Bank Amount ($cur)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Live Change or Balance Due Banner
                    if (change > 0L) {
                        Surface(color = EmeraldBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(s.change, color = EmeraldPay, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    Money.format(change, cur),
                                    color = EmeraldPay,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
                                )
                            }
                        }
                    } else if (due > 0L) {
                        Surface(color = RoseBg, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(s.balanceDue, color = RoseDanger, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    Money.format(due, cur),
                                    color = RoseDanger,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    PosDropdownField(
                        label = if (needsCustomer) "Customer (Required for Credit)*" else "Customer (Optional)",
                        selectedLabel = cart.selectedCustomer?.name ?: s.walkIn,
                        options = customerOptions,
                        isError = needsCustomer,
                        onSelect = { opt ->
                            onSetCustomer(if (opt.value.isBlank()) null else customers.firstOrNull { it.id == opt.value })
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Bill Note (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // Bottom Pinned Complete Sale Action Bar
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onPay(method, cashC, cardC, bankC, notes, shop.autoPrint && hasPrinter) },
                            enabled = !needsCustomer && !isCheckingOut,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                            modifier = Modifier.weight(1.3f).height(54.dp)
                        ) {
                            Text(
                                when {
                                    isCheckingOut -> "Saving..."
                                    needsCustomer -> "Select Customer for Credit"
                                    shop.autoPrint && hasPrinter -> s.completeAndPrint
                                    else -> "Complete Sale • ${Money.format(total, cur)}"
                                },
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentMethodBigCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) BrandBlueSoft else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) BrandBlue else MaterialTheme.colorScheme.outline),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, null, tint = if (selected) BrandBlue else InkMuted, modifier = Modifier.size(24.dp))
            Text(
                text = label,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (selected) BrandBlueDark else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Dedicated full-screen Receipt Result Screen (Photo 3):
 * Displays the live thermal receipt card immediately with Print Receipt, Share Receipt, PDF, and New Sale!
 */
@Composable
private fun ReceiptResultDialog(
    shop: ShopEntity,
    sale: SaleEntity,
    items: List<SaleItemEntity>,
    isPrinting: Boolean = false,
    onPrint: () -> Unit,
    onExportPdf: () -> Unit,
    onShare: () -> Unit,
    onNewSale: () -> Unit
) {
    Dialog(
        onDismissRequest = onNewSale,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Header: Centered "Receipt" + PDF & Close actions
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Receipt",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    Row(modifier = Modifier.align(Alignment.CenterEnd)) {
                        IconButton(onClick = onExportPdf) {
                            Icon(Icons.Default.PictureAsPdf, "Export PDF", tint = BrandBlue)
                        }
                        IconButton(onClick = onNewSale) {
                            Icon(Icons.Default.Close, "Close", tint = InkMuted)
                        }
                    }
                }

                // Live Thermal Receipt Paper Preview (immediately visible — Photo 3!)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ReceiptPreviewCard(shop = shop, sale = sale, items = items)

                    Surface(
                        color = Color(0xFF1E293B),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(16.dp))
                            Text("Order saved", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Bottom Action Area: Print Receipt + Share Receipt & New Sale
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 10.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onPrint,
                            enabled = !isPrinting,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            if (isPrinting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Printing...", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold)
                            } else {
                                Icon(Icons.Default.Print, null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Print Receipt", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onShare,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Icon(Icons.Default.Share, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Receipt", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Button(
                                onClick = onNewSale,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlueDark, contentColor = Color.White),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("New Sale", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bold, full-fill compact 3-column POS tile: keeps the compact box size
 * while making product name and price large, crisp, and effortless to read during rush hour.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactProductTile(
    p: ProductEntity,
    cur: String,
    inCartQty: Double,
    inCartDiscCents: Long = 0L,
    wholesaleMode: Boolean,
    onToggleStar: () -> Unit,
    onClick: () -> Unit,
    onOpenBulkQty: () -> Unit = {}
) {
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
    val photoBmp = rememberCachedBitmap(p.imagePath, maxPx = 140)
    val borderClr = when {
        inCartQty > 0.0 -> BrandBlue
        p.isFavorite -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(if (inCartQty > 0.0) 1.5.dp else 1.dp, borderClr),
        tonalElevation = 0.dp,
        shadowElevation = 0.5.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onOpenBulkQty
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 108.dp)
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleStar),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (p.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (p.isFavorite) "Unpin item" else "Pin item",
                            tint = if (p.isFavorite) Color(0xFFF59E0B) else InkSubtle.copy(alpha = 0.72f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (photoBmp != null) {
                        Image(
                            bitmap = photoBmp.asImageBitmap(),
                            contentDescription = p.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp))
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
                }
                if (inCartQty > 0.0) {
                    Surface(
                        color = BrandBlue,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenBulkQty)
                    ) {
                        Text(
                            "×${Money.formatQty(inCartQty)} ✎",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Surface(
                        color = stockBg,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onOpenBulkQty)
                    ) {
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

            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = p.name,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
                if (inCartDiscCents > 0L) {
                    Text(
                        text = "-${Money.format(inCartDiscCents, cur)}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = EmeraldPay,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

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
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun ProductAvatar(p: ProductEntity, sizeDp: Int = 34) {
    val bmp = rememberCachedBitmap(p.imagePath, maxPx = 140)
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
