package com.lankapos.app

import com.lankapos.app.core.BusinessProfileCatalog
import com.lankapos.app.core.BusinessWorkspaceMode
import com.lankapos.app.core.TuitionHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BusinessProfileAndTuitionTest {

    @Test
    fun catalog_coversWorldwideIndustriesWithValidUniqueProfiles() {
        val all = BusinessProfileCatalog.ALL_PROFILES
        assertTrue("Expected at least 35 global business types, got ${all.size}", all.size >= 35)
        assertEquals("All business profile IDs must be unique", all.size, all.map { it.id }.distinct().size)
        all.forEach { p ->
            assertTrue("Display name blank for ${p.id}", p.displayName.isNotBlank())
            assertTrue("Default categories empty for ${p.id}", p.defaultCategories.isNotEmpty())
            assertTrue("Default units empty for ${p.id}", p.defaultUnits.isNotEmpty())
            assertTrue("Invoice prefix blank for ${p.id}", p.defaultInvoicePrefix.isNotBlank())
        }
    }

    @Test
    fun resolve_detectsTuitionAndGlobalModesIncludingTyposAndSinhala() {
        val tuitionExact = BusinessProfileCatalog.resolve("Tuition Class / Academy")
        assertTrue(tuitionExact.isTuitionMode)
        assertEquals(BusinessWorkspaceMode.TUITION_EDUCATION, tuitionExact.mode)
        assertEquals("Attendance", tuitionExact.terminology.navPrimary)
        assertEquals("Classes", tuitionExact.terminology.navCatalog)
        assertEquals("Students", tuitionExact.terminology.navPeople)
        assertEquals("FEE", tuitionExact.defaultInvoicePrefix)

        // Common user spelling & Sinhala keyword resolution
        assertTrue(BusinessProfileCatalog.resolve("tusion class").isTuitionMode)
        assertTrue(BusinessProfileCatalog.resolve("ටියුෂන් පන්ති").isTuitionMode)
        assertTrue(BusinessProfileCatalog.resolve("Gym & Fitness Center").isTuitionMode)
        assertEquals("Members", BusinessProfileCatalog.resolve("Gym & Fitness Center").terminology.navPeople)

        val pharmacy = BusinessProfileCatalog.resolve("Pharmacy / Medical Store")
        assertFalse(pharmacy.isTuitionMode)
        assertEquals("Medicines", pharmacy.terminology.navCatalog)
        assertEquals("Patients", pharmacy.terminology.navPeople)
        assertTrue(pharmacy.terminology.showBatchesExpiry)

        val restaurant = BusinessProfileCatalog.resolve("Restaurant & Hotel (Dining)")
        assertEquals(BusinessWorkspaceMode.FOOD_BEVERAGE, restaurant.mode)
        assertEquals("Orders", restaurant.terminology.navPrimary)
        assertEquals("Menu", restaurant.terminology.navCatalog)

        val salon = BusinessProfileCatalog.resolve("Salon, Barber & Spa")
        assertEquals(BusinessWorkspaceMode.SERVICES, salon.mode)
        assertEquals("Services", salon.terminology.navCatalog)
        assertEquals("Clients", salon.terminology.navPeople)
        assertFalse(salon.terminology.showStockAlerts)

        // Custom unknown business name preserves user's display label safely
        val custom = BusinessProfileCatalog.resolve("Solar Panel Studio")
        assertEquals("Solar Panel Studio", custom.displayName)
        assertFalse(custom.isTuitionMode)
    }

    @Test
    fun tuitionHelpers_calculatesFeesConcessionsAndMonthRolloversAccurately() {
        assertEquals(250000L, TuitionHelpers.calculateNetFeeCents(250000L, 0.0))
        assertEquals(125000L, TuitionHelpers.calculateNetFeeCents(250000L, 50.0))
        assertEquals(0L, TuitionHelpers.calculateNetFeeCents(250000L, 100.0))
        assertEquals(0L, TuitionHelpers.calculateNetFeeCents(0L, 25.0))

        val formatted = TuitionHelpers.formatEnrolledClassIds(listOf("cls_1", "cls_2", "cls_1", " "))
        assertEquals("cls_1,cls_2", formatted)
        assertEquals(setOf("cls_1", "cls_2"), TuitionHelpers.parseEnrolledClassIds(formatted))

        assertEquals("2027-01", TuitionHelpers.shiftMonthKey("2026-12", 1))
        assertEquals("2025-12", TuitionHelpers.shiftMonthKey("2026-01", -1))
        assertEquals("Dec 2026", TuitionHelpers.formatMonthLabel("2026-12"))
        assertEquals("Free Card (100%)", TuitionHelpers.concessionLabel(100.0))
        assertEquals("Half Card (50%)", TuitionHelpers.concessionLabel(50.0))
    }
}
