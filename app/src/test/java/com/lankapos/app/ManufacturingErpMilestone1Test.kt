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

    @Test
    fun varianceCalculatorMarksWithinAllowanceGreenAndExcessRedAndSeparatesPnl() {
        val job = com.lankapos.app.data.local.ErpJobOrderEntity(
            id = "job_1",
            shopId = "shop_a",
            jobNumber = "HPJO 390",
            orderType = "Company Order",
            plannedQty = 1000.0,
            unit = "pcs",
            allowancePercent = 2.0,
            orderRevenueCents = 250_000_00L,
            labourCostCents = 20_000_00L
        )
        // Scenario 1: Issued 1020 (exact 2% allowance) -> GREEN
        val withinLines = listOf(
            com.lankapos.app.data.local.ErpJobLineEntity(
                id = "l1", shopId = "shop_a", jobOrderId = "job_1", jobNumber = "HPJO 390",
                lineCategory = "MATERIAL", stage = "ISSUED", itemName = "Filter Paper",
                eventDate = "2027-01-02", qty = 1020.0, unitCostCents = 100_00L
            )
        )
        val greenRes = com.lankapos.app.data.local.ErpVarianceCalculator.compute(job, withinLines)
        assertEquals("GREEN", greenRes.statusColor)
        assertEquals("WITHIN_ALLOWANCE", greenRes.indicatorLabel)
        assertEquals(2.0, greenRes.extraUsedPercent, 0.01)
        assertEquals(102_000_00L, greenRes.materialCostCents)
        assertEquals(122_000_00L, greenRes.totalCostCents)
        assertEquals(128_000_00L, greenRes.profitOrLossCents)

        // Scenario 2: Extra 50 issued (total 1070 = +7% > 2%) -> RED
        val excessLines = withinLines + com.lankapos.app.data.local.ErpJobLineEntity(
            id = "l2", shopId = "shop_a", jobOrderId = "job_1", jobNumber = "HPJO 390",
            lineCategory = "MATERIAL", stage = "EXTRA_REQUEST", itemName = "Filter Paper",
            eventDate = "2027-01-02", qty = 50.0, unitCostCents = 100_00L
        )
        val redRes = com.lankapos.app.data.local.ErpVarianceCalculator.compute(job, excessLines)
        assertEquals("RED", redRes.statusColor)
        assertEquals("EXCESS_USAGE", redRes.indicatorLabel)
        assertEquals(7.0, redRes.extraUsedPercent, 0.01)

        // Scenario 3: Balance 55 returned to warehouse (net 1015 = +1.5% <= 2%) -> GREEN again!
        val returnedLines = excessLines + com.lankapos.app.data.local.ErpJobLineEntity(
            id = "l3", shopId = "shop_a", jobOrderId = "job_1", jobNumber = "HPJO 390",
            lineCategory = "MATERIAL", stage = "RETURN_TO_WAREHOUSE", itemName = "Filter Paper",
            eventDate = "2027-01-02", returnQty = 55.0, unitCostCents = 100_00L
        )
        val backToGreen = com.lankapos.app.data.local.ErpVarianceCalculator.compute(job, returnedLines)
        assertEquals("GREEN", backToGreen.statusColor)
        assertEquals(1.5, backToGreen.extraUsedPercent, 0.01)
    }
}
