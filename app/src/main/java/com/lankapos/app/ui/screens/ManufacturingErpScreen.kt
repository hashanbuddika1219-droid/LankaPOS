package com.lankapos.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lankapos.app.data.local.*
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.PosDropdownField
import com.lankapos.app.ui.components.PosDropdownOption
import com.lankapos.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun erpIconVector(icon: String): ImageVector = when (icon) {
    "layout-dashboard" -> Icons.Default.Dashboard
    "boxes" -> Icons.Default.Inventory2
    "warehouse" -> Icons.Default.Warehouse
    "layers" -> Icons.Default.Layers
    "clipboard-list" -> Icons.Default.Assignment
    "file-input" -> Icons.Default.Description
    "package-check" -> Icons.Default.CheckCircle
    "package-minus" -> Icons.Default.Outbound
    "undo-2" -> Icons.Default.Undo
    "factory" -> Icons.Default.Factory
    "package" -> Icons.Default.Inventory
    "shield-check" -> Icons.Default.VerifiedUser
    "gauge" -> Icons.Default.Speed
    "truck" -> Icons.Default.LocalShipping
    "shopping-bag" -> Icons.Default.ShoppingCart
    "calculator" -> Icons.Default.Calculate
    "users" -> Icons.Default.People
    "bar-chart-3" -> Icons.Default.BarChart
    "settings" -> Icons.Default.Settings
    else -> Icons.Default.Folder
}

private fun formatErpTimestamp(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
    }.getOrDefault("")
}

/**
 * Clean Enterprise Manufacturing ERP Workspace (Tab 0: ERP Workspace with single + ADD MENU & dynamic navigation).
 * Tabs 1, 2, 3 render the dedicated Dynamic Menu Manager, Dynamic Module Switcher (19), and Append-Only Audit Trail.
 */
@Composable
fun ManufacturingErpRootScreen(
    shop: ShopEntity,
    section: Int, // 0 = ERP Workspace, 1 = Menu Manager, 2 = Modules (19), 3 = Audit Trail
    settings: ErpSettingsEntity?,
    menus: List<ErpMenuEntity>,
    modules: List<ErpModuleEntity>,
    auditLogs: List<ErpAuditLogEntity>,
    setupRecords: List<ErpSetupRecordEntity>,
    inventoryItems: List<ErpInventoryItemEntity>,
    stockTxns: List<ErpStockTxnEntity>,
    jobOrders: List<ErpJobOrderEntity>,
    jobLines: List<ErpJobLineEntity>,
    opsCallbacks: ErpOpsCallbacks,
    onSwitchSection: (Int) -> Unit,
    onSaveMenu: (
        existing: ErpMenuEntity?,
        name: String,
        icon: String,
        description: String,
        displayOrder: Int,
        parentMenuId: String,
        moduleKey: String,
        allowedRoleIds: List<String>,
        isActive: Boolean
    ) -> Unit,
    onReorderMenus: (List<ErpMenuEntity>) -> Unit,
    onToggleMenuActive: (ErpMenuEntity) -> Unit,
    onArchiveMenu: (ErpMenuEntity) -> Unit,
    onRestoreMenu: (ErpMenuEntity) -> Unit,
    onDeleteMenuPermanent: (ErpMenuEntity) -> Unit,
    onClearSampleMenus: () -> Unit,
    onAddOptionalSampleMenu: () -> Unit,
    onToggleModule: (String, Boolean) -> Unit,
    onOpenBusinessProfiles: () -> Unit
) {
    val liveMenus = remember(menus) { menus.filter { !it.isArchived }.sortedWith(compareBy({ it.displayOrder }, { it.createdAt })) }
    val archivedMenus = remember(menus) { menus.filter { it.isArchived } }
    val activeNavMenus = remember(liveMenus) { liveMenus.filter { it.isActive } }
    val hasSampleMenus = remember(menus) { menus.any { it.isSample } }

    val moduleEnabledMap = remember(modules) {
        ErpModuleCatalog.ALL_MODULES.associate { cat ->
            val saved = modules.firstOrNull { it.moduleKey == cat.key }
            cat.key to (saved?.isEnabled ?: true)
        }
    }
    val enabledModulesCount = remember(moduleEnabledMap) { moduleEnabledMap.values.count { it } }

    var selectedMenuId by remember { mutableStateOf<String?>(null) }
    var manageOverlay by remember { mutableStateOf<String?>(null) } // null | "menus" | "modules" | "setup" | "audit"
    var showManageDropdown by remember { mutableStateOf(false) }

    // Clear manage overlay whenever user taps a bottom tab
    LaunchedEffect(section) {
        manageOverlay = null
    }
    LaunchedEffect(activeNavMenus) {
        if (selectedMenuId != null && activeNavMenus.none { it.id == selectedMenuId }) {
            selectedMenuId = null
        }
    }
    val selectedMenu = activeNavMenus.firstOrNull { it.id == selectedMenuId }

    // Add / Edit Menu Modal State
    var showMenuDialog by remember { mutableStateOf(false) }
    var editingMenu by remember { mutableStateOf<ErpMenuEntity?>(null) }
    var presetModuleKey by remember { mutableStateOf("quality_control") }
    var presetParentId by remember { mutableStateOf("") }

    // Confirmation Dialog States
    var deleteConfirmTarget by remember { mutableStateOf<Pair<ErpMenuEntity, Boolean>?>(null) }
    var confirmClearSample by remember { mutableStateOf(false) }

    fun openAddMenu(modKey: String = "quality_control", parentId: String = "") {
        editingMenu = null
        presetModuleKey = modKey
        presetParentId = parentId
        showMenuDialog = true
    }

    fun openEditMenu(m: ErpMenuEntity) {
        editingMenu = m
        presetModuleKey = m.moduleKey
        presetParentId = m.parentMenuId
        showMenuDialog = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Clean Minimal Top Header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (manageOverlay != null) {
                            IconButton(onClick = { manageOverlay = null }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = BrandBlue)
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(BrandBlueSoft, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Factory, null, tint = BrandBlue, modifier = Modifier.size(19.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (manageOverlay) {
                                    "menus" -> "Menu Manager"
                                    "modules" -> "Modules ($enabledModulesCount/${ErpModuleCatalog.ALL_MODULES.size})"
                                    "setup" -> "Company Setup & Settings"
                                    "audit" -> "Activity Log"
                                    "production" -> "Production & BOM"
                                    "quality_control" -> "Quality Control"
                                    "purchases" -> "Purchasing Pipeline"
                                    "suppliers" -> "Suppliers"
                                    "customers" -> "Customers"
                                    "employees" -> "Employees & Roles"
                                    "costing" -> "Finance & Costing"
                                    else -> shop.name
                                },
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    manageOverlay != null -> shop.name
                                    section == 1 -> "Job Orders & Production"
                                    section == 2 -> "Stock & Warehouses"
                                    section == 3 -> "Reports & Summary"
                                    else -> "Manufacturing ERP • ${settings?.currency ?: shop.currency}"
                                },
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(onClick = { showManageDropdown = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Settings, "Manage ERP", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            DropdownMenu(
                                expanded = showManageDropdown,
                                onDismissRequest = { showManageDropdown = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Company Setup & Custom Fields", fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = { Icon(Icons.Default.Business, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showManageDropdown = false; manageOverlay = "setup" }
                                )
                                DropdownMenuItem(
                                    text = { Text("Menu Manager (${liveMenus.size})", fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = { Icon(Icons.Default.Tune, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showManageDropdown = false; manageOverlay = "menus" }
                                )
                                DropdownMenuItem(
                                    text = { Text("Modules ($enabledModulesCount/19)", fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = { Icon(Icons.Default.Widgets, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showManageDropdown = false; manageOverlay = "modules" }
                                )
                                DropdownMenuItem(
                                    text = { Text("Activity Log", fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = { Icon(Icons.Default.History, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { showManageDropdown = false; manageOverlay = "audit" }
                                )
                                if (hasSampleMenus) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Clear Sample Menu", color = AmberWarn, fontWeight = FontWeight.Bold) },
                                        leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = AmberWarn, modifier = Modifier.size(18.dp)) },
                                        onClick = { showManageDropdown = false; confirmClearSample = true }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onOpenBusinessProfiles, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SwapHoriz, "Switch Business", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            }
        }

        // Route either Manage Overlay OR Clean Daily Tabs (0=Home, 1=Jobs, 2=Stock, 3=Reports)
        when {
            manageOverlay in setOf("setup", "production", "quality_control", "purchases", "suppliers", "customers", "employees", "costing") -> {
                val targetKey = if (manageOverlay == "setup") "settings" else manageOverlay!!
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        ManufacturingErpLiveModuleBody(
                            shop = shop,
                            moduleKey = targetKey,
                            settings = settings,
                            setupRecords = setupRecords,
                            items = inventoryItems,
                            stockTxns = stockTxns,
                            jobOrders = jobOrders,
                            jobLines = jobLines,
                            ops = opsCallbacks
                        )
                    }
                }
            }

            manageOverlay == null && section == 0 -> {
                // ==================== SIMPLE STEP-BY-STEP HOME DASHBOARD ====================
                val activeJobs = remember(jobOrders) { jobOrders.filter { it.status != "PCN_CLOSED" } }
                val activeItemsCount = remember(inventoryItems) { inventoryItems.count { !it.isArchived } }
                val lowStockCount = remember(inventoryItems) { inventoryItems.count { !it.isArchived && it.minStock > 0.0 && it.currentStock <= it.minStock } }
                val redVarianceCount = remember(jobOrders, jobLines) {
                    jobOrders.count { j -> ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id }).statusColor == "RED" }
                }
                val extraCustomMenus = remember(activeNavMenus) {
                    activeNavMenus.filter { !it.isSample && it.moduleKey != "dashboard" }
                }
                var showExtraMenusCard by remember { mutableStateOf(extraCustomMenus.isNotEmpty()) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Clean 2x2 Summary Tiles
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            ErpMetricCard(
                                title = "STOCK ITEMS",
                                value = "$activeItemsCount",
                                subtitle = if (lowStockCount > 0) "$lowStockCount low stock" else "Materials & products",
                                accent = if (lowStockCount > 0) RoseDanger else EmeraldPay,
                                onClick = { onSwitchSection(2) },
                                modifier = Modifier.weight(1f)
                            )
                            ErpMetricCard(
                                title = "ACTIVE JOBS",
                                value = "${activeJobs.size}",
                                subtitle = "${jobOrders.size} total jobs",
                                accent = BrandBlue,
                                onClick = { onSwitchSection(1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            ErpMetricCard(
                                title = "MATERIAL STATUS",
                                value = if (redVarianceCount > 0) "$redVarianceCount Over" else "All OK",
                                subtitle = if (redVarianceCount > 0) "Over allowance (RED)" else "Within limit (GREEN)",
                                accent = if (redVarianceCount > 0) RoseDanger else EmeraldPay,
                                onClick = { onSwitchSection(3) },
                                modifier = Modifier.weight(1f)
                            )
                            ErpMetricCard(
                                title = "EXCEL / PDF",
                                value = "7 Reports",
                                subtitle = "Tap to view & export",
                                accent = Color(0xFF0F766E),
                                onClick = { onSwitchSection(3) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Crystal-Clear 1 → 4 Step-by-Step Workflow Guide
                    item {
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "How to Work (Follow Steps 1 → 4)",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                ErpGuideStepRow(
                                    stepNumber = "1",
                                    title = "Add Stock & Materials",
                                    subtitle = "Add raw materials, packaging or products with unit (kg, pcs, L, box)",
                                    done = activeItemsCount > 0,
                                    badge = if (activeItemsCount > 0) "$activeItemsCount added" else "Start here",
                                    accent = EmeraldPay,
                                    onClick = { onSwitchSection(2) }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ErpGuideStepRow(
                                    stepNumber = "2",
                                    title = "Create a Job Order",
                                    subtitle = "Enter Job No, planned quantity, unit & allowed extra %",
                                    done = jobOrders.isNotEmpty(),
                                    badge = if (jobOrders.isNotEmpty()) "${jobOrders.size} jobs" else "Next",
                                    accent = BrandBlue,
                                    onClick = { onSwitchSection(1) }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ErpGuideStepRow(
                                    stepNumber = "3",
                                    title = "Issue, Loss, Return & Output",
                                    subtitle = "Open any Job and tap Steps 1→5 to record daily material work",
                                    done = jobLines.isNotEmpty(),
                                    badge = if (jobLines.isNotEmpty()) "${jobLines.size} entries" else "Open Job",
                                    accent = Color(0xFF7C3AED),
                                    onClick = { onSwitchSection(1) }
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                ErpGuideStepRow(
                                    stepNumber = "4",
                                    title = "Download Excel (.xlsx) & PDF Reports",
                                    subtitle = "View all 7 categories (Orders to Finance) & export Enterprise Excel (.xlsx)",
                                    done = false,
                                    badge = "Excel / PDF",
                                    accent = Color(0xFF0F766E),
                                    onClick = { onSwitchSection(3) }
                                )
                            }
                        }
                    }

                    // Active Jobs Quick Access
                    if (activeJobs.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Open Jobs (${activeJobs.size}) — Tap to work", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                TextButton(onClick = { onSwitchSection(1) }) { Text("All Jobs") }
                            }
                        }
                        items(activeJobs.take(4), key = { it.id }) { j ->
                            val v = ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id })
                            val isRed = v.statusColor == "RED"
                            PosCard(onClick = { onSwitchSection(1) }, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Job #${j.jobNumber} • ${j.orderType}", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                        Text(
                                            "Planned: ${com.lankapos.app.core.Money.formatQty(j.plannedQty)} ${j.unit} • Used: ${com.lankapos.app.core.Money.formatQty(v.netConsumedQty)} ${j.unit}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        color = if (isRed) RoseDanger else EmeraldPay,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            if (isRed) "OVER +${v.extraUsedPercent}%" else "OK ${v.extraUsedPercent}%",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Quick Access to All Enterprise Sections (Production/BOM, QC, Purchasing, Suppliers, Customers, Employees, Finance)
                    item {
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("All ERP Modules (Tap to open)", fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(
                                        listOf(
                                            "production" to "Production & BOM",
                                            "quality_control" to "Quality Control",
                                            "purchases" to "Purchasing",
                                            "suppliers" to "Suppliers",
                                            "customers" to "Customers",
                                            "employees" to "Employees",
                                            "costing" to "Finance & Cost",
                                            "setup" to "Settings"
                                        )
                                    ) { sec ->
                                        OutlinedButton(
                                            onClick = { manageOverlay = sec.first },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) { Text(sec.second, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                            }
                        }
                    }

                    // Collapsible Optional Extra Menus (keeps Home clean while preserving + ADD MENU)
                    item {
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { showExtraMenusCard = !showExtraMenusCard },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Custom Extra Menus (${extraCustomMenus.size})", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                                        Text("Optional: Quality Check, Suppliers, Purchases, Costing", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Button(
                                        onClick = { openAddMenu() },
                                        shape = RoundedCornerShape(9.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("+ ADD MENU", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                                if (showExtraMenusCard && extraCustomMenus.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        item {
                                            PosChip("Overview", selectedMenuId == null, { selectedMenuId = null })
                                        }
                                        items(extraCustomMenus, key = { it.id }) { m ->
                                            PosChip(
                                                label = m.name,
                                                selected = selectedMenuId == m.id,
                                                onClick = {
                                                    when (m.moduleKey) {
                                                        "job_orders" -> onSwitchSection(1)
                                                        "inventory", "warehouses", "materials", "products" -> onSwitchSection(2)
                                                        "reports" -> onSwitchSection(3)
                                                        else -> selectedMenuId = if (selectedMenuId == m.id) null else m.id
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Render selected custom extra menu if chosen
                    if (selectedMenu != null && selectedMenu.moduleKey != "dashboard") {
                        val isModEnabled = moduleEnabledMap[selectedMenu.moduleKey] ?: true
                        if (isModEnabled) {
                            item {
                                ManufacturingErpLiveModuleBody(
                                    shop = shop,
                                    moduleKey = selectedMenu.moduleKey,
                                    settings = settings,
                                    setupRecords = setupRecords,
                                    items = inventoryItems,
                                    stockTxns = stockTxns,
                                    jobOrders = jobOrders,
                                    jobLines = jobLines,
                                    ops = opsCallbacks
                                )
                            }
                        }
                    }
                }
            }

            manageOverlay == null && section == 1 -> {
                // ==================== DIRECT JOB ORDERS TAB ====================
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        ManufacturingErpLiveModuleBody(
                            shop = shop,
                            moduleKey = "job_orders",
                            settings = settings,
                            setupRecords = setupRecords,
                            items = inventoryItems,
                            stockTxns = stockTxns,
                            jobOrders = jobOrders,
                            jobLines = jobLines,
                            ops = opsCallbacks
                        )
                    }
                }
            }

            manageOverlay == null && section == 2 -> {
                // ==================== DIRECT STOCK & WAREHOUSES TAB ====================
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        ManufacturingErpLiveModuleBody(
                            shop = shop,
                            moduleKey = "inventory",
                            settings = settings,
                            setupRecords = setupRecords,
                            items = inventoryItems,
                            stockTxns = stockTxns,
                            jobOrders = jobOrders,
                            jobLines = jobLines,
                            ops = opsCallbacks
                        )
                    }
                }
            }

            manageOverlay == null && section == 3 -> {
                // ==================== DIRECT 4-TAB VISUAL REPORTS ====================
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        ManufacturingErpLiveModuleBody(
                            shop = shop,
                            moduleKey = "reports",
                            settings = settings,
                            setupRecords = setupRecords,
                            items = inventoryItems,
                            stockTxns = stockTxns,
                            jobOrders = jobOrders,
                            jobLines = jobLines,
                            ops = opsCallbacks
                        )
                    }
                }
            }

            manageOverlay == "menus" -> {
                // ==================== DYNAMIC MENU MANAGER (ALL 10 ACTIONS + RESTORE) ====================
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dynamic Menu Manager", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    "Add, rename, reorder, hide, or restore company menus.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = { openAddMenu() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                Text("+ ADD MENU", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (liveMenus.isEmpty()) {
                        item {
                            PosCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("No active menus yet", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(
                                        "Tap + ADD MENU on the ERP tab to create your first menu.",
                                        fontSize = 12.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        itemsIndexed(liveMenus, key = { _, m -> m.id }) { idx, m ->
                            val modMeta = ErpModuleCatalog.metaFor(m.moduleKey)
                            val parentName = liveMenus.firstOrNull { it.id == m.parentMenuId }?.name
                            PosCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier.size(34.dp).background(BrandBlueSoft, RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(erpIconVector(m.icon), null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "#${m.displayOrder} ${m.name}" + (if (m.isSample) " [SAMPLE]" else ""),
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                modMeta.defaultName + (if (parentName != null) " • Sub of $parentName" else "") + (if (!m.isActive) " • Hidden" else ""),
                                                fontSize = 11.5.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            enabled = idx > 0,
                                            onClick = {
                                                val list = liveMenus.toMutableList()
                                                val moved = list.removeAt(idx)
                                                list.add(idx - 1, moved)
                                                onReorderMenus(list)
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) { Icon(Icons.Default.ArrowUpward, "Move Up", modifier = Modifier.size(18.dp)) }
                                        IconButton(
                                            enabled = idx < liveMenus.lastIndex,
                                            onClick = {
                                                val list = liveMenus.toMutableList()
                                                val moved = list.removeAt(idx)
                                                list.add(idx + 1, moved)
                                                onReorderMenus(list)
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) { Icon(Icons.Default.ArrowDownward, "Move Down", modifier = Modifier.size(18.dp)) }
                                        TextButton(onClick = { onToggleMenuActive(m) }) {
                                            Text(if (m.isActive) "Hide" else "Show", fontSize = 12.sp)
                                        }
                                        TextButton(onClick = { openAddMenu(m.moduleKey, m.id) }) {
                                            Text("+ Sub", fontSize = 12.sp)
                                        }
                                        TextButton(onClick = { openEditMenu(m) }) {
                                            Text("Edit", fontSize = 12.sp)
                                        }
                                        TextButton(
                                            onClick = { deleteConfirmTarget = m to false },
                                            colors = ButtonDefaults.textButtonColors(contentColor = RoseDanger)
                                        ) { Text("Delete", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }

                    if (archivedMenus.isNotEmpty()) {
                        item {
                            Text(
                                "Archived Menus (${archivedMenus.size})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(archivedMenus, key = { "arch_${it.id}" }) { m ->
                            PosCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(m.name, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(ErpModuleCatalog.metaFor(m.moduleKey).defaultName, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { onRestoreMenu(m) }) { Text("Restore") }
                                        TextButton(
                                            onClick = { deleteConfirmTarget = m to true },
                                            colors = ButtonDefaults.textButtonColors(contentColor = RoseDanger)
                                        ) { Text("Erase") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            manageOverlay == "modules" -> {
                // ==================== DYNAMIC MODULE SWITCHER (19 CAPABILITIES) ====================
                var searchMod by remember { mutableStateOf("") }
                val filtered = remember(searchMod) {
                    val q = searchMod.trim().lowercase()
                    ErpModuleCatalog.ALL_MODULES.filter {
                        q.isEmpty() || it.defaultName.lowercase().contains(q) || it.category.lowercase().contains(q) || it.description.lowercase().contains(q)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text("Dynamic Module Management ($enabledModulesCount/${ErpModuleCatalog.ALL_MODULES.size})", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = searchMod,
                            onValueChange = { searchMod = it },
                            placeholder = { Text("Search 19 universal ERP modules...") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    items(filtered, key = { it.key }) { cat ->
                        val enabled = moduleEnabledMap[cat.key] ?: true
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier.size(34.dp).background(if (enabled) BrandBlueSoft else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(erpIconVector(cat.defaultIcon), null, tint = if (enabled) BrandBlue else InkSubtle, modifier = Modifier.size(18.dp))
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(cat.defaultName, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                            Text("${cat.category} • Milestone ${cat.milestone}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Switch(
                                        checked = enabled,
                                        enabled = !cat.protectedCore,
                                        onCheckedChange = { onToggleModule(cat.key, it) }
                                    )
                                }
                                Text(cat.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (enabled) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { openAddMenu(cat.key) }) {
                                            Icon(Icons.Default.Add, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Link to Menu", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // ==================== APPEND-ONLY AUDIT TRAIL ====================
                var auditQuery by remember { mutableStateOf("") }
                val filteredLogs = remember(auditLogs, auditQuery) {
                    val q = auditQuery.trim().lowercase()
                    if (q.isEmpty()) auditLogs else auditLogs.filter {
                        it.action.lowercase().contains(q) || it.summary.lowercase().contains(q) || it.actorName.lowercase().contains(q)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text("Append-Only Audit Trail", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Server-enforced immutable log of all company ERP actions.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = auditQuery,
                            onValueChange = { auditQuery = it },
                            placeholder = { Text("Search audit events...") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    items(filteredLogs, key = { it.id }) { log ->
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(log.action, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                    Text(formatErpTimestamp(log.createdAt), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(log.summary, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                                Text("${log.actorName} • ${log.actorRole}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    // ADD / EDIT DYNAMIC MENU DIALOG
    if (showMenuDialog) {
        val edit = editingMenu
        val modMeta = ErpModuleCatalog.metaFor(edit?.moduleKey ?: presetModuleKey)
        var nameInput by remember(edit?.id, presetModuleKey) { mutableStateOf(edit?.name ?: if (presetModuleKey != "dashboard") modMeta.defaultName else "") }
        var iconInput by remember(edit?.id, presetModuleKey) { mutableStateOf(edit?.icon ?: modMeta.defaultIcon) }
        var descInput by remember(edit?.id) { mutableStateOf(edit?.description ?: "") }
        var orderInput by remember(edit?.id) { mutableStateOf((edit?.displayOrder ?: (liveMenus.size + 1)).toString()) }
        var parentInput by remember(edit?.id, presetParentId) { mutableStateOf(edit?.parentMenuId ?: presetParentId) }
        var modInput by remember(edit?.id, presetModuleKey) { mutableStateOf(edit?.moduleKey ?: presetModuleKey) }
        var activeInput by remember(edit?.id) { mutableStateOf(edit?.isActive ?: true) }
        var selectedRoles by remember(edit?.id) {
            mutableStateOf(
                edit?.allowedRoleIdsCsv?.split(",")?.filter { it.isNotBlank() }?.toSet()
                    ?: ErpModuleCatalog.DEFAULT_ROLES.map { it.first }.toSet()
            )
        }

        var showAdvanced by remember(edit?.id) { mutableStateOf(edit != null) }

        AlertDialog(
            onDismissRequest = { showMenuDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (edit == null) "Add Menu" else "Edit Menu", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (edit == null) {
                        Text("Quick Pick", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(
                                listOf(
                                    "quality_control" to "Quality Check",
                                    "suppliers" to "Suppliers",
                                    "purchases" to "Purchases",
                                    "costing" to "Costing",
                                    "employees" to "Staff",
                                    "settings" to "Setup"
                                )
                            ) { (mk, lbl) ->
                                PosChip(
                                    label = lbl,
                                    selected = modInput == mk,
                                    onClick = {
                                        modInput = mk
                                        val mMeta = ErpModuleCatalog.metaFor(mk)
                                        iconInput = mMeta.defaultIcon
                                        nameInput = lbl
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Menu Name *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    PosDropdownField(
                        label = "Module Function",
                        selectedLabel = ErpModuleCatalog.metaFor(modInput).defaultName,
                        options = ErpModuleCatalog.ALL_MODULES.map { PosDropdownOption(it.key, it.defaultName) },
                        onSelect = { opt ->
                            modInput = opt.value
                            if (edit == null) {
                                val nextMeta = ErpModuleCatalog.metaFor(opt.value)
                                iconInput = nextMeta.defaultIcon
                                if (nameInput.isBlank()) nameInput = nextMeta.defaultName
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = { showAdvanced = !showAdvanced },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (showAdvanced) "Hide Optional Settings" else "+ More Options (Icon, Submenu, Roles)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (showAdvanced) {
                        PosDropdownField(
                            label = "Menu Icon",
                            selectedLabel = ErpModuleCatalog.ICON_OPTIONS.firstOrNull { it.first == iconInput }?.second ?: iconInput,
                            options = ErpModuleCatalog.ICON_OPTIONS.map { PosDropdownOption(it.first, it.second) },
                            onSelect = { iconInput = it.value },
                            modifier = Modifier.fillMaxWidth()
                        )
                        PosDropdownField(
                            label = "Parent Menu (Optional Submenu)",
                            selectedLabel = liveMenus.firstOrNull { it.id == parentInput }?.name ?: "None (Top-Level Menu)",
                            options = listOf(PosDropdownOption("", "None (Top-Level Menu)")) +
                                liveMenus.filter { edit == null || it.id != edit.id }.map { PosDropdownOption(it.id, it.name) },
                            onSelect = { parentInput = it.value },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = orderInput,
                            onValueChange = { orderInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Display Order") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = descInput,
                            onValueChange = { descInput = it },
                            label = { Text("Description (Optional)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Role Access (${selectedRoles.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ErpModuleCatalog.DEFAULT_ROLES) { (rid, rlabel) ->
                                val isSel = rid in selectedRoles
                                PosChip(
                                    label = rlabel,
                                    selected = isSel,
                                    onClick = {
                                        selectedRoles = if (isSel) selectedRoles - rid else selectedRoles + rid
                                    }
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Checkbox(checked = activeInput, onCheckedChange = { activeInput = it })
                            Text("Active in Navigation", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = nameInput.isNotBlank(),
                    onClick = {
                        onSaveMenu(
                            edit,
                            nameInput.trim(),
                            iconInput,
                            descInput.trim(),
                            orderInput.toIntOrNull() ?: (liveMenus.size + 1),
                            parentInput,
                            modInput,
                            selectedRoles.toList(),
                            activeInput
                        )
                        showMenuDialog = false
                    }
                ) { Text(if (edit == null) "Add Menu" else "Save Changes", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showMenuDialog = false }) { Text("Cancel") }
            }
        )
    }

    // CONFIRM ARCHIVE / PERMANENT DELETE MENU
    deleteConfirmTarget?.let { (menu, permanent) ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (permanent) "Permanently Delete Menu?" else "Archive Menu?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (permanent) "Permanently delete \"${menu.name}\"? Underlying company business records will NOT be affected."
                    else "Move \"${menu.name}\" to Archived Menus? You can restore it anytime, and all underlying business records remain safe."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        if (permanent) onDeleteMenuPermanent(menu) else onArchiveMenu(menu)
                        deleteConfirmTarget = null
                    }
                ) { Text(if (permanent) "Delete Permanently" else "Archive Menu", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text("Cancel") }
            }
        )
    }

    // CONFIRM CLEAR SAMPLE / DEMO
    if (confirmClearSample) {
        AlertDialog(
            onDismissRequest = { confirmClearSample = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Remove Sample Menu?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text("Deletes only the sample demonstration menu. Your real menus and records are never affected.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = Color.White),
                    onClick = {
                        onClearSampleMenus()
                        confirmClearSample = false
                    }
                ) { Text("Remove Sample", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSample = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ErpMetricCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cardMod = if (onClick != null) modifier.clickable { onClick() } else modifier
    PosCard(modifier = cardMod) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ErpGuideStepRow(
    stepNumber: String,
    title: String,
    subtitle: String,
    done: Boolean,
    badge: String,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (done) EmeraldPay else accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            if (done) {
                Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(17.dp))
            } else {
                Text(stepNumber, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = accent)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 15.sp)
        }
        Surface(color = accent.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
            Text(badge, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}

