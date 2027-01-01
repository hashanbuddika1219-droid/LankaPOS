package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.BarcodeLabelConfig
import com.lankapos.app.core.BarcodeLabelSize
import com.lankapos.app.core.BarcodePrintJobItem
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import androidx.compose.ui.draw.clip
import com.lankapos.app.hardware.EmbeddedBarcodeScanner
import com.lankapos.app.hardware.ScannerFeedbackBanner
import com.lankapos.app.hardware.PrinterWorkMode
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Category-driven Multi-Item Barcode Label Generator & Print Studio with Compact Split-View Camera Scanner.
 */
@Composable
fun BarcodePrintScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    totalMatches: Int,
    categories: List<String>,
    selectedCategory: String,
    search: String,
    printerWorkMode: PrinterWorkMode = PrinterWorkMode.AUTO,
    savedConfig: BarcodeLabelConfig = BarcodeLabelConfig(),
    onSaveConfig: (BarcodeLabelConfig) -> Unit = {},
    onTogglePrinterMode: () -> Unit = {},
    onCategoryChange: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onLoadMore: () -> Unit,
    onSaveProduct: (ProductEntity) -> Unit,
    onGenerateMissingInCategory: (String) -> Unit,
    onFindByBarcode: suspend (String) -> ProductEntity? = { null },
    onOpenScannerForBarcode: ((String) -> Unit) -> Unit = {},
    onOpenPrinterSetup: () -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = LocalAppStrings.current
    val cur = shop.currency
    val listState = rememberLazyListState()

    var config by remember(savedConfig) { mutableStateOf(savedConfig) }
    var customWText by remember(savedConfig.customWidthMm) { mutableStateOf(savedConfig.safeCustomWidthMm.toString()) }
    var customHText by remember(savedConfig.customHeightMm) { mutableStateOf(savedConfig.safeCustomHeightMm.toString()) }
    var showPreviewCard by remember { mutableStateOf(true) }
    var showSplitScanner by remember { mutableStateOf(true) }
    var scannerFeedback by remember { mutableStateOf<ScannerFeedbackBanner?>(null) }
    var isPrinting by remember { mutableStateOf(false) }

    // Map of productId -> (ProductEntity, barcodeCode, copies)
    val printQueue = remember { mutableStateMapOf<String, BarcodePrintJobItem>() }
    var previewProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var customQtyTarget by remember { mutableStateOf<ProductEntity?>(null) }

    val effectiveDims = remember(shop.printerName, shop.printerAddress, shop.printerType, shop.paperWidthMm, config, printerWorkMode) {
        ThermalPrinter.resolveEffectiveLabelDimensions(shop, config, printerWorkMode)
    }
    val autoSpec = remember(shop.printerName, shop.printerAddress, shop.printerType) {
        ThermalPrinter.detectPrinterSpec(shop.printerName, shop.printerAddress, shop.printerType)
    }
    val hasUnsavedConfig = config != savedConfig

    val sizeOptions = remember(effectiveDims.displayLabel) {
        BarcodeLabelSize.entries.map { sz ->
            val lbl = if (sz == BarcodeLabelSize.AUTO) "Auto (${ThermalPrinter.resolveEffectiveLabelSize(shop, BarcodeLabelSize.AUTO, printerWorkMode).label})" else sz.label
            PosDropdownOption(value = sz.code, label = lbl, subtitle = sz.subtitle)
        }
    }
    val selectedSizeLabel = remember(config, effectiveDims.displayLabel) {
        when (config.size) {
            BarcodeLabelSize.AUTO -> "Auto (${effectiveDims.displayLabel})"
            BarcodeLabelSize.CUSTOM -> "Custom (${config.safeCustomWidthMm}×${config.safeCustomHeightMm} mm)"
            else -> config.size.label
        }
    }

    val shouldLoadMore by remember(products.size, totalMatches) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            products.size < totalMatches && last >= products.size - 10
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    fun resolveBarcodeFor(p: ProductEntity): String =
        p.barcode.ifBlank { printQueue[p.id]?.barcodeValue ?: BarcodeUtils.generateEan13() }

    fun setItemCopies(p: ProductEntity, copies: Int) {
        val clamped = copies.coerceIn(0, 500)
        if (clamped <= 0) {
            printQueue.remove(p.id)
        } else {
            val code = resolveBarcodeFor(p)
            printQueue[p.id] = BarcodePrintJobItem(p, code, clamped)
            previewProduct = p
        }
    }

    fun handleSplitBarcodeScan(rawCode: String) {
        val clean = rawCode.trim()
        if (clean.isBlank()) return
        scope.launch {
            val found = products.firstOrNull {
                it.barcode.equals(clean, ignoreCase = true) ||
                    it.sku.equals(clean, ignoreCase = true) ||
                    it.extraBarcodes.split(",", ";", "|").any { alt -> alt.trim().equals(clean, ignoreCase = true) }
            } ?: onFindByBarcode(clean)
            if (found != null) {
                val nextCopies = (printQueue[found.id]?.copies ?: 0) + 1
                setItemCopies(found, nextCopies)
                previewProduct = found
                showPreviewCard = true
                onCategoryChange("All")
                onSearchChange(found.barcode.ifBlank { found.name })
                scannerFeedback = ScannerFeedbackBanner(
                    barcode = found.barcode.ifBlank { clean },
                    title = "${found.name} • ${Money.format(found.sellingPriceCents, cur)}",
                    subtitle = "Barcode: ${found.barcode.ifBlank { clean }} • Queue: $nextCopies label${if (nextCopies == 1) "" else "s"}",
                    found = true
                )
            } else {
                onCategoryChange("All")
                onSearchChange(clean)
                scannerFeedback = ScannerFeedbackBanner(
                    barcode = clean,
                    title = "Not found: $clean",
                    subtitle = "Filtered list by scanned code",
                    found = false
                )
            }
        }
    }

    val totalLabels = printQueue.values.sumOf { it.copies }
    val selectedItemsCount = printQueue.size
    val activePreviewItem = previewProduct ?: printQueue.values.firstOrNull()?.product ?: products.firstOrNull()

    val previewW = if (effectiveDims.isTwoUp) 280 else effectiveDims.dotWidthPx
    val previewH = if (effectiveDims.isTwoUp) 216 else effectiveDims.dotHeightPx
    val previewBitmap = remember(activePreviewItem?.id, activePreviewItem?.barcode, activePreviewItem?.sellingPriceCents, config, effectiveDims, shop.name) {
        activePreviewItem?.let { p ->
            val code = p.barcode.ifBlank { printQueue[p.id]?.barcodeValue ?: "2001234567893" }
            val priceText = if (!config.showPrice) "" else {
                val base = Money.format(p.sellingPriceCents, cur)
                if (config.showUnit && p.unit.isNotBlank()) "$base / ${p.unit}" else base
            }
            BarcodeUtils.generateLabelBitmap(shop.name, p.name, priceText, code, previewW, previewH, config)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopBarHeader(
                title = s.barcodeLabels,
                onBack = onBack,
                actions = {
                    IconButton(onClick = { showSplitScanner = !showSplitScanner }) {
                        Icon(
                            if (showSplitScanner) Icons.Default.VideocamOff else Icons.Default.QrCodeScanner,
                            if (showSplitScanner) s.hideScanner else s.showScanner,
                            tint = if (showSplitScanner) BrandBlue else InkMuted
                        )
                    }
                    IconButton(onClick = { showPreviewCard = !showPreviewCard }) {
                        Icon(if (showPreviewCard) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle Preview", tint = InkMuted)
                    }
                    IconButton(onClick = onOpenPrinterSetup) {
                        Icon(Icons.Default.Print, s.printerSetup, tint = InkMuted)
                    }
                }
            )
        },
        bottomBar = {
            if (totalLabels > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(
                                    "$totalLabels Labels • $selectedItemsCount ${if (selectedItemsCount == 1) "Item" else "Items"}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    "Size: $selectedSizeLabel (Auto-Fit)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BrandBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            TextButton(onClick = { printQueue.clear() }) {
                                Text("Clear", color = RoseDanger)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !isPrinting,
                                onClick = {
                                    if (hasUnsavedConfig) onSaveConfig(config)
                                    val jobs = printQueue.values.toList()
                                    // Auto-save any newly generated barcodes to their products before printing
                                    jobs.forEach { job ->
                                        if (job.product.barcode.isBlank() && job.barcodeValue.isNotBlank()) {
                                            onSaveProduct(job.product.copy(barcode = job.barcodeValue))
                                        }
                                    }
                                    scope.launch {
                                        isPrinting = true
                                        ThermalPrinter.printBarcodeLabels(context, shop, jobs, config)
                                            .onSuccess { n -> onNotify("Printed $n barcode labels (${effectiveDims.displayLabel})!") }
                                            .onFailure { onNotify(it.localizedMessage ?: "Connect a thermal printer first or use PDF Sheet") }
                                        isPrinting = false
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.35f).height(46.dp)
                            ) {
                                if (isPrinting) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Print, null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("Print ($totalLabels)", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                enabled = !isPrinting,
                                onClick = {
                                    if (hasUnsavedConfig) onSaveConfig(config)
                                    val jobs = printQueue.values.toList()
                                    jobs.forEach { job ->
                                        if (job.product.barcode.isBlank() && job.barcodeValue.isNotBlank()) {
                                            onSaveProduct(job.product.copy(barcode = job.barcodeValue))
                                        }
                                    }
                                    scope.launch {
                                        isPrinting = true
                                        ReceiptAndReportExporter.exportBarcodeLabelsPdf(context, shop, jobs, config)
                                            .onSuccess { n -> onNotify("A4 Sticker PDF ready ($n labels • ${effectiveDims.displayLabel})!") }
                                            .onFailure { onNotify(it.localizedMessage ?: "PDF export failed") }
                                        isPrinting = false
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("PDF Sheet", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // Compact Split-View Camera Scanner docked at top so item details & live label preview stay visible right below!
            if (showSplitScanner) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(188.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    EmbeddedBarcodeScanner(
                        modifier = Modifier.fillMaxSize(),
                        isPaused = customQtyTarget != null,
                        feedback = scannerFeedback,
                        onBarcodeDetected = { scanned -> handleSplitBarcodeScan(scanned) },
                        onOpenCatalog = { showSplitScanner = false }
                    )
                }
            }

            // Sticky 1-Tap Mode Switch + Arrow Dropdown Size Picker + Save + Search + Existing Category Chips
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PrinterModeQuickToggleBar(
                        shop = shop,
                        workMode = printerWorkMode,
                        onToggleMode = onTogglePrinterMode
                    )

                    // Arrow Dropdown Sticker Size Selector + Dedicated Save Button!
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PosDropdownField(
                            label = s.labelSize,
                            selectedLabel = selectedSizeLabel,
                            options = sizeOptions,
                            onSelect = { opt -> config = config.copy(size = BarcodeLabelSize.fromCode(opt.value)) },
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onSaveConfig(config) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (hasUnsavedConfig) BrandBlue else EmeraldPay,
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(54.dp)
                        ) {
                            Icon(if (hasUnsavedConfig) Icons.Default.Save else Icons.Default.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (hasUnsavedConfig) s.save else "Saved", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                        }
                    }

                    // Custom Width × Height (mm) inputs when CUSTOM size is selected
                    if (config.size == BarcodeLabelSize.CUSTOM) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = customWText,
                                onValueChange = { raw ->
                                    val clean = raw.filter { it.isDigit() }.take(2)
                                    customWText = clean
                                    clean.toIntOrNull()?.let { v ->
                                        if (v in 20..80) config = config.copy(customWidthMm = v)
                                    }
                                },
                                label = { Text("Width mm (20-80)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = customHText,
                                onValueChange = { raw ->
                                    val clean = raw.filter { it.isDigit() }.take(2)
                                    customHText = clean
                                    clean.toIntOrNull()?.let { v ->
                                        if (v in 12..60) config = config.copy(customHeightMm = v)
                                    }
                                },
                                label = { Text("Height mm (12-60)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Search box with 1-tap Split-View Scanner toggle
                    OutlinedTextField(
                        value = search,
                        onValueChange = onSearchChange,
                        placeholder = { Text(s.searchPosHint) },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = InkSubtle) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { onSearchChange("") }) {
                                        Icon(Icons.Default.Close, s.clear, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(onClick = { showSplitScanner = !showSplitScanner }) {
                                    Icon(
                                        if (showSplitScanner) Icons.Default.VideocamOff else Icons.Default.QrCodeScanner,
                                        if (showSplitScanner) s.hideScanner else s.showScanner,
                                        tint = if (showSplitScanner) BrandBlue else InkMuted
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Existing App Category Chips!
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(categories) { cat ->
                            PosChip(
                                label = cat,
                                selected = selectedCategory == cat,
                                onClick = { onCategoryChange(cat) }
                            )
                        }
                    }

                    // Category Batch Actions Row
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    products.forEach { p -> setItemCopies(p, (printQueue[p.id]?.copies ?: 0) + 1) }
                                    if (products.isNotEmpty()) onNotify("Added +1 label for ${products.size} items in $selectedCategory")
                                },
                                label = { Text("+1 All in $selectedCategory") },
                                leadingIcon = { Icon(Icons.Default.AddCircleOutline, null, modifier = Modifier.size(16.dp), tint = BrandBlue) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    var queued = 0
                                    products.forEach { p ->
                                        val qty = p.stockQty.roundToInt().coerceIn(0, 200)
                                        if (qty > 0) {
                                            setItemCopies(p, qty)
                                            queued += qty
                                        }
                                    }
                                    onNotify(if (queued > 0) "Matched stock qty ($queued labels queued)" else "No positive stock items in $selectedCategory")
                                },
                                label = { Text("Match Stock Qty") },
                                leadingIcon = { Icon(Icons.Default.Inventory, null, modifier = Modifier.size(16.dp), tint = EmeraldPay) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { onGenerateMissingInCategory(selectedCategory) },
                                label = { Text("Auto-Gen Missing Barcodes") },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp), tint = AmberWarn) }
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                // Collapsible Aspect-Accurate Auto-Customized Live Preview + Field Toggles
                if (showPreviewCard && previewBitmap != null) {
                    item(key = "live_preview") {
                        val previewRatio = (previewW.toFloat() / previewH.coerceAtLeast(1).toFloat()).coerceIn(1.2f, 2.5f)
                        PosCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "LIVE PREVIEW • ${effectiveDims.displayLabel} (${previewW}×${previewH}px)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = InkSubtle
                                    )
                                    StatusBadge(
                                        text = if (effectiveDims.isTwoUp) "2-Up Roll" else "Auto-Fit ✓",
                                        fg = EmeraldPay,
                                        bg = EmeraldBg
                                    )
                                }
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                    modifier = Modifier
                                        .widthIn(max = 260.dp)
                                        .fillMaxWidth()
                                        .aspectRatio(previewRatio)
                                ) {
                                    Image(
                                        bitmap = previewBitmap.asImageBitmap(),
                                        contentDescription = "Barcode Label Preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item { PosChip("Shop Name", config.showShopName, { config = config.copy(showShopName = !config.showShopName) }) }
                                    item { PosChip("Price", config.showPrice, { config = config.copy(showPrice = !config.showPrice) }) }
                                    item { PosChip("Unit", config.showUnit, { config = config.copy(showUnit = !config.showUnit) }) }
                                    item { PosChip("Code #", config.showBarcodeText, { config = config.copy(showBarcodeText = !config.showBarcodeText) }) }
                                }
                            }
                        }
                    }
                }

                if (products.isEmpty()) {
                    item {
                        EmptyBox(
                            Icons.Default.QrCode2,
                            "No products in $selectedCategory",
                            "Add products in Inventory or pick another category to print barcode labels."
                        )
                    }
                } else {
                    items(products, key = { it.id }) { p ->
                        val queued = printQueue[p.id]
                        val copies = queued?.copies ?: 0
                        val isSelected = copies > 0
                        val displayCode = p.barcode.ifBlank { queued?.barcodeValue.orEmpty() }

                        PosCard(
                            borderColor = if (isSelected) BrandBlue else null,
                            onClick = {
                                previewProduct = p
                                if (copies == 0) setItemCopies(p, 1)
                            }
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${p.category} • Stock: ${Money.formatQty(p.stockQty)} ${p.unit}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkSubtle
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (displayCode.isNotBlank()) {
                                                Text(displayCode, style = MaterialTheme.typography.labelSmall, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                            } else {
                                                Text("No barcode yet — Auto EAN-13 on print", style = MaterialTheme.typography.labelSmall, color = AmberWarn)
                                            }
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            Money.format(p.sellingPriceCents, cur),
                                            color = BrandBlue,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp
                                        )
                                        if (p.barcode.isBlank()) {
                                            TextButton(
                                                onClick = {
                                                    val code = BarcodeUtils.generateEan13()
                                                    onSaveProduct(p.copy(barcode = code))
                                                    if (copies > 0) printQueue[p.id] = BarcodePrintJobItem(p.copy(barcode = code), code, copies)
                                                    onNotify("Generated barcode $code")
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text("Gen EAN-13", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }

                                // Quantity Controls Row (- [ Qty ] + and quick copy chips)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        listOf(1, 5, 10, 20).forEach { preset ->
                                            Surface(
                                                onClick = { setItemCopies(p, preset) },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (copies == preset) BrandBlue else MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp)) {
                                                    Text(
                                                        "${preset}x",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (copies == preset) Color.White else MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = { setItemCopies(p, copies - 1) },
                                            enabled = copies > 0,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.Remove, "Decrease", modifier = Modifier.size(16.dp))
                                        }
                                        Surface(
                                            onClick = { customQtyTarget = p },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (copies > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, if (copies > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                                        ) {
                                            Text(
                                                text = "$copies",
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (copies > 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { setItemCopies(p, copies + 1) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.Add, "Increase", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (totalMatches > products.size) {
                        item(key = "barcode_load_more") {
                            OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                Text("Load more (${products.size} of $totalMatches)")
                            }
                        }
                    }
                }
            }
        }
    }

    // Custom Exact Quantity Dialog
    customQtyTarget?.let { p ->
        val current = printQueue[p.id]?.copies ?: 1
        var qtyInput by remember(p.id) { mutableStateOf(if (current > 0) current.toString() else "1") }
        AlertDialog(
            onDismissRequest = { customQtyTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Label Copies — ${p.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyInput,
                        onValueChange = { qtyInput = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("How many barcode labels? (1 - 500)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (p.stockQty >= 1.0) {
                        val stockInt = p.stockQty.roundToInt().coerceIn(1, 500)
                        OutlinedButton(onClick = { qtyInput = stockInt.toString() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Use Current Stock Qty ($stockInt)")
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val n = (qtyInput.toIntOrNull() ?: 0).coerceIn(0, 500)
                    setItemCopies(p, n)
                    customQtyTarget = null
                }) { Text("Set Copies") }
            },
            dismissButton = { TextButton(onClick = { customQtyTarget = null }) { Text("Cancel") } }
        )
    }
}

/**
 * Upgraded single-product Barcode Label dialog (used directly from Inventory product cards)
 * with Copies Quantity stepper/presets, Auto Size detection, Live Preview, Thermal Print & PDF Sheet!
 */
@Composable
fun SingleItemBarcodeDialog(
    shop: ShopEntity,
    product: ProductEntity,
    savedConfig: BarcodeLabelConfig = BarcodeLabelConfig(),
    onSaveConfig: (BarcodeLabelConfig) -> Unit = {},
    onSaveBarcode: (String) -> Unit,
    onOpenBatchStudio: () -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency

    val generatedCode = remember(product.id, product.barcode) { product.barcode.ifBlank { BarcodeUtils.generateEan13() } }
    var copies by remember(product.id) { mutableIntStateOf(1) }
    var copiesText by remember(product.id) { mutableStateOf("1") }
    var config by remember(savedConfig) { mutableStateOf(savedConfig) }
    var customWText by remember(savedConfig.customWidthMm) { mutableStateOf(savedConfig.safeCustomWidthMm.toString()) }
    var customHText by remember(savedConfig.customHeightMm) { mutableStateOf(savedConfig.safeCustomHeightMm.toString()) }
    var busy by remember { mutableStateOf(false) }

    val effectiveDims = remember(shop.printerName, shop.printerAddress, shop.printerType, shop.paperWidthMm, config) {
        ThermalPrinter.resolveEffectiveLabelDimensions(shop, config)
    }
    val hasUnsaved = config != savedConfig
    val sizeOptions = remember(effectiveDims.displayLabel) {
        BarcodeLabelSize.entries.map { sz ->
            val lbl = if (sz == BarcodeLabelSize.AUTO) "Auto (${ThermalPrinter.resolveEffectiveLabelSize(shop, BarcodeLabelSize.AUTO).label})" else sz.label
            PosDropdownOption(value = sz.code, label = lbl, subtitle = sz.subtitle)
        }
    }
    val selectedSizeLabel = when (config.size) {
        BarcodeLabelSize.AUTO -> "Auto (${effectiveDims.displayLabel})"
        BarcodeLabelSize.CUSTOM -> "Custom (${config.safeCustomWidthMm}×${config.safeCustomHeightMm} mm)"
        else -> config.size.label
    }
    val priceText = remember(product.sellingPriceCents, product.unit, cur, config.showPrice, config.showUnit) {
        if (!config.showPrice) "" else {
            val base = Money.format(product.sellingPriceCents, cur)
            if (config.showUnit && product.unit.isNotBlank()) "$base / ${product.unit}" else base
        }
    }
    val previewW = if (effectiveDims.isTwoUp) 280 else effectiveDims.dotWidthPx
    val previewH = if (effectiveDims.isTwoUp) 216 else effectiveDims.dotHeightPx
    val previewRatio = (previewW.toFloat() / previewH.coerceAtLeast(1).toFloat()).coerceIn(1.2f, 2.5f)
    val bmp = remember(generatedCode, product.name, priceText, config, effectiveDims, shop.name) {
        BarcodeUtils.generateLabelBitmap(shop.name, product.name, priceText, generatedCode, previewW, previewH, config)
    }

    fun updateCopies(newVal: Int) {
        val c = newVal.coerceIn(1, 500)
        copies = c
        copiesText = c.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text("Barcode Label", fontWeight = FontWeight.Bold)
                Text(
                    "Size: $selectedSizeLabel • Auto-Fit",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldPay,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth().aspectRatio(previewRatio)
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Barcode",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(4.dp)
                    )
                }

                // Arrow Dropdown Size Selector + Save Button
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PosDropdownField(
                        label = "Label Size",
                        selectedLabel = selectedSizeLabel,
                        options = sizeOptions,
                        onSelect = { opt -> config = config.copy(size = BarcodeLabelSize.fromCode(opt.value)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { onSaveConfig(config) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (hasUnsaved) BrandBlue else EmeraldBg,
                            contentColor = if (hasUnsaved) Color.White else EmeraldPay
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(if (hasUnsaved) Icons.Default.Save else Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (hasUnsaved) "Save" else "Saved", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (config.size == BarcodeLabelSize.CUSTOM) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = customWText,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(2)
                                customWText = clean
                                clean.toIntOrNull()?.let { v -> if (v in 20..80) config = config.copy(customWidthMm = v) }
                            },
                            label = { Text("W (mm)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customHText,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(2)
                                customHText = clean
                                clean.toIntOrNull()?.let { v -> if (v in 12..60) config = config.copy(customHeightMm = v) }
                            },
                            label = { Text("H (mm)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Exact Copies Quantity Selector
                Text("Print Quantity (Copies)", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { updateCopies(copies - 1) }, enabled = copies > 1, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Remove, "Decrease")
                    }
                    OutlinedTextField(
                        value = copiesText,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(3)
                            copiesText = clean
                            clean.toIntOrNull()?.let { if (it in 1..500) copies = it }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(onClick = { updateCopies(copies + 1) }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.Add, "Increase")
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val stockInt = product.stockQty.roundToInt().coerceIn(1, 500)
                    listOf(1, 5, 10, 20, 50).forEach { q ->
                        item { PosChip("${q}x", copies == q, { updateCopies(q) }) }
                    }
                    if (product.stockQty >= 2.0) {
                        item { PosChip("Stock ($stockInt)", copies == stockInt, { updateCopies(stockInt) }) }
                    }
                }

                if (product.barcode.isBlank()) {
                    OutlinedButton(
                        onClick = { onSaveBarcode(generatedCode) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Save, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Barcode ($generatedCode)")
                    }
                }

                TextButton(
                    onClick = { onDismiss(); onOpenBatchStudio() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Category, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Batch Print by Category")
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            if (hasUnsaved) onSaveConfig(config)
                            if (product.barcode.isBlank()) onSaveBarcode(generatedCode)
                            val job = BarcodePrintJobItem(product, generatedCode, copies)
                            scope.launch {
                                busy = true
                                ThermalPrinter.printBarcodeLabels(context, shop, listOf(job), config)
                                    .onSuccess { n -> onNotify("Printed $n labels (${effectiveDims.displayLabel})!") }
                                    .onFailure { onNotify(it.localizedMessage ?: "Printer not connected — try PDF Sheet") }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Print ($copies)")
                    }
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            if (hasUnsaved) onSaveConfig(config)
                            if (product.barcode.isBlank()) onSaveBarcode(generatedCode)
                            val job = BarcodePrintJobItem(product, generatedCode, copies)
                            scope.launch {
                                busy = true
                                ReceiptAndReportExporter.exportBarcodeLabelsPdf(context, shop, listOf(job), config)
                                    .onSuccess { n -> onNotify("PDF Sticker Sheet ready ($n labels • ${effectiveDims.displayLabel})!") }
                                    .onFailure { onNotify(it.localizedMessage ?: "PDF export failed") }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF")
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(s.close) }
            }
        }
    )
}
