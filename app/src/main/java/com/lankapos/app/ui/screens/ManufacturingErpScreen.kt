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
    LaunchedEffect(activeNavMenus) {
        if (selectedMenuId == null || activeNavMenus.none { it.id == selectedMenuId }) {
            selectedMenuId = activeNavMenus.firstOrNull()?.id
        }
    }
    val selectedMenu = activeNavMenus.firstOrNull { it.id == selectedMenuId }

    // Add / Edit Menu Modal State
    var showMenuDialog by remember { mutableStateOf(false) }
    var editingMenu by remember { mutableStateOf<ErpMenuEntity?>(null) }
    var presetModuleKey by remember { mutableStateOf("dashboard") }
    var presetParentId by remember { mutableStateOf("") }

    // Confirmation Dialog States
    var deleteConfirmTarget by remember { mutableStateOf<Pair<ErpMenuEntity, Boolean>?>(null) }
    var confirmClearSample by remember { mutableStateOf(false) }

    fun openAddMenu(modKey: String = "dashboard", parentId: String = "") {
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
        // Enterprise Top Header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(BrandBlueSoft, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Factory, null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = shop.name,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Manufacturing ERP • ${settings?.currency ?: shop.currency} • Isolated Tenant",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (hasSampleMenus) {
                            OutlinedButton(
                                onClick = { confirmClearSample = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.6f))
                            ) {
                                Text("Clear Sample", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AmberWarn)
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

        // Section Content
        when (section) {
            0 -> {
                // ==================== ERP WORKSPACE (SINGLE + ADD MENU + DYNAMIC NAVIGATION) ====================
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // ONE primary + ADD MENU button + clean dynamic navigation strip
                    item {
                        PosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Company Navigation (${activeNavMenus.size})",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Button(
                                        onClick = { openAddMenu() },
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+ ADD MENU", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }

                                if (activeNavMenus.isEmpty()) {
                                    Text(
                                        "Clean workspace active. Tap + ADD MENU to create custom company menus linked to any of the 19 universal ERP modules.",
                                        fontSize = 12.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(activeNavMenus, key = { it.id }) { m ->
                                            val isSelected = selectedMenu?.id == m.id
                                            val prefix = if (m.parentMenuId.isNotBlank()) "↳ " else ""
                                            val tag = if (m.isSample) " (SAMPLE)" else ""
                                            PosChip(
                                                label = "$prefix${m.name}$tag",
                                                selected = isSelected,
                                                onClick = { selectedMenuId = m.id }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectedMenu == null) {
                        item {
                            PosCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.Factory, null, tint = BrandBlue, modifier = Modifier.size(40.dp))
                                    Text("Clean Manufacturing ERP Workspace", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        "Zero forced factory categories and zero fake numbers. Configure menus and activate only the modules your company uses.",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { onSwitchSection(2) }) { Text("Browse 19 Modules") }
                                        OutlinedButton(onClick = { onSwitchSection(1) }) { Text("Menu Manager") }
                                    }
                                }
                            }
                        }
                    } else {
                        val modMeta = ErpModuleCatalog.metaFor(selectedMenu.moduleKey)
                        val isModEnabled = moduleEnabledMap[selectedMenu.moduleKey] ?: true
                        item {
                            PosCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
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
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .background(BrandBlueSoft, RoundedCornerShape(10.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(erpIconVector(selectedMenu.icon), null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(
                                                        selectedMenu.name,
                                                        fontSize = 16.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (selectedMenu.isSample) {
                                                        Surface(color = AmberBg, shape = RoundedCornerShape(999.dp)) {
                                                            Text(
                                                                "SAMPLE",
                                                                color = AmberWarn,
                                                                fontSize = 10.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Text(
                                                    selectedMenu.description.ifBlank { modMeta.description },
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        IconButton(onClick = { openEditMenu(selectedMenu) }) {
                                            Icon(Icons.Default.Edit, "Edit Menu", tint = BrandBlue)
                                        }
                                    }

                                    if (!isModEnabled) {
                                        Surface(color = AmberBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    "Module \"${modMeta.defaultName}\" is disabled. Existing data is safe.",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AmberWarn,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                TextButton(onClick = { onSwitchSection(2) }) { Text("Enable") }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (isModEnabled && selectedMenu.moduleKey == "dashboard") {
                            val activeJobsCount = jobOrders.count { it.status != "PCN_CLOSED" }
                            val activeItemsCount = inventoryItems.count { !it.isArchived }
                            val lowStockCount = inventoryItems.count { !it.isArchived && it.minStock > 0.0 && it.currentStock <= it.minStock }
                            val pendingReqsCount = jobLines.count { it.approvalStatus == "PENDING" }
                            val redVarianceCount = jobOrders.count { j ->
                                ErpVarianceCalculator.compute(j, jobLines.filter { it.jobOrderId == j.id }).statusColor == "RED"
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    ErpMetricCard(
                                        title = "ACTIVE JOBS",
                                        value = "$activeJobsCount",
                                        subtitle = "${jobOrders.size} total orders",
                                        accent = BrandBlue,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ErpMetricCard(
                                        title = "INVENTORY",
                                        value = "$activeItemsCount",
                                        subtitle = if (lowStockCount > 0) "$lowStockCount low stock" else "In stock",
                                        accent = if (lowStockCount > 0) RoseDanger else EmeraldPay,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    ErpMetricCard(
                                        title = "PENDING REQS",
                                        value = "$pendingReqsCount",
                                        subtitle = "Awaiting approval",
                                        accent = if (pendingReqsCount > 0) AmberWarn else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ErpMetricCard(
                                        title = "VARIANCE",
                                        value = "$redVarianceCount",
                                        subtitle = if (redVarianceCount > 0) "Over allowance (RED)" else "Within limit (GREEN)",
                                        accent = if (redVarianceCount > 0) RoseDanger else EmeraldPay,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            item {
                                PosCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Quick Start Modules", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(
                                                listOf(
                                                    "job_orders" to "Job Orders",
                                                    "inventory" to "Inventory",
                                                    "material_requests" to "Requests",
                                                    "quality_control" to "QC",
                                                    "suppliers" to "Suppliers",
                                                    "costing" to "Costing",
                                                    "settings" to "Setup",
                                                    "reports" to "Reports"
                                                )
                                            ) { (mk, label) ->
                                                OutlinedButton(
                                                    onClick = {
                                                        val existing = activeNavMenus.firstOrNull { it.moduleKey == mk }
                                                        if (existing != null) selectedMenuId = existing.id else openAddMenu(mk)
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                                ) { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                PosCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Recent Tenant Activity", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                            TextButton(onClick = { onSwitchSection(3) }) { Text("All Logs") }
                                        }
                                        if (auditLogs.isEmpty()) {
                                            Text("No activity logged yet.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else {
                                            auditLogs.take(5).forEach { log ->
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Column(modifier = Modifier.padding(10.dp)) {
                                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                            Text(log.action, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue)
                                                            Text(formatErpTimestamp(log.createdAt), fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                        Text(log.summary, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (isModEnabled) {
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

            1 -> {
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
                                Text("Dynamic Menu Manager", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    "Rename, reorder, create submenus, assign roles, archive & restore without deleting data.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!hasSampleMenus && liveMenus.isEmpty()) {
                                OutlinedButton(onClick = onAddOptionalSampleMenu) { Text("Add Sample") }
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

            2 -> {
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

        AlertDialog(
            onDismissRequest = { showMenuDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(if (edit == null) "Add New Menu" else "Edit Menu", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Menu Name *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    PosDropdownField(
                        label = "Target Module",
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
                ) { Text(if (edit == null) "Create Menu" else "Save Changes", fontWeight = FontWeight.Bold) }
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
            title = { Text("Remove All SAMPLE / DEMO Items?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text("Deletes only demonstration menu items tagged SAMPLE / DEMO so you start with a completely clean workspace. Real menus and business records are never affected.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = Color.White),
                    onClick = {
                        onClearSampleMenus()
                        confirmClearSample = false
                    }
                ) { Text("Clear Sample Data", fontWeight = FontWeight.Bold) }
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
    modifier: Modifier = Modifier
) {
    PosCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = accent)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
