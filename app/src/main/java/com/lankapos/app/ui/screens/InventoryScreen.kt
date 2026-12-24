package com.lankapos.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.data.local.StockMovementEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

@Composable
fun InventoryScreen(
    shop: ShopEntity,
    products: List<ProductEntity>,
    movements: List<StockMovementEntity>,
    prefillBarcode: String?,
    onConsumePrefill: () -> Unit,
    onOpenScannerForBarcode: ((String) -> Unit) -> Unit,
    onSaveProduct: (ProductEntity) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onAdjustStock: (ProductEntity, Double, String) -> Unit,
    onImportCsv: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    var search by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) } // 0=All, 1=Low, 2=Out, 3=Expiring, 4=Expired, 5=Movements
    var limit by remember(search, tab) { mutableIntStateOf(80) }
    var editing by remember { mutableStateOf<ProductEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var adjustTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var labelTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ProductEntity?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }.onSuccess { raw -> if (raw.isNotBlank()) onImportCsv(raw) }
                .onFailure { onNotify("Could not read CSV file") }
        }
    }

    LaunchedEffect(prefillBarcode) {
        if (!prefillBarcode.isNullOrBlank()) {
            editing = ProductEntity(id = "", shopId = shop.id, name = "", barcode = prefillBarcode)
            showEditor = true
            onConsumePrefill()
        }
    }

    val now = remember { System.currentTimeMillis() }
    val thirtyDays = remember(now) { now + 30L * 86_400_000L }
    val stockVal = remember(products) { products.sumOf { if (it.stockQty > 0) Money.multiplyQtyCents(it.stockQty, it.purchasePriceCents) else 0L } }

    val filtered = remember(products, search, tab, now, thirtyDays) {
        val q = search.trim()
        products.filter { p ->
            val qOk = q.isEmpty() || p.name.contains(q, true) || p.barcode.contains(q, true) || p.sku.contains(q, true) || p.extraBarcodes.contains(q, true)
            val tOk = when (tab) {
                1 -> p.stockQty > 0 && p.stockQty <= p.minStock
                2 -> p.stockQty <= 0
                3 -> p.expiryDateMillis != null && p.expiryDateMillis in now..thirtyDays
                4 -> p.expiryDateMillis != null && p.expiryDateMillis in 1 until now
                else -> true
            }
            qOk && tOk
        }
    }
    val visible = remember(filtered, limit) { filtered.take(limit) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(s.navInventory, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                            Text("${products.size} items • Value: ${Money.format(stockVal, cur)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        Row {
                            IconButton(onClick = { csvLauncher.launch(arrayOf("text/*", "application/csv", "*/*")) }) {
                                Icon(Icons.Default.UploadFile, "Import CSV", tint = BrandBlue)
                            }
                            IconButton(onClick = {
                                ReceiptAndReportExporter.exportInventoryExcelCsv(context, products)
                                    .onFailure { onNotify("Export failed") }
                            }) {
                                Icon(Icons.Default.Download, "Export Excel CSV", tint = BrandBlue)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search name, SKU, barcode") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            if (search.isNotEmpty()) {
                                IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "Clear") }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(s.all, s.lowStock, s.outOfStock, s.expiringSoon, s.expired, "Movements").forEachIndexed { i, label ->
                            item { PosChip(label = label, selected = tab == i, onClick = { tab = i }) }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (tab == 5) {
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(movements, key = { it.id }) { m ->
                        val pos = m.qtyDelta >= 0
                        PosCard {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.productName, fontWeight = FontWeight.Bold)
                                    Text("${m.type} • ${m.reason}", style = MaterialTheme.typography.bodySmall, color = InkMuted)
                                    Text("${m.actorName} • ${Money.formatDateTime(m.createdAt, shop.timeZone)}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                                }
                                StatusBadge("${if (pos) "+" else ""}${Money.formatQty(m.qtyDelta)}", if (pos) EmeraldPay else RoseDanger, if (pos) EmeraldBg else RoseBg)
                            }
                        }
                    }
                }
            } else if (visible.isEmpty()) {
                EmptyBox(Icons.Default.Inventory2, "No products yet", "Tap + Add Item or import a CSV spreadsheet.")
            } else {
                LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visible, key = { it.id }) { p ->
                        PosCard(onClick = { editing = p; showEditor = true }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ProductAvatar(p, sizeDp = 42)
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            listOf(p.category, p.barcode, if (p.expiryDateMillis != null) "Exp ${Money.formatDate(p.expiryDateMillis)}" else "").filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(Money.format(p.sellingPriceCents, cur), color = BrandBlue, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"))
                                        StatusBadge(
                                            "${Money.formatQty(p.stockQty)} ${p.unit}",
                                            if (p.stockQty <= 0) RoseDanger else if (p.stockQty <= p.minStock) AmberWarn else EmeraldPay,
                                            if (p.stockQty <= 0) RoseBg else if (p.stockQty <= p.minStock) AmberBg else EmeraldBg
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { adjustTarget = p }) { Text("Adjust Stock") }
                                    TextButton(onClick = { labelTarget = p }) { Text("Barcode") }
                                    IconButton(onClick = { deleteTarget = p }) { Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger) }
                                }
                            }
                        }
                    }
                    if (filtered.size > visible.size) {
                        item {
                            OutlinedButton(onClick = { limit += 80 }, modifier = Modifier.fillMaxWidth()) {
                                Text("Load more (${visible.size} of ${filtered.size})")
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { editing = null; showEditor = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Add Item", fontWeight = FontWeight.Bold) },
            containerColor = BrandBlue,
            contentColor = androidx.compose.ui.graphics.Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    if (showEditor) {
        ProductEditorDialog(
            cur = cur,
            existing = editing,
            shopId = shop.id,
            onScanBarcode = onOpenScannerForBarcode,
            onNotify = onNotify,
            onDismiss = { showEditor = false },
            onSave = { onSaveProduct(it); showEditor = false }
        )
    }

    adjustTarget?.let { p ->
        var isRemove by remember(p.id) { mutableStateOf(false) }
        var qtyStr by remember(p.id) { mutableStateOf("") }
        var reason by remember(p.id) { mutableStateOf("Stock count") }
        AlertDialog(
            onDismissRequest = { adjustTarget = null },
            title = { Text("Adjust ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Current stock: ${Money.formatQty(p.stockQty)} ${p.unit}", color = InkMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosChip("+ Add Stock", !isRemove, { isRemove = false })
                        PosChip("- Remove Stock", isRemove, { isRemove = true })
                    }
                    OutlinedTextField(
                        value = qtyStr,
                        onValueChange = { qtyStr = it },
                        label = { Text(if (isRemove) "Remove Qty (${p.unit})" else "Add Qty (${p.unit})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = (qtyStr.toDoubleOrNull() ?: 0.0) > 0.0,
                    onClick = {
                        val raw = qtyStr.toDoubleOrNull() ?: 0.0
                        val delta = if (isRemove) -kotlin.math.abs(raw) else kotlin.math.abs(raw)
                        if (delta != 0.0) onAdjustStock(p, delta, reason)
                        adjustTarget = null
                    }
                ) { Text(s.save) }
            },
            dismissButton = { TextButton(onClick = { adjustTarget = null }) { Text(s.cancel) } }
        )
    }

    labelTarget?.let { p ->
        val generatedCode = remember(p.id, p.barcode) { p.barcode.ifBlank { BarcodeUtils.generateEan13() } }
        val bmp = remember(generatedCode, p.name) {
            BarcodeUtils.generateLabelBitmap(shop.name, p.name, Money.format(p.sellingPriceCents, cur), generatedCode)
        }
        AlertDialog(
            onDismissRequest = { labelTarget = null },
            title = { Text("Barcode Label") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = "Barcode", modifier = Modifier.fillMaxWidth().height(170.dp))
                    if (p.barcode.isBlank()) {
                        OutlinedButton(
                            onClick = {
                                onSaveProduct(p.copy(barcode = generatedCode))
                                labelTarget = p.copy(barcode = generatedCode)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Save, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Barcode ($generatedCode) to Product")
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            ThermalPrinter.printBitmap(context, shop, bmp)
                                .onSuccess { onNotify("Thermal label printed!") }
                                .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                        }
                    }) {
                        Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Print Label")
                    }
                    TextButton(onClick = { labelTarget = null }) { Text(s.close) }
                }
            }
        )
    }

    deleteTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${p.name}?") },
            text = { Text("Past sales history remains safe.") },
            confirmButton = {
                Button(onClick = { onDeleteProduct(p.id); deleteTarget = null }, colors = ButtonDefaults.buttonColors(containerColor = RoseDanger)) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) } }
        )
    }
}

@Composable
private fun ProductEditorDialog(
    cur: String,
    existing: ProductEntity?,
    shopId: String,
    onScanBarcode: ((String) -> Unit) -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (ProductEntity) -> Unit
) {
    val context = LocalContext.current
    val isNew = existing == null || existing.id.isBlank()
    val draftId = remember(existing?.id) { existing?.id?.takeIf { it.isNotBlank() } ?: "prd_${UUID.randomUUID().toString().replace("-", "").take(16)}" }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var barcode by remember { mutableStateOf(existing?.barcode.orEmpty()) }
    var sku by remember { mutableStateOf(existing?.sku.orEmpty()) }
    var extraBarcodes by remember { mutableStateOf(existing?.extraBarcodes.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: "General") }
    var brand by remember { mutableStateOf(existing?.brand.orEmpty()) }
    var unit by remember { mutableStateOf(existing?.unit ?: "pcs") }
    var costStr by remember { mutableStateOf(existing?.purchasePriceCents?.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var sellStr by remember { mutableStateOf(existing?.sellingPriceCents?.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var wsStr by remember { mutableStateOf(existing?.wholesalePriceCents?.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var wsMinStr by remember { mutableStateOf(existing?.wholesaleMinQty?.takeIf { it > 0 }?.toString().orEmpty()) }
    var stockStr by remember { mutableStateOf(if (isNew) "" else Money.formatQty(existing.stockQty)) }
    var minStr by remember { mutableStateOf(existing?.minStock?.let { Money.formatQty(it) } ?: "5") }
    var expStr by remember { mutableStateOf(existing?.expiryDateMillis?.let { Money.formatDate(it) }.orEmpty()) }
    var supplier by remember { mutableStateOf(existing?.supplierName.orEmpty()) }
    var imagePath by remember { mutableStateOf(existing?.imagePath.orEmpty()) }
    var showAdvanced by remember { mutableStateOf(false) }
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            MediaStoreHelper.saveProductImage(context, uri, draftId)
                .onSuccess { path ->
                    imagePath = path
                    onNotify("Product photo attached")
                }
                .onFailure { onNotify(it.localizedMessage ?: "Could not load photo") }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (isNew) "Add Product" else "Edit Product", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Essential 3 fields only — fast & clean!
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Item Name*") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = sellStr,
                        onValueChange = { sellStr = it },
                        label = { Text("Price ($cur)*", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = stockStr,
                        onValueChange = { stockStr = it },
                        label = { Text("Stock", maxLines = 1) },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.9f)
                    )
                }
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text("Barcode (Optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { barcode = BarcodeUtils.generateEan13() }) { Icon(Icons.Default.AutoFixHigh, "Generate EAN-13", tint = BrandBlue) }
                            IconButton(onClick = { onScanBarcode { barcode = it } }) { Icon(Icons.Default.QrCodeScanner, "Scan", tint = BrandBlue) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // Expandable Advanced Options toggle — keeps Add Product ultra-simple!
                Surface(
                    onClick = { showAdvanced = !showAdvanced },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (showAdvanced) "Hide More Options" else "More Options (Photo, Cost, Wholesale, Category...)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = BrandBlue,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = BrandBlue
                        )
                    }
                }

                if (showAdvanced) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val bmp = remember(imagePath) { if (imagePath.isNotBlank()) MediaStoreHelper.loadBitmap(imagePath) else null }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Product photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(50.dp).background(BrandBlueSoft, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Image, null, tint = BrandBlue)
                            }
                        }
                        OutlinedButton(
                            onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (imagePath.isBlank()) "Add Photo" else "Change Photo")
                        }
                        if (imagePath.isNotBlank()) {
                            IconButton(onClick = { imagePath = "" }) {
                                Icon(Icons.Default.DeleteOutline, "Remove photo", tint = RoseDanger)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = costStr, onValueChange = { costStr = it }, label = { Text("Cost ($cur)", maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = minStr, onValueChange = { minStr = it }, label = { Text("Low Alert", maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = wsStr, onValueChange = { wsStr = it }, label = { Text("Wholesale", maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = wsMinStr, onValueChange = { wsMinStr = it }, label = { Text("Min WS Qty", maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit", maxLines = 1) }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category", maxLines = 1) }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1.3f))
                    }
                    OutlinedTextField(value = sku, onValueChange = { sku = it }, label = { Text("SKU") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = extraBarcodes, onValueChange = { extraBarcodes = it }, label = { Text("Extra Barcodes") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = supplier, onValueChange = { supplier = it }, label = { Text("Supplier") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = expStr, onValueChange = { expStr = it }, label = { Text("Expiry Date (DD/MM/YYYY)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                onClick = {
                    val expMs = if (expStr.isBlank() || expStr == "-") null else runCatching { df.parse(expStr.trim())?.time }.getOrNull()
                    val base = existing ?: ProductEntity(id = draftId, shopId = shopId, name = name.trim())
                    onSave(
                        base.copy(
                            id = draftId,
                            shopId = shopId,
                            name = name.trim(),
                            barcode = barcode.trim(),
                            sku = sku.trim(),
                            extraBarcodes = extraBarcodes.trim(),
                            category = category.trim().ifBlank { "General" },
                            brand = brand.trim(),
                            unit = unit.trim().ifBlank { "pcs" },
                            purchasePriceCents = Money.parseToCents(costStr),
                            sellingPriceCents = Money.parseToCents(sellStr),
                            wholesalePriceCents = Money.parseToCents(wsStr),
                            wholesaleMinQty = wsMinStr.toDoubleOrNull() ?: 0.0,
                            stockQty = stockStr.toDoubleOrNull() ?: 0.0,
                            minStock = minStr.toDoubleOrNull() ?: 5.0,
                            expiryDateMillis = expMs,
                            supplierName = supplier.trim(),
                            imagePath = imagePath
                        )
                    )
                }
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
