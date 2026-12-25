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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.lankapos.app.core.Money
import com.lankapos.app.core.UnitUtils
import com.lankapos.app.data.local.*
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.*
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CartState
import kotlinx.coroutines.launch

/**
 * High-Scale Ultra-Fast ZELVO POS screen:
 * - SQLite-indexed & paged queries with automatic infinite scroll (zero lag even at 50,000+ items!)
 * - Single clean camera scan button + keyboard Search/Enter barcode match
 * - Bold 3-column tiles filling each card cleanly with large name & price + LRU cached thumbnails
 * - Smart 1-tap Unit Calculator for kg/g, L/ml, m/cm/ft/in, and doz/pcs (plus "By Price" mode!)
 * - Clean Customer Dropdown (▼) and autoPrint-aware QuickCheckoutSheet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    totalMatches: Int,
    totalCatalogCount: Int,
    search: String,
    selectedCat: String,
    categories: List<String>,
    customers: List<CustomerEntity>,
    heldBills: List<HeldBillEntity>,
    cart: CartState,
    isGridMode: Boolean,
    isCheckingOut: Boolean,
    canApplyDiscount: Boolean,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onFindByBarcode: suspend (String) -> ProductEntity?,
    onToggleGrid: () -> Unit,
    onOpenScanner: () -> Unit,
    onBarcodeEntered: (String) -> Unit,
    onAddProduct: (ProductEntity, Double) -> Unit,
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
    var showCheckout by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showHeldDialog by remember { mutableStateOf(false) }
    var editLineIndex by remember { mutableIntStateOf(-1) }
    var unitPickerProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var completedPair by remember { mutableStateOf<Pair<SaleEntity, List<SaleItemEntity>>?>(null) }
    var showCompletedPreview by remember { mutableStateOf(false) }

    var hidBuffer by remember { mutableStateOf("") }
    var hidLastMs by remember { mutableLongStateOf(0L) }

    fun onTileTapped(p: ProductEntity) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (UnitUtils.isMeasurableUnit(p.unit)) {
            unitPickerProduct = p
        } else {
            onAddProduct(p, 1.0)
        }
    }

    LaunchedEffect(cart.lines.isEmpty()) {
        if (cart.lines.isEmpty()) showCheckout = false
    }

    // Automatic infinite scroll trigger for both Grid and List modes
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
                            PosChip(cat, selectedCat == cat, { onCategoryChange(cat) })
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))

            if (products.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyBox(
                        icon = Icons.Default.PointOfSale,
                        title = "No items yet",
                        subtitle = if (totalCatalogCount == 0) "Add items in Inventory or tap '+ Quick' to bill right away." else "Try another search or scan a barcode."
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
                        CompactProductTile(p, cur, inCart, cart.wholesaleMode) {
                            onTileTapped(p)
                        }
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
                        val displayPrice = if (cart.wholesaleMode && p.wholesalePriceCents > 0L) p.wholesalePriceCents else p.sellingPriceCents
                        PosCard(
                            borderColor = if (inCart > 0) BrandBlue else null,
                            onClick = { onTileTapped(p) }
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
                                    "$cur ${Money.formatPlain(displayPrice)}/${p.unit}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BrandBlue,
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
                    // 1-Tap Quick Presets (shows weight/length + exact auto-calculated price!)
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

                    // Mode toggle: By Qty/Unit vs By Price (e.g. "Rs. 100 worth")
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
    val photoBmp = rememberCachedBitmap(p.imagePath, maxPx = 140)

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

    val customerOptions = remember(customers, cur) {
        listOf(PosDropdownOption("", s.walkIn, "Cash / Retail")) + customers.map { c ->
            val sub = buildList {
                if (c.phone.isNotBlank()) add(c.phone)
                if (c.outstandingCents > 0L) add("Due ${Money.format(c.outstandingCents, cur)}")
            }.joinToString(" • ")
            PosDropdownOption(c.id, c.name, sub)
        }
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

                // Clean Customer Dropdown with ▼ arrow!
                PosDropdownField(
                    label = if (needsCustomer) "Customer (Required for Credit)*" else "Customer",
                    selectedLabel = cart.selectedCustomer?.name ?: s.walkIn,
                    options = customerOptions,
                    isError = needsCustomer,
                    onSelect = { opt ->
                        onSetCustomer(if (opt.value.isBlank()) null else customers.firstOrNull { it.id == opt.value })
                    },
                    modifier = Modifier.fillMaxWidth()
                )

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
