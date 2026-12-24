package com.lankapos.app.core

import kotlin.math.roundToLong

data class UnitPreset(
    val label: String,
    val qtyInBaseUnit: Double
)

/**
 * Pure Sri Lanka retail unit conversion & auto-pricing engine.
 * Supports weight (kg/g), volume (L/ml), length (m/cm/ft/in), dozen (doz/pcs),
 * and standard packaged units (pcs, pkt, box, btl, bag, tin, roll).
 */
object UnitUtils {
    val ALL_UNITS: List<String> = listOf(
        "pcs", "kg", "g", "L", "ml", "m", "cm", "ft", "in", "doz", "pkt", "box", "btl", "bag", "tin", "roll"
    )

    val DEFAULT_CATEGORIES: List<String> = listOf(
        "General", "Grocery", "Beverages", "Snacks", "Dairy", "Bakery",
        "Vegetables", "Fruits", "Meat & Fish", "Spices", "Household",
        "Personal Care", "Hardware", "Electrical", "Textiles", "Stationery", "Pharmacy"
    )

    private fun norm(u: String): String = when (u.trim().lowercase()) {
        "kg", "kgs", "kilogram", "kilograms" -> "kg"
        "g", "gm", "gms", "gram", "grams" -> "g"
        "l", "lt", "ltr", "liter", "litre", "liters", "litres" -> "L"
        "ml", "milliliter", "millilitre" -> "ml"
        "m", "mtr", "meter", "metre", "meters", "metres" -> "m"
        "cm", "centimeter", "centimetre" -> "cm"
        "ft", "foot", "feet" -> "ft"
        "in", "inch", "inches" -> "in"
        "doz", "dozen", "dz" -> "doz"
        "pcs", "pc", "piece", "pieces", "ea", "each", "nos", "no" -> "pcs"
        else -> u.trim().ifBlank { "pcs" }
    }

    /** Weight/volume/length/dozen units where fractional or sub-unit billing is common. */
    fun isMeasurableUnit(unit: String): Boolean = norm(unit) in setOf("kg", "g", "L", "ml", "m", "cm", "ft", "in", "doz")

    /** Returns units convertible to/from [baseUnit] for dropdown switching. */
    fun compatibleUnits(baseUnit: String): List<String> = when (norm(baseUnit)) {
        "kg" -> listOf("kg", "g")
        "g" -> listOf("g", "kg")
        "L" -> listOf("L", "ml")
        "ml" -> listOf("ml", "L")
        "m" -> listOf("m", "cm", "ft", "in")
        "cm" -> listOf("cm", "m", "in")
        "ft" -> listOf("ft", "in", "m", "cm")
        "in" -> listOf("in", "ft", "cm", "m")
        "doz" -> listOf("doz", "pcs")
        else -> listOf(norm(baseUnit))
    }

    /**
     * Converts [qty] from [fromUnit] into [toUnit].
     * Returns [qty] unchanged if the two units belong to different dimensions.
     */
    fun convertQty(qty: Double, fromUnit: String, toUnit: String): Double {
        val f = norm(fromUnit)
        val t = norm(toUnit)
        if (f == t) return qty
        // Weight (canonical = grams)
        val weightGrams = mapOf("kg" to 1000.0, "g" to 1.0)
        if (f in weightGrams && t in weightGrams) {
            return qty * (weightGrams[f]!! / weightGrams[t]!!)
        }
        // Volume (canonical = ml)
        val volMl = mapOf("L" to 1000.0, "ml" to 1.0)
        if (f in volMl && t in volMl) {
            return qty * (volMl[f]!! / volMl[t]!!)
        }
        // Length (canonical = meters)
        val lenMeters = mapOf("m" to 1.0, "cm" to 0.01, "ft" to 0.3048, "in" to 0.0254)
        if (f in lenMeters && t in lenMeters) {
            return qty * (lenMeters[f]!! / lenMeters[t]!!)
        }
        // Count (canonical = pcs)
        val countPcs = mapOf("doz" to 12.0, "pcs" to 1.0)
        if (f in countPcs && t in countPcs) {
            return qty * (countPcs[f]!! / countPcs[t]!!)
        }
        return qty
    }

    /** Calculates total price in cents for [enteredQty] of [enteredUnit] given [pricePerBaseUnitCents] per 1 [baseUnit]. */
    fun priceForQtyCents(enteredQty: Double, enteredUnit: String, baseUnit: String, pricePerBaseUnitCents: Long): Long {
        if (enteredQty <= 0.0 || pricePerBaseUnitCents <= 0L) return 0L
        val baseQty = convertQty(enteredQty, enteredUnit, baseUnit)
        return (baseQty * pricePerBaseUnitCents.toDouble()).roundToLong().coerceAtLeast(0L)
    }

    /** Calculates exact base-unit quantity for a customer budget (e.g. Rs. 100 worth of sugar priced per kg). */
    fun qtyFromBudgetCents(budgetCents: Long, pricePerBaseUnitCents: Long): Double {
        if (budgetCents <= 0L || pricePerBaseUnitCents <= 0L) return 0.0
        return Money.roundQty(budgetCents.toDouble() / pricePerBaseUnitCents.toDouble())
    }

    /** Quick 1-tap presets for Sri Lanka retail POS billing. */
    fun quickPresets(baseUnit: String): List<UnitPreset> = when (norm(baseUnit)) {
        "kg" -> listOf(
            UnitPreset("100g", 0.1),
            UnitPreset("250g", 0.25),
            UnitPreset("500g", 0.5),
            UnitPreset("750g", 0.75),
            UnitPreset("1 kg", 1.0),
            UnitPreset("2 kg", 2.0),
            UnitPreset("5 kg", 5.0)
        )
        "g" -> listOf(
            UnitPreset("50g", 50.0),
            UnitPreset("100g", 100.0),
            UnitPreset("250g", 250.0),
            UnitPreset("500g", 500.0),
            UnitPreset("1 kg", 1000.0)
        )
        "L" -> listOf(
            UnitPreset("100ml", 0.1),
            UnitPreset("250ml", 0.25),
            UnitPreset("500ml", 0.5),
            UnitPreset("750ml", 0.75),
            UnitPreset("1 L", 1.0),
            UnitPreset("2 L", 2.0)
        )
        "ml" -> listOf(
            UnitPreset("100ml", 100.0),
            UnitPreset("250ml", 250.0),
            UnitPreset("500ml", 500.0),
            UnitPreset("1 L", 1000.0)
        )
        "m" -> listOf(
            UnitPreset("25cm", 0.25),
            UnitPreset("50cm", 0.5),
            UnitPreset("75cm", 0.75),
            UnitPreset("1 m", 1.0),
            UnitPreset("2 m", 2.0),
            UnitPreset("5 m", 5.0),
            UnitPreset("1 ft", 0.3048)
        )
        "cm" -> listOf(
            UnitPreset("10cm", 10.0),
            UnitPreset("25cm", 25.0),
            UnitPreset("50cm", 50.0),
            UnitPreset("1 m", 100.0)
        )
        "ft" -> listOf(
            UnitPreset("6 in", 0.5),
            UnitPreset("1 ft", 1.0),
            UnitPreset("2 ft", 2.0),
            UnitPreset("5 ft", 5.0),
            UnitPreset("10 ft", 10.0),
            UnitPreset("1 m", Money.roundQty(convertQty(1.0, "m", "ft")))
        )
        "in" -> listOf(
            UnitPreset("6 in", 6.0),
            UnitPreset("1 ft", 12.0),
            UnitPreset("2 ft", 24.0),
            UnitPreset("1 m", Money.roundQty(convertQty(1.0, "m", "in")))
        )
        "doz" -> listOf(
            UnitPreset("1 pc", Money.roundQty(1.0 / 12.0)),
            UnitPreset("3 pcs", 0.25),
            UnitPreset("6 pcs", 0.5),
            UnitPreset("1 doz", 1.0),
            UnitPreset("2 doz", 2.0)
        )
        else -> listOf(
            UnitPreset("1", 1.0),
            UnitPreset("2", 2.0),
            UnitPreset("5", 5.0),
            UnitPreset("10", 10.0)
        )
    }

    /** Formats a quantity with helpful sub-unit hint, e.g. `0.25 kg (250 g)` or `0.5 m (50 cm)`. */
    fun formatQtyWithSubUnit(qtyInBase: Double, baseUnit: String): String {
        val u = norm(baseUnit)
        val main = "${Money.formatQty(qtyInBase)} $u"
        return when {
            u == "kg" && qtyInBase > 0.0 && qtyInBase < 1.0 -> "$main (${Money.formatQty(qtyInBase * 1000.0)} g)"
            u == "L" && qtyInBase > 0.0 && qtyInBase < 1.0 -> "$main (${Money.formatQty(qtyInBase * 1000.0)} ml)"
            u == "m" && qtyInBase > 0.0 && qtyInBase < 1.0 -> "$main (${Money.formatQty(qtyInBase * 100.0)} cm)"
            u == "doz" && qtyInBase > 0.0 -> "$main (${Money.formatQty(qtyInBase * 12.0)} pcs)"
            else -> main
        }
    }

    /**
     * Generates live auto-calculated sub-unit rates shown right under Price in Add/Edit Product
     * so shopkeepers instantly verify per-gram, per-250g, per-cm, per-ft, per-ml, or per-piece rates.
     */
    fun breakdownSummary(baseUnit: String, pricePerBaseUnitCents: Long, currency: String): String {
        if (pricePerBaseUnitCents <= 0L) return ""
        fun fmt(cents: Long): String =
            if (cents % 100L == 0L) "$currency ${cents / 100L}" else Money.format(cents, currency)

        return when (norm(baseUnit)) {
            "kg" -> {
                val p100 = priceForQtyCents(100.0, "g", "kg", pricePerBaseUnitCents)
                val p250 = priceForQtyCents(250.0, "g", "kg", pricePerBaseUnitCents)
                val p500 = priceForQtyCents(500.0, "g", "kg", pricePerBaseUnitCents)
                "Auto: 100g = ${fmt(p100)} • 250g = ${fmt(p250)} • 500g = ${fmt(p500)}"
            }
            "g" -> {
                val p100 = priceForQtyCents(100.0, "g", "g", pricePerBaseUnitCents)
                val p1kg = priceForQtyCents(1.0, "kg", "g", pricePerBaseUnitCents)
                "Auto: 100g = ${fmt(p100)} • 1kg = ${fmt(p1kg)}"
            }
            "L" -> {
                val p100 = priceForQtyCents(100.0, "ml", "L", pricePerBaseUnitCents)
                val p250 = priceForQtyCents(250.0, "ml", "L", pricePerBaseUnitCents)
                val p500 = priceForQtyCents(500.0, "ml", "L", pricePerBaseUnitCents)
                "Auto: 100ml = ${fmt(p100)} • 250ml = ${fmt(p250)} • 500ml = ${fmt(p500)}"
            }
            "ml" -> {
                val p100 = priceForQtyCents(100.0, "ml", "ml", pricePerBaseUnitCents)
                val p1l = priceForQtyCents(1.0, "L", "ml", pricePerBaseUnitCents)
                "Auto: 100ml = ${fmt(p100)} • 1L = ${fmt(p1l)}"
            }
            "m" -> {
                val p25 = priceForQtyCents(25.0, "cm", "m", pricePerBaseUnitCents)
                val p50 = priceForQtyCents(50.0, "cm", "m", pricePerBaseUnitCents)
                val p1ft = priceForQtyCents(1.0, "ft", "m", pricePerBaseUnitCents)
                "Auto: 25cm = ${fmt(p25)} • 50cm = ${fmt(p50)} • 1ft = ${fmt(p1ft)}"
            }
            "cm" -> {
                val p10 = priceForQtyCents(10.0, "cm", "cm", pricePerBaseUnitCents)
                val p1m = priceForQtyCents(1.0, "m", "cm", pricePerBaseUnitCents)
                "Auto: 10cm = ${fmt(p10)} • 1m = ${fmt(p1m)}"
            }
            "ft" -> {
                val p6in = priceForQtyCents(6.0, "in", "ft", pricePerBaseUnitCents)
                val p1m = priceForQtyCents(1.0, "m", "ft", pricePerBaseUnitCents)
                "Auto: 6in = ${fmt(p6in)} • 1m = ${fmt(p1m)}"
            }
            "in" -> {
                val p1ft = priceForQtyCents(1.0, "ft", "in", pricePerBaseUnitCents)
                val p1m = priceForQtyCents(1.0, "m", "in", pricePerBaseUnitCents)
                "Auto: 1ft = ${fmt(p1ft)} • 1m = ${fmt(p1m)}"
            }
            "doz" -> {
                val p1 = priceForQtyCents(1.0, "pcs", "doz", pricePerBaseUnitCents)
                val p6 = priceForQtyCents(6.0, "pcs", "doz", pricePerBaseUnitCents)
                "Auto: 1 pc = ${fmt(p1)} • 6 pcs = ${fmt(p6)}"
            }
            else -> ""
        }
    }
}
