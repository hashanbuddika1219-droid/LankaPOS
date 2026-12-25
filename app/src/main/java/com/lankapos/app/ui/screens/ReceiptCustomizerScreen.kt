package com.lankapos.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.MediaStoreHelper
import com.lankapos.app.data.local.SaleEntity
import com.lankapos.app.data.local.SaleItemEntity
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.export.ReceiptAndReportExporter
import com.lankapos.app.hardware.ThermalPrinter
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.ReceiptPreviewCard
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Full live thermal receipt designer: upload/resize shop logo, adjust alignment/size/paper width,
 * toggle every receipt section, customize header tagline & footer message (EN/SI/TA presets),
 * print real test receipt, or export PDF preview.
 */
@Composable
fun ReceiptCustomizerScreen(
    shop: ShopEntity,
    onSaveShop: (ShopEntity) -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember(shop.id, shop.updatedAt) { mutableStateOf(shop) }

    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            MediaStoreHelper.saveShopLogo(context, uri, shop.id)
                .onSuccess { path ->
                    draft = draft.copy(logoPath = path, showLogo = true)
                    onSaveShop(draft)
                    onNotify("Shop logo updated!")
                }
                .onFailure { onNotify(it.localizedMessage ?: "Could not load logo") }
        }
    }

    val sampleSale = remember(draft) {
        SaleEntity(
            id = "sample", shopId = draft.id, invoiceNumber = "${draft.invoicePrefix.ifBlank { "INV" }}-261224-0001",
            customerName = "Kasun Perera", cashierName = "Admin",
            subtotalCents = 185000L, itemDiscountCents = 5000L, billDiscountCents = 0L,
            taxCents = if (draft.taxEnabled) ((180000L * draft.taxRate) / 100.0).toLong() else 0L,
            grandTotalCents = 180000L + (if (draft.taxEnabled) ((180000L * draft.taxRate) / 100.0).toLong() else 0L),
            totalCostCents = 140000L, profitCents = 40000L,
            paymentMethod = "CASH", cashPaidCents = 200000L, paidAmountCents = 180000L,
            changeAmountCents = if (draft.taxEnabled) (200000L - (180000L + ((180000L * draft.taxRate) / 100.0).toLong())).coerceAtLeast(0L) else 20000L
        )
    }
    val sampleItems = remember {
        listOf(
            SaleItemEntity("s1", "sample", shop.id, "", "Samba Rice 5kg", "", "bag", 1.0, 0.0, 110000L, 135000L, 5000L, 130000L),
            SaleItemEntity("s2", "sample", shop.id, "", "Ceylon Tea 200g", "", "pkt", 1.0, 0.0, 30000L, 50000L, 0L, 50000L)
        )
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Receipt & Logo Customizer", onBack)

        LazyColumn(
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Preview Centered
            item {
                val effMm = remember(draft.paperWidthMm, draft.printerName, draft.printerType) {
                    ThermalPrinter.resolveEffectiveReceiptWidthMm(draft)
                }
                val widthLabel = if (draft.paperWidthMm == 0) "Auto • ${effMm}mm" else "${draft.paperWidthMm}mm"
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("LIVE RECEIPT PREVIEW ($widthLabel)", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = InkSubtle)
                    ReceiptPreviewCard(shop = draft, sale = sampleSale, items = sampleItems)
                }
            }

            // Shop Logo Card
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Shop Logo", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Image, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (draft.logoPath.isBlank()) "Upload Logo" else "Change Logo")
                            }
                            if (draft.logoPath.isNotBlank()) {
                                OutlinedButton(onClick = {
                                    MediaStoreHelper.deleteFileIfExists(draft.logoPath)
                                    draft = draft.copy(logoPath = "")
                                    onSaveShop(draft)
                                }) { Text("Remove", color = RoseDanger) }
                            }
                        }
                        if (draft.logoPath.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("SMALL" to "Small", "MEDIUM" to "Medium", "LARGE" to "Large").forEach { (k, label) ->
                                    PosChip(label, draft.logoSize == k, { draft = draft.copy(logoSize = k) })
                                }
                            }
                        }
                    }
                }
            }

            // Layout & Paper Size
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Paper, Alignment & Text Size", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { PosChip("Auto (Smart)", draft.paperWidthMm == 0, { draft = draft.copy(paperWidthMm = 0) }) }
                            item { PosChip("58mm Paper", draft.paperWidthMm == 58, { draft = draft.copy(paperWidthMm = 58) }) }
                            item { PosChip("80mm Paper", draft.paperWidthMm == 80, { draft = draft.copy(paperWidthMm = 80) }) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PosChip("Center Header", draft.headerAlign == "CENTER", { draft = draft.copy(headerAlign = "CENTER") })
                            PosChip("Left Header", draft.headerAlign == "LEFT", { draft = draft.copy(headerAlign = "LEFT") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("COMPACT" to "Small Font", "NORMAL" to "Normal", "LARGE" to "Large Font").forEach { (k, label) ->
                                PosChip(label, draft.receiptFontSize == k, { draft = draft.copy(receiptFontSize = k) })
                            }
                        }
                        OutlinedTextField(
                            value = draft.headerNote,
                            onValueChange = { draft = draft.copy(headerNote = it.take(120)) },
                            label = { Text("Header Tagline (optional)") },
                            placeholder = { Text("e.g. Quality Grocery Since 2010") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = draft.receiptFooter,
                            onValueChange = { draft = draft.copy(receiptFooter = it.take(200)) },
                            label = { Text("Footer Message") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "Thank you! Come again.",
                                "ස්තුතියි! නැවත පැමිණෙන්න.",
                                "நன்றி! மீண்டும் வருக.",
                                "No returns after 7 days."
                            ).forEach { preset ->
                                item { PosChip(preset.take(18), draft.receiptFooter == preset, { draft = draft.copy(receiptFooter = preset) }) }
                            }
                        }
                    }
                }
            }

            // Show / Hide toggles
            item {
                PosCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Show / Hide Receipt Sections", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(bottom = 6.dp))
                        ToggleRow("Shop Logo", draft.showLogo) { draft = draft.copy(showLogo = it) }
                        ToggleRow("Shop Address", draft.showAddress) { draft = draft.copy(showAddress = it) }
                        ToggleRow("Phone Number", draft.showPhone) { draft = draft.copy(showPhone = it) }
                        ToggleRow("BRN Number", draft.showBrn) { draft = draft.copy(showBrn = it) }
                        ToggleRow("TIN Number", draft.showTin) { draft = draft.copy(showTin = it) }
                        ToggleRow("Date & Time", draft.showDateTime) { draft = draft.copy(showDateTime = it) }
                        ToggleRow("Cashier Name", draft.showCashier) { draft = draft.copy(showCashier = it) }
                        ToggleRow("Customer Name", draft.showCustomer) { draft = draft.copy(showCustomer = it) }
                        ToggleRow("Discounts Breakdown", draft.showDiscounts) { draft = draft.copy(showDiscounts = it) }
                        ToggleRow("Payment / Change / Balance", draft.showPaymentBreakdown) { draft = draft.copy(showPaymentBreakdown = it) }
                        ToggleRow("Invoice Barcode (Code 128)", draft.showBarcode) { draft = draft.copy(showBarcode = it) }
                        ToggleRow("\"Powered by ZELVO\" Footer", draft.showAppBranding) { draft = draft.copy(showAppBranding = it) }
                    }
                }
            }

            // Action Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onSaveShop(draft); onNotify("Receipt design saved!") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Save Receipt Design", fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                onSaveShop(draft)
                                scope.launch {
                                    ThermalPrinter.printReceipt(context, draft, sampleSale, sampleItems)
                                        .onSuccess { onNotify("Sample receipt printed!") }
                                        .onFailure { onNotify(it.localizedMessage ?: "Printer not connected") }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Print, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test Print")
                        }
                        OutlinedButton(
                            onClick = {
                                onSaveShop(draft)
                                ReceiptAndReportExporter.exportInvoicePdf(context, draft, sampleSale, sampleItems)
                                    .onFailure { onNotify("PDF export failed") }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PDF Preview")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
