package com.lankapos.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Universal Manufacturing ERP Milestone 1 Entities (Room v6 — strictly additive, zero impact on existing POS/Tuition tables).
 * All tables are tenant-scoped by `shopId` and mirror the exact Firestore `/users/{uid}/shops/{shopId}/erp*` schema.
 */

@Entity(tableName = "erp_settings")
data class ErpSettingsEntity(
    @PrimaryKey val shopId: String,
    val companyLogoUrl: String = "",
    val registrationDetails: String = "",
    val currency: String = "LKR",
    val timeZone: String = "Asia/Colombo",
    val dateFormat: String = "YYYY-MM-DD",
    val language: String = "en",
    val measurementUnitsCsv: String = "pcs,kg,g,L,ml,m,box,roll,set,ton",
    val allowNegativeStock: Boolean = false,
    val orderTypesCsv: String = "Customer Order,Internal Order",
    val orderStatusesCsv: String = "Draft,Planned,In Progress,Completed,Closed",
    val productionStagesCsv: String = "",
    val inventoryTypesCsv: String = "Raw Material,Semi-Finished Product,Finished Product,Consumable,Packaging Material",
    val dashboardWidgetsCsv: String = "active_menus,enabled_modules,inventory_overview,job_orders,material_requests,recent_audit",
    val sampleInitialized: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_menus",
    indices = [
        Index(value = ["shopId", "displayOrder"], name = "idx_erp_menus_shop_order"),
        Index(value = ["shopId", "parentMenuId"], name = "idx_erp_menus_shop_parent")
    ]
)
data class ErpMenuEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val name: String,
    val icon: String = "layout-dashboard",
    val description: String = "",
    val displayOrder: Int = 1,
    val parentMenuId: String = "",
    val moduleKey: String = "dashboard",
    val allowedRoleIdsCsv: String = "company_owner,company_admin,factory_manager,production_manager,material_supervisor,warehouse_supervisor,storekeeper,quality_controller,employee",
    val isActive: Boolean = true,
    val isArchived: Boolean = false,
    val isSample: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_modules",
    primaryKeys = ["shopId", "moduleKey"],
    indices = [Index(value = ["shopId"], name = "idx_erp_modules_shop")]
)
data class ErpModuleEntity(
    val shopId: String,
    val moduleKey: String,
    val displayName: String,
    val isEnabled: Boolean = true,
    val configJson: String = "{}",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "erp_audit_logs",
    indices = [Index(value = ["shopId", "createdAt"], name = "idx_erp_audit_shop_time")]
)
data class ErpAuditLogEntity(
    @PrimaryKey val id: String,
    val shopId: String,
    val actorUid: String = "",
    val actorName: String = "Company Admin",
    val actorRole: String = "Company Owner",
    val action: String,
    val entityType: String,
    val entityId: String = "",
    val summary: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class ErpModuleCatalogItem(
    val key: String,
    val defaultName: String,
    val category: String,
    val description: String,
    val defaultIcon: String,
    val milestone: Int,
    val protectedCore: Boolean = false
)

object ErpModuleCatalog {
    val ALL_MODULES: List<ErpModuleCatalogItem> = listOf(
        ErpModuleCatalogItem("dashboard", "Dashboard", "Core", "Configurable company KPIs, alerts, and live summaries.", "layout-dashboard", 1),
        ErpModuleCatalogItem("job_orders", "Job & Order Management", "Operations", "Customer & internal job orders, priorities, and progress.", "clipboard-list", 4),
        ErpModuleCatalogItem("inventory", "Inventory Management", "Inventory", "Multi-type items, atomic stock balances, batch/serial/expiry & Barcode/QR.", "boxes", 3),
        ErpModuleCatalogItem("warehouses", "Warehouse Management", "Inventory", "Multiple warehouses, storage locations, transfers & stock checks.", "warehouse", 3),
        ErpModuleCatalogItem("materials", "Material Management", "Inventory", "Raw materials, packaging, consumables & reorder thresholds.", "layers", 3),
        ErpModuleCatalogItem("material_requests", "Material Requests", "Operations", "Request -> Approval -> Allocation -> Receiving -> Issue workflow.", "file-input", 4),
        ErpModuleCatalogItem("material_receiving", "Material Receiving", "Operations", "Goods receiving notes (GRN) and incoming stock verification.", "package-check", 4),
        ErpModuleCatalogItem("material_issuing", "Material Issuing", "Operations", "Job-wise and department-wise material issuing ledger.", "package-minus", 4),
        ErpModuleCatalogItem("material_returns", "Material Returns", "Operations", "Unused, damaged & extra material return tracking.", "undo-2", 4),
        ErpModuleCatalogItem("production", "Production Management", "Production", "Configurable stages, production batches, schedules & efficiency.", "factory", 5),
        ErpModuleCatalogItem("products", "Product Management", "Production", "Finished & semi-finished products and goods receiving.", "package", 3),
        ErpModuleCatalogItem("quality_control", "Quality Control", "Production", "Incoming, in-process & finished inspection standards and approvals.", "shield-check", 5),
        ErpModuleCatalogItem("wastage", "Wastage & Consumption Variance", "Production", "Expected vs actual material usage, wastage & variance indicators.", "gauge", 5),
        ErpModuleCatalogItem("suppliers", "Supplier Management", "Commercial", "Supplier directory, contact details & supply history.", "truck", 6),
        ErpModuleCatalogItem("purchases", "Purchase Management", "Commercial", "Purchase requests, POs, goods receiving & returns.", "shopping-bag", 6),
        ErpModuleCatalogItem("employees", "Employee & Role Permissions", "Administration", "Employees, default & custom roles, granular permissions.", "users", 2),
        ErpModuleCatalogItem("costing", "Cost Management", "Commercial", "Raw material, labour, packaging, machine, utility & unit costing.", "calculator", 6),
        ErpModuleCatalogItem("reports", "Reports & Analytics", "Core", "Daily/weekly/monthly/yearly reports with PDF, Excel & CSV export.", "bar-chart-3", 7),
        ErpModuleCatalogItem("settings", "Company Setup & Custom Fields", "Administration", "Company setup, departments, workflows & Custom Field Builder.", "settings", 2, protectedCore = true)
    )

    val DEFAULT_ROLES: List<Pair<String, String>> = listOf(
        "company_owner" to "Company Owner",
        "company_admin" to "Company Administrator",
        "factory_manager" to "Factory Manager",
        "production_manager" to "Production Manager",
        "material_supervisor" to "Material Supervisor",
        "warehouse_supervisor" to "Warehouse Supervisor",
        "storekeeper" to "Storekeeper",
        "quality_controller" to "Quality Controller",
        "employee" to "Employee"
    )

    val ICON_OPTIONS: List<Pair<String, String>> = listOf(
        "layout-dashboard" to "Dashboard",
        "boxes" to "Inventory",
        "warehouse" to "Warehouse",
        "layers" to "Materials",
        "clipboard-list" to "Job Orders",
        "file-input" to "Requests",
        "package-check" to "Receiving",
        "package-minus" to "Issuing",
        "undo-2" to "Returns",
        "factory" to "Production",
        "package" to "Products",
        "shield-check" to "Quality",
        "gauge" to "Wastage",
        "truck" to "Suppliers",
        "shopping-bag" to "Purchasing",
        "calculator" to "Costing",
        "users" to "Employees",
        "bar-chart-3" to "Reports",
        "settings" to "Settings",
        "folder" to "Folder"
    )

    fun metaFor(moduleKey: String): ErpModuleCatalogItem =
        ALL_MODULES.firstOrNull { it.key == moduleKey } ?: ALL_MODULES.first()
}
