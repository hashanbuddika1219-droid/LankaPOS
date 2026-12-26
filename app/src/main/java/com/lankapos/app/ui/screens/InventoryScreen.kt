package com.lankapos.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.core.BarcodeUtils
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.core.Money
import com.lankapos.app.core.UnitUtils
import com.lankapos.app.data.local.ProductEntity
import com.lankapos.app.data.local.ProductStatsRow
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.data.local.StockMovementEntity
import com.lankapos.app.data.local.SupplierEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.EmptyBox
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.components.rememberCachedBitmap
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

private data class ProductDraftRow(
    val id: String = "prd_${UUID.randomUUID().toString().replace("-", "").take(16)}",
    val name: String = "",
    val sellStr: String = "",
    val unit: String = "pcs",
    val stockStr: String = "",
    val barcode: String = "",
    val costStr: String = "",
    val wsStr: String = "",
    val wsMinStr: String = "",
    val minStr: String = "5",
    val category: String = "General",
    val supplier: String = "",
    val sku: String = "",
    val extraBarcodes: String = "",
    val brand: String = "",
    val expStr: String = "",
    val imagePath: String = "",
    val showAdvanced: Boolean = false,
    val isSaved: Boolean = false
)

@Composable
fun InventoryScreen(
    shop: ShopEntity,
    businessProfile: com.lankapos.app.core.BusinessTypeProfile = com.lankapos.app.core.BusinessProfileCatalog.DEFAULT_PROFILE,
    products: List<ProductEntity>,
    totalMatches: Int,
    stats: ProductStatsRow,
    search: String,
    tab: Int,
    categories: List<String>,
    suppliers: List<SupplierEntity>,
    movements: List<StockMovementEntity>,
    prefillBarcode: String?,
    barcodeLabelConfig: com.lankapos.app.core.BarcodeLabelConfig = com.lankapos.app.core.BarcodeLabelConfig(),
    onSaveBarcodeLabelConfig: (com.lankapos.app.core.BarcodeLabelConfig) -> Unit = {},
    onConsumePrefill: () -> Unit,
    onSearchChange: (String) -> Unit,
    onTabChange: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onFindByBarcode: suspend (String) -> ProductEntity?,
    onExportAllProducts: suspend () -> List<ProductEntity>,
    onOpenScannerForBarcode: ((String) -> Unit) -> Unit,
    onSaveProduct: (ProductEntity) -> Unit,
    onSaveProductsBatch: (List<ProductEntity>) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onAdjustStock: (ProductEntity, Double, String) -> Unit,
    onImportCsv: (String) -> Unit,
    onImportSpreadsheet: (ByteArray, String) -> Unit = { bytes, _ -> onImportCsv(bytes.toString(Charsets.UTF_8)) },
    onToggleFavorite: (ProductEntity) -> Unit = { onSaveProduct(it.copy(isFavorite = !it.isFavorite)) },
    onOpenBarcodeStudio: () -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = shop.currency
    val listState = rememberLazyListState()
    var showRapidAdd by remember { mutableStateOf(false) }
    var rapidInitialBarcode by remember { mutableStateOf<String?>(null) }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var adjustTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var labelTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var showBulkImportDialog by remember { mutableStateOf(false) }

    val spreadsheetLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val fileName = runCatching {
                    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty()
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                bytes to fileName
            }.onSuccess { (bytes, name) ->
                if (bytes.isNotEmpty()) {
                    showBulkImportDialog = false
                    onImportSpreadsheet(bytes, name)
                } else {
                    onNotify("Selected file is empty")
                }
            }.onFailure { onNotify("Could not read selected file") }
        }
    }

    LaunchedEffect(prefillBarcode) {
        if (!prefillBarcode.isNullOrBlank()) {
            rapidInitialBarcode = prefillBarcode
            showRapidAdd = true
            onConsumePrefill()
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

    val categoryOptions = remember(categories, businessProfile.id) {
        (categories.filter { it != "All" } + businessProfile.defaultCategories + UnitUtils.DEFAULT_CATEGORIES)
            .distinctBy { it.lowercase() }
            .map { PosDropdownOption(it, it) }
    }
    val supplierOptions = remember(suppliers) {
        listOf(PosDropdownOption("", "None")) + suppliers.map {
            PosDropdownOption(it.name, it.name, it.phone)
        }
    }

    // Full-screen Rapid Batch Add Mode (stays open until user explicitly exits!)
    if (showRapidAdd) {
        RapidProductEntryScreen(
            cur = cur,
            shopId = shop.id,
            initialBarcode = rapidInitialBarcode,
            categoryOptions = categoryOptions,
            supplierOptions = supplierOptions,
            onFindByBarcode = onFindByBarcode,
            onScanBarcode = onOpenScannerForBarcode,
            onSaveBatch = onSaveProductsBatch,
            onNotify = onNotify,
            onClose = {
                rapidInitialBarcode = null
                showRapidAdd = false
            }
        )
        return
    }

    // Full-screen Edit Existing Product Mode
    editingProduct?.let { existing ->
        FullScreenEditProductScreen(
            cur = cur,
            existing = existing,
            shopId = shop.id,
            categoryOptions = categoryOptions,
            supplierOptions = supplierOptions,
            onScanBarcode = onOpenScannerForBarcode,
            onNotify = onNotify,
            onBack = { editingProduct = null },
            onSave = {
                onSaveProduct(it)
                editingProduct = null
            }
        )
        return
    }

    val catalogHeading = if (businessProfile.terminology.navCatalog == "Inventory") s.navInventory else businessProfile.terminology.navCatalog

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(catalogHeading, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
                            val countText = if (stats.totalCount == 1) "1 ${businessProfile.terminology.itemSingular.lowercase()}" else "${stats.totalCount} ${businessProfile.terminology.itemPlural.lowercase()}"
                            Text(
                                if (businessProfile.terminology.trackPhysicalStock) "$countText • Value: ${Money.format(stats.stockValueCents, cur)}"
                                else "$countText • ${businessProfile.iconEmoji} ${businessProfile.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSubtle
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = onOpenBarcodeStudio) {
                                Icon(Icons.Default.QrCode2, "Barcode Labels & Print", tint = EmeraldPay)
                            }
                            FilledTonalButton(
                                onClick = { showBulkImportDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = BrandBlueSoft,
                                    contentColor = BrandBlueDark
                                )
                            ) {
                                Icon(Icons.Default.TableChart, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Excel / Import", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = search,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Search name, SKU, barcode") },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = BrandBlue) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { onSearchChange("") }) {
                                        Icon(Icons.Default.Close, "Clear", modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        onOpenScannerForBarcode { scanned ->
                                            val code = scanned.trim()
                                            if (code.isNotEmpty()) {
                                                onTabChange(0)
                                                onSearchChange(code)
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, "Scan Barcode", tint = BrandBlue)
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            0 to "${s.all} (${stats.totalCount})",
                            5 to "★ Pinned (${stats.pinnedCount})",
                            1 to "${s.lowStock} (${stats.lowStockCount})",
                            2 to "${s.outOfStock} (${stats.outOfStockCount})",
                            3 to "${s.expiringSoon} (${stats.expiringCount})",
                            4 to "${s.expired} (${stats.expiredCount})",
                            6 to "Movements"
                        ).forEach { (tabIndex, label) ->
                            item(key = "inv_tab_$tabIndex") {
                                PosChip(label = label, selected = tab == tabIndex, onClick = { onTabChange(tabIndex) })
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

            if (tab == 6) {
                if (movements.isEmpty()) {
                    EmptyBox(Icons.Default.History, "No stock movements yet", "Sales, purchases, and adjustments appear here.")
                } else {
                    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(movements, key = { it.id }, contentType = { "movement" }) { m ->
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
                }
            } else if (products.isEmpty()) {
                val q = search.trim()
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyBox(
                        icon = if (tab == 5) Icons.Default.Star else Icons.Default.Inventory2,
                        title = if (q.isNotEmpty()) "No item matches \"$q\"" else if (tab == 5) "No pinned items yet" else "No products yet",
                        subtitle = if (q.isNotEmpty()) "Tap below to add a new product with this code right away."
                        else if (tab == 5) "Tap ★ Pin on any fast-moving product to keep it on top."
                        else "Tap + Add Items to scan & add products rapidly, or tap Excel / Import."
                    )
                    if (q.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                rapidInitialBarcode = q
                                showRapidAdd = true
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add New Product ($q)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 108.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(products, key = { it.id }, contentType = { "inv_card" }) { p ->
                        val breakdown = UnitUtils.breakdownSummary(p.unit, p.sellingPriceCents, cur)
                        PosCard(onClick = { editingProduct = p }) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ProductAvatar(p, sizeDp = 42)
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            p.name,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            listOf(p.category, p.barcode, if (p.expiryDateMillis != null) "Exp ${Money.formatDate(p.expiryDateMillis)}" else "").filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall, color = InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "${Money.format(p.sellingPriceCents, cur)}/${p.unit}",
                                            color = BrandBlue,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum")
                                        )
                                        StatusBadge(
                                            "${Money.formatQty(p.stockQty)} ${p.unit}",
                                            if (p.stockQty <= 0) RoseDanger else if (p.stockQty <= p.minStock) AmberWarn else EmeraldPay,
                                            if (p.stockQty <= 0) RoseBg else if (p.stockQty <= p.minStock) AmberBg else EmeraldBg
                                        )
                                    }
                                }
                                if (breakdown.isNotBlank()) {
                                    Surface(
                                        color = BrandBlueSoft.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = breakdown,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = BrandBlueDark,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { onToggleFavorite(p) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            if (p.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                            contentDescription = if (p.isFavorite) "Unpin" else "Pin",
                                            tint = if (p.isFavorite) Color(0xFFF59E0B) else InkSubtle,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (p.isFavorite) "Pinned" else "Pin",
                                            color = if (p.isFavorite) Color(0xFFD97706) else InkMuted,
                                            fontWeight = if (p.isFavorite) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { adjustTarget = p }) { Text("Adjust Stock") }
                                        TextButton(onClick = { labelTarget = p }) { Text("Barcode") }
                                        IconButton(onClick = { deleteTarget = p }) { Icon(Icons.Default.DeleteOutline, s.delete, tint = RoseDanger) }
                                    }
                                }
                            }
                        }
                    }
                    if (totalMatches > products.size) {
                        item(key = "inv_load_more") {
                            OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                                Text("Load more (${products.size} of $totalMatches)")
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { rapidInitialBarcode = null; showRapidAdd = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Add Items", fontWeight = FontWeight.Bold) },
            containerColor = BrandBlue,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }

    adjustTarget?.let { p ->
        var isRemove by remember(p.id) { mutableStateOf(false) }
        var qtyStr by remember(p.id) { mutableStateOf("") }
        var enteredUnit by remember(p.id) { mutableStateOf(p.unit) }
        var reason by remember(p.id) { mutableStateOf("Stock count") }
        val unitChoices = remember(p.unit) { UnitUtils.compatibleUnits(p.unit).map { PosDropdownOption(it, it) } }
        AlertDialog(
            onDismissRequest = { adjustTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Adjust ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Current stock: ${Money.formatQty(p.stockQty)} ${p.unit}", color = InkMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosChip("+ Add Stock", !isRemove, { isRemove = false })
                        PosChip("- Remove Stock", isRemove, { isRemove = true })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = qtyStr,
                            onValueChange = { qtyStr = it },
                            label = { Text(if (isRemove) "Remove Qty" else "Add Qty") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.3f)
                        )
                        if (unitChoices.size > 1) {
                            PosDropdownField(
                                label = "Unit",
                                selectedLabel = enteredUnit,
                                options = unitChoices,
                                onSelect = { enteredUnit = it.value },
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                    }
                    val raw = qtyStr.toDoubleOrNull() ?: 0.0
                    if (raw > 0.0 && enteredUnit != p.unit) {
                        val conv = UnitUtils.convertQty(raw, enteredUnit, p.unit)
                        Text("= ${Money.formatQty(conv)} ${p.unit}", style = MaterialTheme.typography.labelMedium, color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                }
            },
            confirmButton = {
                Button(
                    enabled = (qtyStr.toDoubleOrNull() ?: 0.0) > 0.0,
                    onClick = {
                        val raw = qtyStr.toDoubleOrNull() ?: 0.0
                        val converted = UnitUtils.convertQty(kotlin.math.abs(raw), enteredUnit, p.unit)
                        val delta = if (isRemove) -converted else converted
                        if (delta != 0.0) onAdjustStock(p, delta, reason)
                        adjustTarget = null
                    }
                ) { Text(s.save) }
            },
            dismissButton = { TextButton(onClick = { adjustTarget = null }) { Text(s.cancel) } }
        )
    }

    labelTarget?.let { p ->
        SingleItemBarcodeDialog(
            shop = shop,
            product = p,
            savedConfig = barcodeLabelConfig,
            onSaveConfig = onSaveBarcodeLabelConfig,
            onSaveBarcode = { code ->
                val updated = p.copy(barcode = code)
                onSaveProduct(updated)
                labelTarget = updated
            },
            onOpenBatchStudio = onOpenBarcodeStudio,
            onNotify = onNotify,
            onDismiss = { labelTarget = null }
        )
    }

    if (showBulkImportDialog) {
        AlertDialog(
            onDismissRequest = { showBulkImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.TableChart, null, tint = BrandBlue)
                    Column {
                        Text("Bulk Import & Templates", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Text("Excel හා Phone මගින් එක පාර බඩු ඇඩ් කරන්න", fontSize = 11.5.sp, color = InkSubtle)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // STEP 1: IMPORT FILLED FILE
                    Surface(
                        color = BrandBlueSoft,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("1. Import Filled File (Excel / Phone)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = BrandBlueDark)
                            Text(
                                "Fill කළ .xlsx (Excel / Sheets) හෝ Phone Form එකෙන් save කළ .csv file එක මෙතනින් තෝරන්න.",
                                fontSize = 12.sp,
                                color = InkMuted
                            )
                            Button(
                                onClick = { spreadsheetLauncher.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose File & Import (.xlsx / .csv)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // STEP 2: EXCEL SAMPLE (PC / EXCEL / GOOGLE SHEETS)
                    PosCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("2. Excel Sample File (PC / Excel)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            Text(
                                "Computer / Excel / Google Sheets වලින් බඩු ටික Type කරන්න පහසු Sample .xlsx file එක (උදාහරණ 5ක් + සිංහල Guide සහිතයි).",
                                fontSize = 12.sp,
                                color = InkSubtle
                            )
                            OutlinedButton(
                                onClick = {
                                    ReceiptAndReportExporter.downloadExcelProductTemplate(context)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved ZELVO-Excel-Product-Template.xlsx in Downloads/ZELVO ✓" else "Excel Sample ready ✓")
                                        }
                                        .onFailure { onNotify("Could not generate Excel sample") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                                Spacer(Modifier.width(6.dp))
                                Text("Download Excel Sample (.xlsx)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // STEP 3: PHONE SAMPLE FILL FILES (HTML EASY-FILL + COMPACT MOBILE SHEET)
                    PosCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("3. Phone Sample Fill (පෝන් එකෙන් Fill කරන්න)", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            Text(
                                "Excel නැතුව පෝන් එකේ Chrome වලින්ම බඩු Type කරලා Import File එක හදාගන්න (හෝ Mobile Sheet එක ගන්න).",
                                fontSize = 12.sp,
                                color = InkSubtle
                            )
                            Button(
                                onClick = {
                                    ReceiptAndReportExporter.downloadPhoneEasyFillForm(
                                        context = context,
                                        shopName = shop.name,
                                        currency = cur,
                                        categories = categories
                                    ).onSuccess { saved ->
                                        onNotify(if (saved) "Saved ZELVO-Phone-Product-Fill.html in Downloads/ZELVO! Open in Chrome ✓" else "Phone Fill Form ready — open in Chrome ✓")
                                    }.onFailure { onNotify("Could not generate Phone form") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Smartphone, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download Phone Easy-Fill Form", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    ReceiptAndReportExporter.downloadPhoneCompactTemplate(context)
                                        .onSuccess { saved ->
                                            onNotify(if (saved) "Saved ZELVO-Phone-Sheet-Template.xlsx in Downloads/ZELVO ✓" else "Phone Sheet Template ready ✓")
                                        }
                                        .onFailure { onNotify("Could not generate Phone sheet") }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                                Spacer(Modifier.width(6.dp))
                                Text("Phone Compact Sheet (.xlsx • 7 Cols)", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }

                    // STEP 4: EXPORT CURRENT INVENTORY TO EXCEL (.xlsx)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val all = onExportAllProducts()
                                ReceiptAndReportExporter.exportInventoryExcelXlsx(context, all)
                                    .onSuccess { saved ->
                                        onNotify(if (saved) "Exported ${all.size} items to Downloads/ZELVO ✓" else "Exported ${all.size} items (.xlsx) ✓")
                                    }
                                    .onFailure { onNotify("Export failed") }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileDownload, null, modifier = Modifier.size(16.dp), tint = BrandBlue)
                        Spacer(Modifier.width(6.dp))
                        Text("Export All Inventory to Excel (.xlsx)", fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBulkImportDialog = false }) { Text("Close") }
            }
        )
    }

    deleteTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete ${p.name}?") },
            text = { Text("Past sales history remains safe.") },
            confirmButton = {
                Button(onClick = { onDeleteProduct(p.id); deleteTarget = null }, colors = ButtonDefaults.buttonColors(containerColor = RoseDanger)) { Text(s.delete) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) } }
        )
    }
}

/**
 * Full-screen Rapid Batch Product Entry screen:
 * - Never closes accidentally on tap/save/scan — stays open while adding 10, 50, or 500 items downward!
 * - Tap '+' to save current row & immediately add a fresh row right underneath (auto-scrolls down).
 * - Tap 'Scan +' to scan a barcode and immediately start the next item row.
 * - Includes Unit Dropdown (▼) with live auto-calculated sub-unit rates (kg/g, L/ml, m/cm/ft, doz/pcs),
 *   Category Dropdown (▼), and Supplier Dropdown (▼).
 */
@Composable
private fun RapidProductEntryScreen(
    cur: String,
    shopId: String,
    initialBarcode: String?,
    categoryOptions: List<PosDropdownOption>,
    supplierOptions: List<PosDropdownOption>,
    onFindByBarcode: suspend (String) -> ProductEntity?,
    onScanBarcode: ((String) -> Unit) -> Unit,
    onSaveBatch: (List<ProductEntity>) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }
    val unitOptions = remember { UnitUtils.ALL_UNITS.map { PosDropdownOption(it, it) } }

    var rows by remember {
        mutableStateOf(listOf(ProductDraftRow(barcode = initialBarcode.orEmpty())))
    }
    var totalSavedSession by remember { mutableIntStateOf(0) }
    var askExitConfirm by remember { mutableStateOf(false) }
    var photoTargetRowId by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val rowId = photoTargetRowId
        if (uri != null && rowId != null) {
            MediaStoreHelper.saveProductImage(context, uri, rowId)
                .onSuccess { path ->
                    rows = rows.map { if (it.id == rowId) it.copy(imagePath = path, isSaved = false) else it }
                    onNotify("Photo attached")
                }
                .onFailure { onNotify(it.localizedMessage ?: "Could not load photo") }
        }
        photoTargetRowId = null
    }

    fun rowToEntity(r: ProductDraftRow): ProductEntity {
        val expMs = if (r.expStr.isBlank() || r.expStr == "-") null else runCatching { df.parse(r.expStr.trim())?.time }.getOrNull()
        return ProductEntity(
            id = r.id,
            shopId = shopId,
            name = r.name.trim(),
            barcode = r.barcode.trim(),
            sku = r.sku.trim(),
            extraBarcodes = r.extraBarcodes.trim(),
            category = r.category.trim().ifBlank { "General" },
            brand = r.brand.trim(),
            unit = r.unit.trim().ifBlank { "pcs" },
            purchasePriceCents = Money.parseToCents(r.costStr),
            sellingPriceCents = Money.parseToCents(r.sellStr),
            wholesalePriceCents = Money.parseToCents(r.wsStr),
            wholesaleMinQty = r.wsMinStr.toDoubleOrNull() ?: 0.0,
            stockQty = r.stockStr.toDoubleOrNull() ?: 0.0,
            minStock = r.minStr.toDoubleOrNull() ?: 5.0,
            expiryDateMillis = expMs,
            supplierName = r.supplier.trim(),
            imagePath = r.imagePath
        )
    }

    fun saveUnsavedRows(appendNewBlankAfter: Boolean = false): Int {
        val toSave = rows.filter { !it.isSaved && it.name.isNotBlank() }
        if (toSave.isNotEmpty()) {
            onSaveBatch(toSave.map { rowToEntity(it) })
            totalSavedSession += toSave.size
            rows = rows.map { if (!it.isSaved && it.name.isNotBlank()) it.copy(isSaved = true) else it }
        }
        if (appendNewBlankAfter) {
            val lastUnit = rows.lastOrNull()?.unit ?: "pcs"
            val lastCat = rows.lastOrNull()?.category ?: "General"
            val lastSup = rows.lastOrNull()?.supplier.orEmpty()
            rows = rows + ProductDraftRow(unit = lastUnit, category = lastCat, supplier = lastSup)
            scope.launch {
                listState.animateScrollToItem(rows.lastIndex)
            }
        }
        return toSave.size
    }

    fun handleScanNext() {
        onScanBarcode { code ->
            val clean = code.trim()
            if (clean.isEmpty()) return@onScanBarcode
            scope.launch {
                val dup = onFindByBarcode(clean)
                if (dup != null) {
                    onNotify("Already in inventory: ${dup.name}")
                }
            }
            val last = rows.lastOrNull()
            if (last != null && !last.isSaved && last.barcode.isBlank() && last.name.isBlank()) {
                rows = rows.dropLast(1) + last.copy(barcode = clean)
            } else {
                // Auto-save any completed unsaved row, then append a new row prefilled with the scanned barcode
                saveUnsavedRows(appendNewBlankAfter = false)
                val lastUnit = rows.lastOrNull()?.unit ?: "pcs"
                val lastCat = rows.lastOrNull()?.category ?: "General"
                val lastSup = rows.lastOrNull()?.supplier.orEmpty()
                rows = rows + ProductDraftRow(barcode = clean, unit = lastUnit, category = lastCat, supplier = lastSup)
                scope.launch { listState.animateScrollToItem(rows.lastIndex) }
            }
        }
    }

    val unsavedValidCount = rows.count { !it.isSaved && it.name.isNotBlank() }

    fun requestClose() {
        if (unsavedValidCount > 0) askExitConfirm = true
        else onClose()
    }

    BackHandler { requestClose() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            TopBarHeader(
                title = "Add Products",
                onBack = { requestClose() },
                actions = {
                    if (totalSavedSession > 0) {
                        StatusBadge("$totalSavedSession saved", EmeraldPay, EmeraldBg)
                        Spacer(Modifier.width(4.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { handleScanNext() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = BrandBlueTint, contentColor = BrandBlue),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, "Scan Next Item", modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            val saved = saveUnsavedRows(appendNewBlankAfter = false)
                            if (saved == 0) onNotify("Enter Item Name first")
                        },
                        enabled = unsavedValidCount > 0,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Text(if (unsavedValidCount > 1) "Save ($unsavedValidCount)" else "Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                }
            )

            // Helpful sticky tip bar
            Surface(color = BrandBlueSoft, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Scan & add items downward — tap + to add next item without leaving!",
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandBlueDark,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(rows, key = { _, r -> r.id }) { idx, row ->
                    val sellCents = Money.parseToCents(row.sellStr)
                    val breakdown = UnitUtils.breakdownSummary(row.unit, sellCents, cur)

                    PosCard(
                        borderColor = if (row.isSaved) EmeraldPay else if (idx == rows.lastIndex) BrandBlue else null
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Compact Row Header (#1, Saved badge, Scan, Delete)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        color = if (row.isSaved) EmeraldBg else BrandBlueTint,
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            "#${idx + 1}",
                                            color = if (row.isSaved) EmeraldPay else BrandBlueDark,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                    if (row.isSaved) {
                                        StatusBadge("Saved ✓", EmeraldPay, EmeraldBg)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!row.isSaved && row.name.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                onSaveBatch(listOf(rowToEntity(row)))
                                                totalSavedSession++
                                                rows = rows.map { if (it.id == row.id) it.copy(isSaved = true) else it }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) {
                                            Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("Save", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (rows.size > 1) {
                                        IconButton(
                                            onClick = { rows = rows.filterNot { it.id == row.id } },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Default.Close, "Remove row", tint = InkSubtle, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }

                            // 1. Item Name
                            OutlinedTextField(
                                value = row.name,
                                onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(name = v, isSaved = false) else it } },
                                label = { Text("Item Name*") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            // 2. Selling Price + Unit Dropdown (▼)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = row.sellStr,
                                    onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(sellStr = v, isSaved = false) else it } },
                                    label = { Text("Price / 1 ${row.unit} ($cur)*", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1.35f)
                                )
                                PosDropdownField(
                                    label = "Unit",
                                    selectedLabel = row.unit,
                                    options = unitOptions,
                                    allowCustom = true,
                                    customHint = "custom unit",
                                    onSelect = { opt -> rows = rows.map { if (it.id == row.id) it.copy(unit = opt.value, isSaved = false) else it } },
                                    modifier = Modifier.weight(0.85f)
                                )
                            }

                            // Live Auto-Calculated Sub-Unit Rates (kg→g, m→cm/ft, L→ml, doz→pcs)
                            if (breakdown.isNotBlank()) {
                                Surface(color = EmeraldBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        breakdown,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = EmeraldPay,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            // 3. Stock + Barcode (Scan / Auto-Gen)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = row.stockStr,
                                    onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(stockStr = v, isSaved = false) else it } },
                                    label = { Text("Stock (${row.unit})", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(0.85f)
                                )
                                OutlinedTextField(
                                    value = row.barcode,
                                    onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(barcode = v, isSaved = false) else it } },
                                    label = { Text("Barcode", maxLines = 1) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    trailingIcon = {
                                        Row {
                                            IconButton(
                                                onClick = {
                                                    val gen = BarcodeUtils.generateEan13()
                                                    rows = rows.map { if (it.id == row.id) it.copy(barcode = gen, isSaved = false) else it }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) { Icon(Icons.Default.AutoFixHigh, "Generate", tint = BrandBlue, modifier = Modifier.size(18.dp)) }
                                            IconButton(
                                                onClick = {
                                                    onScanBarcode { scanned ->
                                                        rows = rows.map { if (it.id == row.id) it.copy(barcode = scanned.trim(), isSaved = false) else it }
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) { Icon(Icons.Default.QrCodeScanner, "Scan", tint = BrandBlue, modifier = Modifier.size(19.dp)) }
                                        }
                                    },
                                    modifier = Modifier.weight(1.45f)
                                )
                            }

                            // Collapsible More Options (Category ▼, Supplier ▼, Photo, Cost, Wholesale, Expiry...)
                            Surface(
                                onClick = { rows = rows.map { if (it.id == row.id) it.copy(showAdvanced = !it.showAdvanced) else it } },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (row.showAdvanced) "Hide More Options" else "More Options (Category, Supplier, Cost, Photo, Expiry...)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = BrandBlue,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        if (row.showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        null, tint = BrandBlue, modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (row.showAdvanced) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val bmp = rememberCachedBitmap(row.imagePath, maxPx = 140)
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Photo",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                    } else {
                                        Box(Modifier.size(46.dp).background(BrandBlueSoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Default.Image, null, tint = BrandBlue)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            photoTargetRowId = row.id
                                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.AddPhotoAlternate, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (row.imagePath.isBlank()) "Add Photo" else "Change Photo")
                                    }
                                    if (row.imagePath.isNotBlank()) {
                                        IconButton(onClick = { rows = rows.map { if (it.id == row.id) it.copy(imagePath = "", isSaved = false) else it } }) {
                                            Icon(Icons.Default.DeleteOutline, "Remove", tint = RoseDanger)
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PosDropdownField(
                                        label = "Category",
                                        selectedLabel = row.category,
                                        options = categoryOptions,
                                        allowCustom = true,
                                        customHint = "new category",
                                        onSelect = { opt -> rows = rows.map { if (it.id == row.id) it.copy(category = opt.value, isSaved = false) else it } },
                                        modifier = Modifier.weight(1f)
                                    )
                                    PosDropdownField(
                                        label = "Supplier",
                                        selectedLabel = row.supplier.ifBlank { "None" },
                                        options = supplierOptions,
                                        allowCustom = true,
                                        customHint = "supplier name",
                                        onSelect = { opt -> rows = rows.map { if (it.id == row.id) it.copy(supplier = opt.value, isSaved = false) else it } },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = row.costStr,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(costStr = v, isSaved = false) else it } },
                                        label = { Text("Cost ($cur)", maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = row.minStr,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(minStr = v, isSaved = false) else it } },
                                        label = { Text("Low Alert", maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = row.wsStr,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(wsStr = v, isSaved = false) else it } },
                                        label = { Text("Wholesale", maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = row.wsMinStr,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(wsMinStr = v, isSaved = false) else it } },
                                        label = { Text("Min WS Qty", maxLines = 1) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = row.sku,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(sku = v, isSaved = false) else it } },
                                        label = { Text("SKU") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = row.brand,
                                        onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(brand = v, isSaved = false) else it } },
                                        label = { Text("Brand") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)
                                    )
                                }
                                OutlinedTextField(
                                    value = row.extraBarcodes,
                                    onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(extraBarcodes = v, isSaved = false) else it } },
                                    label = { Text("Extra Barcodes") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = row.expStr,
                                    onValueChange = { v -> rows = rows.map { if (it.id == row.id) it.copy(expStr = v, isSaved = false) else it } },
                                    label = { Text("Expiry Date (DD/MM/YYYY)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // Inline "+ Add Next Item" card at bottom of list
                item(key = "add_next_inline") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { saveUnsavedRows(appendNewBlankAfter = true) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.3f).height(52.dp)
                        ) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Next Item", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        }
                        OutlinedButton(
                            onClick = { handleScanNext() },
                            border = BorderStroke(1.2.dp, BrandBlue),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(52.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scan Next", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Always-reachable floating '+' button to add the next row downward
        FloatingActionButton(
            onClick = { saveUnsavedRows(appendNewBlankAfter = true) },
            containerColor = EmeraldPay,
            contentColor = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        ) {
            Icon(Icons.Default.Add, "Add Next Item", modifier = Modifier.size(28.dp))
        }
    }

    if (askExitConfirm) {
        AlertDialog(
            onDismissRequest = { askExitConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Unsaved Items ($unsavedValidCount)") },
            text = { Text("Save your $unsavedValidCount unsaved item(s) before leaving?") },
            confirmButton = {
                Button(onClick = {
                    saveUnsavedRows(appendNewBlankAfter = false)
                    askExitConfirm = false
                    onClose()
                }) { Text("Save & Exit") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { askExitConfirm = false }) { Text("Stay") }
                    TextButton(onClick = { askExitConfirm = false; onClose() }) { Text("Discard", color = RoseDanger) }
                }
            }
        )
    }
}

/** Full-screen editor for modifying an existing product cleanly with dropdowns & unit auto-calculator. */
@Composable
private fun FullScreenEditProductScreen(
    cur: String,
    existing: ProductEntity,
    shopId: String,
    categoryOptions: List<PosDropdownOption>,
    supplierOptions: List<PosDropdownOption>,
    onScanBarcode: ((String) -> Unit) -> Unit,
    onNotify: (String) -> Unit,
    onBack: () -> Unit,
    onSave: (ProductEntity) -> Unit
) {
    val context = LocalContext.current
    val unitOptions = remember { UnitUtils.ALL_UNITS.map { PosDropdownOption(it, it) } }
    var name by remember { mutableStateOf(existing.name) }
    var barcode by remember { mutableStateOf(existing.barcode) }
    var sku by remember { mutableStateOf(existing.sku) }
    var extraBarcodes by remember { mutableStateOf(existing.extraBarcodes) }
    var category by remember { mutableStateOf(existing.category.ifBlank { "General" }) }
    var brand by remember { mutableStateOf(existing.brand) }
    var unit by remember { mutableStateOf(existing.unit.ifBlank { "pcs" }) }
    var costStr by remember { mutableStateOf(existing.purchasePriceCents.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var sellStr by remember { mutableStateOf(existing.sellingPriceCents.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var wsStr by remember { mutableStateOf(existing.wholesalePriceCents.takeIf { it > 0L }?.let { Money.formatInput(it) }.orEmpty()) }
    var wsMinStr by remember { mutableStateOf(existing.wholesaleMinQty.takeIf { it > 0 }?.toString().orEmpty()) }
    var stockStr by remember { mutableStateOf(Money.formatQty(existing.stockQty)) }
    var minStr by remember { mutableStateOf(Money.formatQty(existing.minStock)) }
    var expStr by remember { mutableStateOf(existing.expiryDateMillis?.let { Money.formatDate(it) }.orEmpty()) }
    var supplier by remember { mutableStateOf(existing.supplierName) }
    var imagePath by remember { mutableStateOf(existing.imagePath) }
    var showAdvanced by remember { mutableStateOf(true) }
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            MediaStoreHelper.saveProductImage(context, uri, existing.id)
                .onSuccess { path -> imagePath = path; onNotify("Product photo updated") }
                .onFailure { onNotify(it.localizedMessage ?: "Could not load photo") }
        }
    }

    BackHandler { onBack() }

    val sellCents = Money.parseToCents(sellStr)
    val breakdown = UnitUtils.breakdownSummary(unit, sellCents, cur)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader(
            title = "Edit Product",
            onBack = onBack,
            actions = {
                Button(
                    enabled = name.isNotBlank(),
                    shape = RoundedCornerShape(10.dp),
                    onClick = {
                        val expMs = if (expStr.isBlank() || expStr == "-") null else runCatching { df.parse(expStr.trim())?.time }.getOrNull()
                        onSave(
                            existing.copy(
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
                Spacer(Modifier.width(8.dp))
            }
        )

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PosCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name*") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sellStr, onValueChange = { sellStr = it },
                            label = { Text("Price / 1 $unit ($cur)*", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1.3f)
                        )
                        PosDropdownField(
                            label = "Unit", selectedLabel = unit, options = unitOptions,
                            allowCustom = true, customHint = "custom unit",
                            onSelect = { unit = it.value }, modifier = Modifier.weight(0.9f)
                        )
                    }
                    if (breakdown.isNotBlank()) {
                        Surface(color = EmeraldBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(breakdown, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = EmeraldPay, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = stockStr, onValueChange = { stockStr = it }, label = { Text("Stock ($unit)", maxLines = 1) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(0.85f))
                        OutlinedTextField(
                            value = barcode, onValueChange = { barcode = it }, label = { Text("Barcode") }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            trailingIcon = {
                                Row {
                                    IconButton(onClick = { barcode = BarcodeUtils.generateEan13() }) { Icon(Icons.Default.AutoFixHigh, "Generate", tint = BrandBlue) }
                                    IconButton(onClick = { onScanBarcode { barcode = it } }) { Icon(Icons.Default.QrCodeScanner, "Scan", tint = BrandBlue) }
                                }
                            },
                            modifier = Modifier.weight(1.45f)
                        )
                    }
                }
            }

            PosCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Additional Details", fontWeight = FontWeight.Bold)
                        TextButton(onClick = { showAdvanced = !showAdvanced }) { Text(if (showAdvanced) "Hide" else "Show") }
                    }
                    if (showAdvanced) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val bmp = rememberCachedBitmap(imagePath, maxPx = 180)
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)))
                            } else {
                                Box(Modifier.size(54.dp).background(BrandBlueSoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Default.Image, null, tint = BrandBlue) }
                            }
                            OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.AddPhotoAlternate, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp))
                                Text(if (imagePath.isBlank()) "Add Photo" else "Change Photo")
                            }
                            if (imagePath.isNotBlank()) {
                                IconButton(onClick = { imagePath = "" }) { Icon(Icons.Default.DeleteOutline, "Remove", tint = RoseDanger) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PosDropdownField("Category", category, categoryOptions, { category = it.value }, allowCustom = true, customHint = "new category", modifier = Modifier.weight(1f))
                            PosDropdownField("Supplier", supplier.ifBlank { "None" }, supplierOptions, { supplier = it.value }, allowCustom = true, customHint = "supplier name", modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = costStr, onValueChange = { costStr = it }, label = { Text("Cost ($cur)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = minStr, onValueChange = { minStr = it }, label = { Text("Low Alert") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = wsStr, onValueChange = { wsStr = it }, label = { Text("Wholesale") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = wsMinStr, onValueChange = { wsMinStr = it }, label = { Text("Min WS Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = sku, onValueChange = { sku = it }, label = { Text("SKU") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text("Brand") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = extraBarcodes, onValueChange = { extraBarcodes = it }, label = { Text("Extra Barcodes") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = expStr, onValueChange = { expStr = it }, label = { Text("Expiry Date (DD/MM/YYYY)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
