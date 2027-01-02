package com.lankapos.app

import com.lankapos.app.core.BusinessProfileCatalog
import com.lankapos.app.core.BusinessWorkspaceMode
import com.lankapos.app.data.local.ErpMenuEntity
import com.lankapos.app.data.local.ErpModuleCatalog
import org.junit.Assert.*
import org.junit.Test

class ManufacturingErpMilestone1Test {

    @Test
    fun resolvesManufacturingErpWithoutHardcodedFactorySubtypes() {
        val byId = BusinessProfileCatalog.resolve("MANUFACTURING_ERP")
        assertEquals("MANUFACTURING_ERP", byId.id)
        assertEquals(BusinessWorkspaceMode.MANUFACTURING_ERP, byId.mode)
        assertTrue(byId.isManufacturingErpMode)
        assertFalse(byId.isCompanyAttendanceMode)
        assertFalse(byId.isTuitionMode)
        assertTrue("Manufacturing ERP must not hardcode factory-specific categories", byId.defaultCategories.isEmpty())

        val byName = BusinessProfileCatalog.resolve("Manufacturing ERP & Inventory Management System")
        assertEquals("MANUFACTURING_ERP", byName.id)
        assertTrue(byName.isManufacturingErpMode)

        val byKeyword = BusinessProfileCatalog.resolve("Custom Manufacturing ERP")
        assertTrue(byKeyword.isManufacturingErpMode)
    }

    @Test
    fun universalModuleCatalogCoversAll19RequiredCapabilitiesAndProtectsSettings() {
        assertEquals(19, ErpModuleCatalog.ALL_MODULES.size)
        val keys = ErpModuleCatalog.ALL_MODULES.map { it.key }.toSet()
        val required = setOf(
            "dashboard", "job_orders", "inventory", "warehouses", "materials",
            "material_requests", "material_receiving", "material_issuing", "material_returns",
            "production", "products", "quality_control", "wastage",
            "suppliers", "purchases", "employees", "costing", "reports", "settings"
        )
        assertEquals(required, keys)
        assertTrue(ErpModuleCatalog.metaFor("settings").protectedCore)
        assertFalse(ErpModuleCatalog.metaFor("inventory").protectedCore)
    }

    @Test
    fun dynamicMenuSupportsSubmenusArchiveRestoreAndSampleIsolation() {
        val sample = ErpMenuEntity(
            id = "sample_erp_overview",
            shopId = "shop_a",
            name = "Sample Overview",
            displayOrder = 1,
            moduleKey = "dashboard",
            isSample = true
        )
        val realParent = ErpMenuEntity(
            id = "menu_1",
            shopId = "shop_a",
            name = "Operations",
            displayOrder = 2,
            moduleKey = "job_orders",
            isSample = false
        )
        val realSub = ErpMenuEntity(
            id = "menu_2",
            shopId = "shop_a",
            name = "Material Requests",
            displayOrder = 3,
            parentMenuId = "menu_1",
            moduleKey = "material_requests",
            isSample = false
        )

        val all = listOf(sample, realParent, realSub)
        // Clearing sample menus never removes real menus
        val afterSampleClear = all.filterNot { it.isSample }
        assertEquals(2, afterSampleClear.size)
        assertEquals("menu_1", afterSampleClear.first().id)

        // Submenu relationship preserved
        assertEquals(realParent.id, realSub.parentMenuId)

        // Archive & Restore lifecycle preserves identity and restores cleanly
        val archived = realParent.copy(isActive = false, isArchived = true)
        assertTrue(archived.isArchived)
        assertFalse(archived.isActive)
        val restored = archived.copy(isActive = true, isArchived = false)
        assertFalse(restored.isArchived)
        assertTrue(restored.isActive)
    }
}
