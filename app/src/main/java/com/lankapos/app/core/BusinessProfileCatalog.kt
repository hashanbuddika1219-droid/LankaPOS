package com.lankapos.app.core

/**
 * High-level workspace archetype that drives ZELVO's automatic UI & workflow customization.
 */
enum class BusinessWorkspaceMode {
    RETAIL,
    FOOD_BEVERAGE,
    TUITION_EDUCATION,
    COMPANY_ATTENDANCE,
    SERVICES,
    HEALTHCARE,
    HOSPITALITY
}

/**
 * Adaptive terminology & module visibility automatically applied to every screen
 * based on the shop's selected Business Type.
 */
data class BusinessTerminology(
    val navHome: String = "Dashboard",
    val navPrimary: String = "POS",
    val navCatalog: String = "Inventory",
    val navPeople: String = "Customers",
    val navMore: String = "More",
    val primaryActionLabel: String = "Start Billing",
    val secondaryActionLabel: String = "Scan",
    val itemSingular: String = "Product",
    val itemPlural: String = "Products",
    val partySingular: String = "Customer",
    val partyPlural: String = "Customers",
    val billsLabel: String = "Invoices",
    val barcodeMenuLabel: String = "Barcode Labels",
    val showSuppliers: Boolean = true,
    val showBatchesExpiry: Boolean = true,
    val showStockAlerts: Boolean = true,
    val trackPhysicalStock: Boolean = true,
    val showBarcodeSystem: Boolean = true,
    val showPosBilling: Boolean = true,
    val showCashDrawer: Boolean = true,
    val showReceiptPrinter: Boolean = true
)

/**
 * Complete profile specification for a world business type.
 */
data class BusinessTypeProfile(
    val id: String,
    val displayName: String,
    val group: String,
    val subtitle: String,
    val iconEmoji: String,
    val mode: BusinessWorkspaceMode,
    val defaultCategories: List<String>,
    val defaultUnits: List<String>,
    val defaultInvoicePrefix: String,
    val defaultReceiptFooter: String,
    val keywords: List<String>,
    val featureSummary: String,
    val terminology: BusinessTerminology
) {
    val isTuitionMode: Boolean get() = mode == BusinessWorkspaceMode.TUITION_EDUCATION
    val isCompanyAttendanceMode: Boolean get() = mode == BusinessWorkspaceMode.COMPANY_ATTENDANCE
}

/**
 * Universal multi-industry Business Type catalog covering 39+ real-world Sri Lankan & global
 * business types across Retail, Food & Beverage, Education/Tuition, Company Attendance,
 * Services, Healthcare, and Hospitality.
 * Pure Kotlin (no Android deps) so it is 100% JVM unit-testable.
 */
object BusinessProfileCatalog {

    private val RETAIL_TERMS = BusinessTerminology()

    private val PHARMACY_TERMS = BusinessTerminology(
        navPrimary = "POS",
        navCatalog = "Medicines",
        navPeople = "Patients",
        primaryActionLabel = "Dispense / Bill",
        itemSingular = "Medicine",
        itemPlural = "Medicines",
        partySingular = "Patient",
        partyPlural = "Patients",
        billsLabel = "Pharmacy Bills",
        showSuppliers = true,
        showBatchesExpiry = true,
        showStockAlerts = true,
        trackPhysicalStock = true
    )

    private val FOOD_TERMS = BusinessTerminology(
        navPrimary = "Orders",
        navCatalog = "Menu",
        navPeople = "Customers",
        primaryActionLabel = "New Order",
        secondaryActionLabel = "Scan",
        itemSingular = "Menu Item",
        itemPlural = "Menu Items",
        partySingular = "Customer",
        partyPlural = "Customers",
        billsLabel = "Order Bills",
        showSuppliers = true,
        showBatchesExpiry = true,
        showStockAlerts = true,
        trackPhysicalStock = true
    )

    private val TUITION_TERMS = BusinessTerminology(
        navHome = "Dashboard",
        navPrimary = "Attendance",
        navCatalog = "Classes",
        navPeople = "Students",
        navMore = "More",
        primaryActionLabel = "Mark Attendance",
        secondaryActionLabel = "Collect Fees",
        itemSingular = "Class",
        itemPlural = "Classes",
        partySingular = "Student",
        partyPlural = "Students",
        billsLabel = "Fee Receipts",
        barcodeMenuLabel = "Student ID Cards",
        showSuppliers = false,
        showBatchesExpiry = false,
        showStockAlerts = false,
        trackPhysicalStock = false
    )

    private val COMPANY_ATTENDANCE_TERMS = BusinessTerminology(
        navHome = "Dashboard",
        navPrimary = "Attendance",
        navCatalog = "Departments",
        navPeople = "Employees",
        navMore = "More",
        primaryActionLabel = "Mark Attendance",
        secondaryActionLabel = "Monthly Report",
        itemSingular = "Department",
        itemPlural = "Departments",
        partySingular = "Employee",
        partyPlural = "Employees",
        billsLabel = "Attendance Sheet",
        barcodeMenuLabel = "",
        showSuppliers = false,
        showBatchesExpiry = false,
        showStockAlerts = false,
        trackPhysicalStock = false,
        showBarcodeSystem = false,
        showPosBilling = false,
        showCashDrawer = false,
        showReceiptPrinter = false
    )

    private val SERVICE_TERMS = BusinessTerminology(
        navPrimary = "Billing",
        navCatalog = "Services",
        navPeople = "Clients",
        primaryActionLabel = "New Service Bill",
        secondaryActionLabel = "Scan",
        itemSingular = "Service",
        itemPlural = "Services",
        partySingular = "Client",
        partyPlural = "Clients",
        billsLabel = "Service Bills",
        showSuppliers = true,
        showBatchesExpiry = false,
        showStockAlerts = false,
        trackPhysicalStock = false
    )

    private val HEALTHCARE_TERMS = BusinessTerminology(
        navPrimary = "Billing",
        navCatalog = "Treatments",
        navPeople = "Patients",
        primaryActionLabel = "Patient Bill",
        secondaryActionLabel = "Scan",
        itemSingular = "Treatment",
        itemPlural = "Treatments",
        partySingular = "Patient",
        partyPlural = "Patients",
        billsLabel = "Clinic Receipts",
        showSuppliers = true,
        showBatchesExpiry = true,
        showStockAlerts = false,
        trackPhysicalStock = false
    )

    private val HOSPITALITY_TERMS = BusinessTerminology(
        navPrimary = "Billing",
        navCatalog = "Rooms",
        navPeople = "Guests",
        primaryActionLabel = "Guest Bill",
        secondaryActionLabel = "Scan",
        itemSingular = "Room / Service",
        itemPlural = "Rooms & Services",
        partySingular = "Guest",
        partyPlural = "Guests",
        billsLabel = "Guest Folios",
        showSuppliers = true,
        showBatchesExpiry = false,
        showStockAlerts = false,
        trackPhysicalStock = false
    )

    val ALL_PROFILES: List<BusinessTypeProfile> = listOf(
        // ==================== RETAIL & SHOPS ====================
        BusinessTypeProfile(
            id = "GROCERY_RETAIL",
            displayName = "Grocery / Retail",
            group = "Retail & Shops",
            subtitle = "සිල්ලර කඩේ / Mini Mart • kg/g & Barcode Billing",
            iconEmoji = "🛒",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Grocery", "Rice & Grains", "Spices", "Beverages", "Snacks", "Dairy",
                "Bakery", "Vegetables", "Fruits", "Household", "Personal Care", "General"
            ),
            defaultUnits = listOf("pcs", "kg", "g", "L", "ml", "pkt", "btl", "bag", "tin", "doz", "box"),
            defaultInvoicePrefix = "INV",
            defaultReceiptFooter = "ස්තූතියි! නැවත එන්න.\nThank you! Come again.",
            keywords = listOf("grocery", "retail", "mart", "shop", "store", "sillara", "කඩේ", "සිල්ලර"),
            featureSummary = "Grocery categories, kg/g auto-pricing, barcode stickers, credit ledger & stock alerts.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "SUPERMARKET",
            displayName = "Supermarket / Hypermarket",
            group = "Retail & Shops",
            subtitle = "සුපර්මාකට් • Fast Barcode, Multi-Category & Wholesale",
            iconEmoji = "🏪",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Fresh Produce", "Dairy & Eggs", "Frozen Foods", "Beverages", "Snacks & Confectionery",
                "Bakery", "Meat & Seafood", "Rice & Pulses", "Household", "Baby Care", "Personal Care", "General"
            ),
            defaultUnits = listOf("pcs", "kg", "g", "L", "ml", "pkt", "btl", "box", "tin", "pack"),
            defaultInvoicePrefix = "SM",
            defaultReceiptFooter = "ස්තූතියි! නැවත එන්න.\nThank you for shopping with us!",
            keywords = listOf("supermarket", "hypermarket", "food city", "cargills", "keells"),
            featureSummary = "High-speed barcode POS, multi-category reports, expiry tracking & wholesale pricing.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "PHARMACY",
            displayName = "Pharmacy / Medical Store",
            group = "Retail & Shops",
            subtitle = "ෆාමසිය / ඖෂධහල • Expiry, Batch & Strip/Tab Units",
            iconEmoji = "💊",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Prescription", "OTC Medicine", "Vitamins & Supplements", "Antibiotics",
                "Baby & Mother Care", "First Aid & Surgical", "Skincare & Cosmetics", "Medical Devices", "General"
            ),
            defaultUnits = listOf("tab", "strip", "btl", "box", "pcs", "tube", "sachet", "ml"),
            defaultInvoicePrefix = "PHM",
            defaultReceiptFooter = "Get well soon! • ඉක්මන් සුවය පතමු!",
            keywords = listOf("pharmacy", "medical store", "chemist", "drug", "medicine", "ඖෂධ", "ෆාමසි"),
            featureSummary = "Medicine categories, batch & expiry warnings, patient billing & strip/tablet units.",
            terminology = PHARMACY_TERMS
        ),
        BusinessTypeProfile(
            id = "HARDWARE",
            displayName = "Hardware & Building Materials",
            group = "Retail & Shops",
            subtitle = "හාඩ්වෙයාර් • m/ft/kg Auto-Calc & Contractor Credit",
            iconEmoji = "🛠️",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Tools", "Plumbing & PVC", "Electrical", "Paints & Coatings", "Cement & Masonry",
                "Nails & Fasteners", "Roofing & Timber", "Locks & Hinges", "Safety Gear", "General"
            ),
            defaultUnits = listOf("pcs", "ft", "m", "in", "kg", "g", "L", "bag", "tin", "roll", "box", "sheet"),
            defaultInvoicePrefix = "HDW",
            defaultReceiptFooter = "Thank you for your business! • ස්තූතියි!",
            keywords = listOf("hardware", "building", "construction", "paint", "plumbing", "timber", "හාඩ්වෙයාර්"),
            featureSummary = "Hardware categories, ft/m/in/kg auto-calculation, contractor credit limits & bulk billing.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "TEXTILE_FASHION",
            displayName = "Textile, Clothing & Fashion",
            group = "Retail & Shops",
            subtitle = "රෙදිපිළි සහ විලාසිතා • Sizes, Fabrics & Tag Barcodes",
            iconEmoji = "👗",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Men's Wear", "Women's Wear", "Kids Wear", "Sarees & Fabrics", "Footwear",
                "Bags & Wallets", "Innerwear", "School Uniforms", "Accessories", "General"
            ),
            defaultUnits = listOf("pcs", "m", "set", "pair", "doz", "roll"),
            defaultInvoicePrefix = "FSH",
            defaultReceiptFooter = "Thank you! Exchange within 7 days with receipt.",
            keywords = listOf("textile", "clothing", "fashion", "garment", "dress", "saree", "shoe", "footwear", "රෙදි"),
            featureSummary = "Fashion categories, hang-tag barcode printing, size/variant support & exchange returns.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "MOBILE_ELECTRONICS",
            displayName = "Mobile & Electronics Shop",
            group = "Retail & Shops",
            subtitle = "මොබයිල් සහ ඉලෙක්ට්‍රොනික් • Devices, Parts & Warranty",
            iconEmoji = "📱",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Smartphones", "Chargers & Cables", "Cases & Tempered Glass", "Audio & Earbuds",
                "Power Banks", "Computers & Laptops", "Smart Watches", "Repair Parts", "SIM & Reload", "General"
            ),
            defaultUnits = listOf("pcs", "set", "box", "pair"),
            defaultInvoicePrefix = "ELC",
            defaultReceiptFooter = "Keep this bill safely for warranty claims. Thank you!",
            keywords = listOf("mobile", "phone", "electronic", "computer", "laptop", "gadget", "communication", "ෆෝන්"),
            featureSummary = "Electronics categories, IMEI/serial barcode scanning, accessories & warranty receipts.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "BOOKSHOP_STATIONERY",
            displayName = "Bookshop & Stationery",
            group = "Retail & Shops",
            subtitle = "පොත් හා ලිපිද්‍රව්‍ය • Books, School & Office Supplies",
            iconEmoji = "📚",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Exercise Books", "Textbooks & Novels", "Pens & Pencils", "Art & Craft",
                "School Bags & Bottles", "Office Stationery", "Files & Folders", "Photocopy & Print", "Gifts", "General"
            ),
            defaultUnits = listOf("pcs", "pkt", "box", "doz", "set", "roll"),
            defaultInvoicePrefix = "BKS",
            defaultReceiptFooter = "Thank you! Happy Learning! • ස්තූතියි!",
            keywords = listOf("bookshop", "book", "stationery", "library", "school supplies", "පොත්"),
            featureSummary = "Stationery categories, ISBN/EAN barcode scanning, dozen/pack billing & school lists.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "COSMETICS_BEAUTY",
            displayName = "Cosmetics & Beauty Store",
            group = "Retail & Shops",
            subtitle = "රූපලාවන්‍ය නිෂ්පාදන • Skincare, Makeup & Fragrances",
            iconEmoji = "💄",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Skincare", "Makeup", "Hair Care", "Perfumes & Body Mist", "Herbal & Ayurveda",
                "Nail Care", "Beauty Tools", "Men's Grooming", "Gift Sets", "General"
            ),
            defaultUnits = listOf("pcs", "btl", "tube", "box", "set", "ml"),
            defaultInvoicePrefix = "BTY",
            defaultReceiptFooter = "Thank you for visiting! Stay radiant!",
            keywords = listOf("cosmetic", "beauty", "makeup", "skincare", "perfume", "fancy"),
            featureSummary = "Beauty categories, expiry alerts, variant shades & mini 25×15 / 30×15mm barcode labels.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "JEWELRY_GEMS",
            displayName = "Jewelry & Gem Shop",
            group = "Retail & Shops",
            subtitle = "ස්වර්ණාභරණ සහ මැණික් • Mini Tag Barcodes & Gram Calc",
            iconEmoji = "💍",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Gold Jewelry", "Silver Jewelry", "Rings", "Necklaces & Chains", "Earrings",
                "Bangles & Bracelets", "Watches", "Precious Gems", "Custom Orders & Repair", "General"
            ),
            defaultUnits = listOf("pcs", "g", "pair", "set"),
            defaultInvoicePrefix = "JWL",
            defaultReceiptFooter = "Guaranteed purity & craftsmanship. Thank you!",
            keywords = listOf("jewelry", "jewellery", "gold", "silver", "gem", "watch", "ස්වර්ණාභරණ"),
            featureSummary = "Jewelry categories, gram weight billing, mini 25×15mm jewelry tags & customer ledger.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "AUTO_PARTS",
            displayName = "Auto Spare Parts & Tyres",
            group = "Retail & Shops",
            subtitle = "වාහන අමතර කොටස් සහ ටයර් • Bike, Car & Three-Wheel Parts",
            iconEmoji = "⚙️",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Engine Parts", "Brakes & Clutch", "Lubricants & Oils", "Tyres & Tubes",
                "Filters & Belts", "Batteries & Electrical", "Body Parts", "Bike & 3-Wheel Parts", "Accessories", "General"
            ),
            defaultUnits = listOf("pcs", "set", "pair", "L", "ml", "btl", "box"),
            defaultInvoicePrefix = "AUT",
            defaultReceiptFooter = "Drive safe! Thank you for choosing us.",
            keywords = listOf("auto", "spare parts", "tyre", "tire", "motor", "bike parts", "car parts", "වාහන"),
            featureSummary = "Auto part SKU/barcode lookup, oil litres, garage wholesale pricing & credit accounts.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "FURNITURE_APPLIANCES",
            displayName = "Furniture & Home Appliances",
            group = "Retail & Shops",
            subtitle = "ගෘහ භාණ්ඩ සහ විදුලි උපකරණ • Showroom & Installments",
            iconEmoji = "🛋️",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Living Room", "Bedroom & Mattresses", "Dining Sets", "Office Furniture",
                "Kitchen Appliances", "Refrigerators & Washers", "TV & Audio", "Fans & AC", "Lighting", "General"
            ),
            defaultUnits = listOf("pcs", "set", "pair", "box"),
            defaultInvoicePrefix = "FRN",
            defaultReceiptFooter = "Thank you! Please retain this invoice for warranty.",
            keywords = listOf("furniture", "appliance", "showroom", "mattress", "sofa", "ගෘහ භාණ්ඩ"),
            featureSummary = "Showroom billing, installment/credit ledger tracking & large 60×40 / 70×40mm carton tags.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "AGRO_FARM",
            displayName = "Agriculture & Agro Store",
            group = "Retail & Shops",
            subtitle = "කෘෂි රසායන, බීජ සහ පොහොර • Seeds, Fertilizer & Feed",
            iconEmoji = "🌱",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Seeds & Plants", "Fertilizers", "Crop Protection", "Animal & Poultry Feed",
                "Farm Tools", "Irrigation & Pipes", "Organic Products", "General"
            ),
            defaultUnits = listOf("kg", "g", "bag", "L", "ml", "btl", "pkt", "pcs"),
            defaultInvoicePrefix = "AGR",
            defaultReceiptFooter = "Wishing you a bountiful harvest! • ස්තූතියි!",
            keywords = listOf("agro", "agriculture", "farm", "seed", "fertilizer", "plant", "nursery", "කෘෂි"),
            featureSummary = "Agro categories, kg/L/bag pricing, expiry monitoring & farmer credit accounts.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "WHOLESALE_DIST",
            displayName = "Wholesale & Distribution",
            group = "Retail & Shops",
            subtitle = "තොග වෙළඳාම සහ බෙදාහැරීම • Bulk Case & Dealer Credit",
            iconEmoji = "📦",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Bulk Grocery", "Beverage Cases", "Confectionery Bulk", "Household Bulk",
                "Personal Care Bulk", "Textiles Bulk", "Hardware Bulk", "Packaging", "General"
            ),
            defaultUnits = listOf("box", "bag", "doz", "kg", "pkt", "roll", "pcs"),
            defaultInvoicePrefix = "WSL",
            defaultReceiptFooter = "Thank you for your wholesale order!",
            keywords = listOf("wholesale", "distribution", "distributor", "bulk", "dealer", "තොග"),
            featureSummary = "Wholesale tier pricing, carton/dozen units, dealer credit limits & ledger statements.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "GIFTS_TOYS_SPORTS",
            displayName = "Gift, Toy, Flower & Sports Shop",
            group = "Retail & Shops",
            subtitle = "තෑගි, සෙල්ලම් බඩු, මල් සහ ක්‍රීඩා භාණ්ඩ",
            iconEmoji = "🎁",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Gifts & Novelties", "Kids Toys", "Flowers & Bouquets", "Cricket & Sports",
                "Fitness Equipment", "Party & Balloons", "Cards & Wrapping", "General"
            ),
            defaultUnits = listOf("pcs", "set", "box", "pkt", "pair"),
            defaultInvoicePrefix = "GFT",
            defaultReceiptFooter = "Thank you! Celebrate every moment!",
            keywords = listOf("gift", "toy", "sport", "flower", "florist", "party", "තෑගි", "මල්"),
            featureSummary = "Gift & sports categories, quick price sticker printing & fast counter checkout.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "OPTICAL",
            displayName = "Optical & Eye Care",
            group = "Retail & Shops",
            subtitle = "ඇස් කණ්ණාඩි සහ අක්ෂි සේවා • Frames, Lenses & Eye Tests",
            iconEmoji = "👓",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Spectacle Frames", "Prescription Lenses", "Sunglasses", "Contact Lenses",
                "Eye Testing", "Solutions & Cases", "Repairs", "General"
            ),
            defaultUnits = listOf("pcs", "pair", "box", "btl"),
            defaultInvoicePrefix = "OPT",
            defaultReceiptFooter = "Clear vision, bright future! Thank you!",
            keywords = listOf("optical", "optician", "eyewear", "glasses", "lens", "කණ්ණාඩි"),
            featureSummary = "Optical frames & lenses catalog, advance payment ledger & mini barcode tags.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "PET_SHOP",
            displayName = "Pet Shop & Aquarium",
            group = "Retail & Shops",
            subtitle = "සුරතල් සතුන්, ආහාර සහ මත්ස්‍යාගාර",
            iconEmoji = "🐾",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Dog Food", "Cat Food", "Fish & Bird Food", "Treats & Toys", "Pet Medicines",
                "Aquarium & Tanks", "Grooming", "Cages & Collars", "General"
            ),
            defaultUnits = listOf("pcs", "kg", "g", "pkt", "bag", "btl", "tin"),
            defaultInvoicePrefix = "PET",
            defaultReceiptFooter = "Thank you! Give your pet a hug from us!",
            keywords = listOf("pet", "aquarium", "fish", "dog", "cat", "vet", "සුරතල්"),
            featureSummary = "Pet food kg/pkt pricing, expiry alerts, aquarium stock & grooming billing.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "LIQUOR_WINE",
            displayName = "Wine Store / Spirits",
            group = "Retail & Shops",
            subtitle = "වයින් ස්ටෝර්ස් • Bottles, Cases & Stock Tracking",
            iconEmoji = "🍷",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Beer", "Arrack & Spirits", "Whisky & Gin", "Wine", "Mixers & Soda", "Snacks & Ice", "General"
            ),
            defaultUnits = listOf("btl", "can", "box", "pcs", "ml"),
            defaultInvoicePrefix = "WIN",
            defaultReceiptFooter = "Please drink responsibly. Thank you!",
            keywords = listOf("wine", "liquor", "spirits", "bar", "beer"),
            featureSummary = "Fast bottle barcode scanning, case/bottle stock & strict daily shift closing.",
            terminology = RETAIL_TERMS
        ),
        BusinessTypeProfile(
            id = "ONLINE_ECOMMERCE",
            displayName = "Online Store / Social Commerce",
            group = "Retail & Shops",
            subtitle = "ඔන්ලයින් ව්‍යාපාර • WhatsApp / COD Orders & Shipping Labels",
            iconEmoji = "🛍️",
            mode = BusinessWorkspaceMode.RETAIL,
            defaultCategories = listOf(
                "Best Sellers", "New Arrivals", "Fashion", "Electronics", "Beauty",
                "Home & Living", "Delivery Charges", "Packaging", "General"
            ),
            defaultUnits = listOf("pcs", "set", "box", "pkt"),
            defaultInvoicePrefix = "ONL",
            defaultReceiptFooter = "Thank you for ordering online with us!",
            keywords = listOf("online", "ecommerce", "e-commerce", "social", "cod", "daraz", "whatsapp store"),
            featureSummary = "WhatsApp invoice sharing, COD balance tracking & 60×40mm parcel labels.",
            terminology = RETAIL_TERMS
        ),

        // ==================== EDUCATION & TUITION (DEDICATED MODE!) ====================
        BusinessTypeProfile(
            id = "TUITION_CLASS",
            displayName = "Tuition Class / Academy",
            group = "Education & Tuition",
            subtitle = "ටියුෂන් පන්ති • සිසුන්, QR පැමිණීම & පන්ති ගාස්තු (Fees)",
            iconEmoji = "🎓",
            mode = BusinessWorkspaceMode.TUITION_EDUCATION,
            defaultCategories = listOf(
                "Mathematics", "Science", "English", "Sinhala", "ICT", "Commerce & Accounting",
                "Physics", "Chemistry", "Biology", "Combined Maths", "History", "Tamil", "Paper Class", "Tutes & Books"
            ),
            defaultUnits = listOf("month", "day", "term", "pcs"),
            defaultInvoicePrefix = "FEE",
            defaultReceiptFooter = "පන්ති ගාස්තු ගෙවීම ස්තූතියි! • Thank you for your fee payment.",
            keywords = listOf("tuition", "tusion", "class", "academy", "institute", "education", "teacher", "student", "පන්ති", "ටියුෂන්", "උපකාරක"),
            featureSummary = "Dedicated Tuition Workspace: Students, Classes, QR/Barcode Attendance, Monthly Fee Tracking, Free/Half Cards & Student ID Stickers.",
            terminology = TUITION_TERMS
        ),
        BusinessTypeProfile(
            id = "SCHOOL_PRESCHOOL",
            displayName = "School / Preschool / Montessori",
            group = "Education & Tuition",
            subtitle = "පාසල් / පෙරපාසල් • Student Roll, Attendance & Term/Monthly Fees",
            iconEmoji = "🏫",
            mode = BusinessWorkspaceMode.TUITION_EDUCATION,
            defaultCategories = listOf(
                "Playgroup", "Lower Nursery", "Upper Nursery", "Primary", "Daycare",
                "Activity Fee", "Transport Fee", "Uniforms & Books"
            ),
            defaultUnits = listOf("month", "term", "day", "pcs"),
            defaultInvoicePrefix = "SCH",
            defaultReceiptFooter = "Thank you! Building bright futures together.",
            keywords = listOf("school", "preschool", "montessori", "nursery", "daycare", "kindergarten", "පාසල්", "පෙරපාසල්"),
            featureSummary = "Student directory, daily attendance register, monthly/term fee receipts & parent WhatsApp alerts.",
            terminology = TUITION_TERMS
        ),
        BusinessTypeProfile(
            id = "DRIVING_TRAINING",
            displayName = "Driving School / Training Institute",
            group = "Education & Tuition",
            subtitle = "රියදුරු පාසල් / වෘත්තීය පුහුණු • Trainees, Attendance & Course Fees",
            iconEmoji = "🚗",
            mode = BusinessWorkspaceMode.TUITION_EDUCATION,
            defaultCategories = listOf(
                "Light Vehicle", "Heavy Vehicle", "Motorcycle", "Three-Wheeler",
                "Theory Classes", "Trial & Exam Fees", "Vocational Course", "Certificates"
            ),
            defaultUnits = listOf("month", "course", "session", "pcs"),
            defaultInvoicePrefix = "TRN",
            defaultReceiptFooter = "Thank you! Safe driving & best wishes!",
            keywords = listOf("driving", "training", "vocational", "course", "computer class", "english course", "පුහුණු"),
            featureSummary = "Trainee enrollment, session attendance, course installment fee tracking & printed fee receipts.",
            terminology = TUITION_TERMS
        ),
        BusinessTypeProfile(
            id = "MUSIC_DANCE_SPORTS",
            displayName = "Music, Dance & Sports Academy",
            group = "Education & Tuition",
            subtitle = "සංගීත, නර්තන, කරාතේ සහ ක්‍රීඩා ඇකඩමි • Attendance & Fees",
            iconEmoji = "🎵",
            mode = BusinessWorkspaceMode.TUITION_EDUCATION,
            defaultCategories = listOf(
                "Music & Instruments", "Dancing", "Martial Arts / Karate", "Swimming",
                "Cricket / Football", "Art & Drama", "Uniforms & Gear"
            ),
            defaultUnits = listOf("month", "session", "term", "pcs"),
            defaultInvoicePrefix = "ACD",
            defaultReceiptFooter = "Keep practicing & shining! Thank you!",
            keywords = listOf("music", "dance", "karate", "martial", "swimming", "coaching", "sports academy", "සංගීත", "නර්තන"),
            featureSummary = "Batch/class roster, quick attendance check-in, monthly coaching fees & student ID badges.",
            terminology = TUITION_TERMS
        ),

        // ==================== COMPANY & WORKFORCE ATTENDANCE (DEDICATED CLEAN MODE — NO BARCODE/POS!) ====================
        BusinessTypeProfile(
            id = "COMPANY_ATTENDANCE",
            displayName = "Company / Office Attendance",
            group = "Company & Workforce Attendance",
            subtitle = "ආයතන සේවක පැමිණීම • 1-Tap Present/Late/Half/Leave, In/Out, OT & Monthly Excel (Barcode නොමැතිව)",
            iconEmoji = "🏢",
            mode = BusinessWorkspaceMode.COMPANY_ATTENDANCE,
            defaultCategories = listOf(
                "Administration", "Accounts & Finance", "Sales & Marketing", "Operations",
                "IT & Support", "Human Resources", "Logistics & Delivery", "Security & Maintenance"
            ),
            defaultUnits = listOf("day", "hr", "shift", "month"),
            defaultInvoicePrefix = "ATT",
            defaultReceiptFooter = "Monthly Employee Attendance Summary",
            keywords = listOf(
                "company", "company attendance", "company attandance", "attendance", "attandance",
                "office", "staff attendance", "employee", "workforce", "hr", "payroll",
                "ආයතන", "කම්පැනි", "කාර්යාල", "සේවක", "පැමිණීම"
            ),
            featureSummary = "Clean Attendance-Only Workspace (No Barcode, No POS): 1-Tap Present/Late/Half-Day/Leave/Absent, In & Out Time, OT Hours, Departments/Shifts, Bulk Employee Import & Monthly Excel Sheet.",
            terminology = COMPANY_ATTENDANCE_TERMS
        ),
        BusinessTypeProfile(
            id = "FACTORY_WORKFORCE",
            displayName = "Factory / Garment Attendance",
            group = "Company & Workforce Attendance",
            subtitle = "කර්මාන්තශාලා / ඇඟලුම් • Shift Roster, Line Attendance, OT Hours & Payroll Sheet",
            iconEmoji = "🏭",
            mode = BusinessWorkspaceMode.COMPANY_ATTENDANCE,
            defaultCategories = listOf(
                "Production Line A", "Production Line B", "Cutting", "Sewing",
                "Quality Control (QC)", "Packing & Dispatch", "Stores", "Maintenance"
            ),
            defaultUnits = listOf("shift", "hr", "day", "month"),
            defaultInvoicePrefix = "FAC",
            defaultReceiptFooter = "Factory Shift Attendance & OT Register",
            keywords = listOf("factory", "garment", "manufacturing", "plant", "shift roster", "කර්මාන්තශාලා", "ගාමන්ට්"),
            featureSummary = "Production line & shift attendance without barcode clutter: Mark All Present, Half-Day, Leave, OT hours tracking & Excel payroll export.",
            terminology = COMPANY_ATTENDANCE_TERMS.copy(
                navCatalog = "Shifts",
                itemSingular = "Line / Shift",
                itemPlural = "Lines & Shifts"
            )
        ),
        BusinessTypeProfile(
            id = "SITE_CONTRACTOR_ATTENDANCE",
            displayName = "Construction / Site Attendance",
            group = "Company & Workforce Attendance",
            subtitle = "ඉදිකිරීම් / වැඩබිම් සේවක පැමිණීම • Site Teams, Daily Roll-Call, Half-Day & OT",
            iconEmoji = "👷",
            mode = BusinessWorkspaceMode.COMPANY_ATTENDANCE,
            defaultCategories = listOf(
                "Main Site Team", "Masonry", "Carpentry", "Electrical",
                "Plumbing", "Helpers & Labour", "Transport & Machinery", "Site Supervisors"
            ),
            defaultUnits = listOf("day", "hr", "shift"),
            defaultInvoicePrefix = "SIT",
            defaultReceiptFooter = "Daily Site Attendance Register",
            keywords = listOf("construction", "site attendance", "contractor", "labour", "labor", "estate", "plantation", "වැඩබිම්", "ඉදිකිරීම්"),
            featureSummary = "Fast mobile roll-call for site workers (no barcode/POS): Site teams, Present/Late/Half-Day/Absent, OT hours & WhatsApp/Excel daily & monthly reports.",
            terminology = COMPANY_ATTENDANCE_TERMS.copy(
                navCatalog = "Sites",
                navPeople = "Workers",
                itemSingular = "Site / Team",
                itemPlural = "Sites & Teams",
                partySingular = "Worker",
                partyPlural = "Workers"
            )
        ),

        // ==================== FOOD & BEVERAGE ====================
        BusinessTypeProfile(
            id = "RESTAURANT",
            displayName = "Restaurant & Hotel (Dining)",
            group = "Food & Beverage",
            subtitle = "අවන්හල / හෝටලය • Menu Categories & Fast Order Billing",
            iconEmoji = "🍽️",
            mode = BusinessWorkspaceMode.FOOD_BEVERAGE,
            defaultCategories = listOf(
                "Rice & Curry", "Fried Rice & Kottu", "Noodles & Pasta", "Curries & Devilled",
                "Short Eats & Starters", "Soups & Salads", "Desserts", "Soft Drinks", "Hot Beverages", "Takeaway Packs"
            ),
            defaultUnits = listOf("portion", "plate", "pcs", "btl", "cup", "pkt"),
            defaultInvoicePrefix = "ORD",
            defaultReceiptFooter = "රසවත් ආහාර වේලක්! නැවත එන්න.\nEnjoy your meal! Thank you!",
            keywords = listOf("restaurant", "dining", "eatery", "kottu", "biryani", "food", "canteen", "අවන්හල"),
            featureSummary = "Menu-driven fast ordering, pinned popular dishes, Hold Table/Order bills & thermal order receipts.",
            terminology = FOOD_TERMS
        ),
        BusinessTypeProfile(
            id = "BAKERY_PASTRY",
            displayName = "Bakery & Pastry Shop",
            group = "Food & Beverage",
            subtitle = "බේකරිය • Bread, Short Eats, Cakes & Custom Orders",
            iconEmoji = "🥐",
            mode = BusinessWorkspaceMode.FOOD_BEVERAGE,
            defaultCategories = listOf(
                "Bread & Loaves", "Buns & Rolls", "Short Eats", "Birthday Cakes",
                "Gateaux & Slices", "Pastries & Donuts", "Traditional Sweets", "Biscuits", "Tea & Drinks"
            ),
            defaultUnits = listOf("pcs", "kg", "g", "box", "pkt", "loaf"),
            defaultInvoicePrefix = "BKR",
            defaultReceiptFooter = "Freshly baked with love! Thank you!",
            keywords = listOf("bakery", "pastry", "cake", "bread", "sweet", "බේකරි"),
            featureSummary = "Bakery menu grid, cake weight pricing (kg/g), expiry/batch alerts & 30×15mm date/price stickers.",
            terminology = FOOD_TERMS
        ),
        BusinessTypeProfile(
            id = "CAFE_JUICE_BAR",
            displayName = "Cafe, Tea Shop & Juice Bar",
            group = "Food & Beverage",
            subtitle = "කැෆේ සහ ජූස් බාර් • Coffee, Tea, Shakes & Snacks",
            iconEmoji = "☕",
            mode = BusinessWorkspaceMode.FOOD_BEVERAGE,
            defaultCategories = listOf(
                "Hot Coffee", "Iced Coffee", "Ceylon Tea", "Fresh Juices", "Smoothies & Shakes",
                "Sandwiches & Wraps", "Cakes & Brownies", "Bottled Drinks"
            ),
            defaultUnits = listOf("cup", "glass", "pcs", "btl", "L"),
            defaultInvoicePrefix = "CAF",
            defaultReceiptFooter = "Have a wonderful day! Come back soon!",
            keywords = listOf("cafe", "coffee", "tea", "juice", "smoothie", "bubble tea", "ice cream", "කැෆේ"),
            featureSummary = "1-tap drink & snack menu, fast rush-hour checkout & clean café receipts.",
            terminology = FOOD_TERMS
        ),
        BusinessTypeProfile(
            id = "FAST_FOOD",
            displayName = "Fast Food & Takeaway",
            group = "Food & Beverage",
            subtitle = "ෆාස්ට් ෆුඩ් • Burgers, Pizza, Subs & Combos",
            iconEmoji = "🍔",
            mode = BusinessWorkspaceMode.FOOD_BEVERAGE,
            defaultCategories = listOf(
                "Burgers", "Submarines", "Pizzas", "Fried Chicken", "Fries & Sides",
                "Combo Meals", "Dips & Add-ons", "Cold Drinks"
            ),
            defaultUnits = listOf("pcs", "meal", "box", "btl", "cup"),
            defaultInvoicePrefix = "FF",
            defaultReceiptFooter = "Hot, fresh & fast! Thank you!",
            keywords = listOf("fast food", "burger", "pizza", "takeaway", "shawarma", "kebab", "street food"),
            featureSummary = "Combo & quick-pick grid, Hold Order support & instant thermal order receipts.",
            terminology = FOOD_TERMS
        ),
        BusinessTypeProfile(
            id = "CATERING_EVENTS",
            displayName = "Catering & Event Management",
            group = "Food & Beverage",
            subtitle = "කේටරින් සහ උත්සව සේවා • Buffets, Packets & Rentals",
            iconEmoji = "🍱",
            mode = BusinessWorkspaceMode.FOOD_BEVERAGE,
            defaultCategories = listOf(
                "Lunch Packets", "Breakfast Packs", "Buffet Menus", "Party Platters",
                "Desserts", "Beverage Service", "Chair & Tent Rentals", "Staff & Setup"
            ),
            defaultUnits = listOf("pkt", "head", "set", "day", "pcs"),
            defaultInvoicePrefix = "CAT",
            defaultReceiptFooter = "Thank you for trusting us with your special event!",
            keywords = listOf("catering", "event", "wedding", "buffet", "banquet", "කේටරින්"),
            featureSummary = "Per-head/packet billing, advance deposit ledger & event invoice PDFs.",
            terminology = FOOD_TERMS
        ),

        // ==================== SERVICES & REPAIR ====================
        BusinessTypeProfile(
            id = "SALON_SPA",
            displayName = "Salon, Barber & Spa",
            group = "Services & Repair",
            subtitle = "සැලූන් / බාබර් ෂොප් • Treatments, Packages & Products",
            iconEmoji = "💇",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Haircut & Styling", "Beard & Shave", "Hair Color & Rebonding", "Facial & Cleanup",
                "Bridal & Dressing", "Manicure & Pedicure", "Spa & Massage", "Hair & Skin Products"
            ),
            defaultUnits = listOf("service", "session", "pkg", "pcs", "btl"),
            defaultInvoicePrefix = "SLN",
            defaultReceiptFooter = "Look great, feel great! Thank you for visiting!",
            keywords = listOf("salon", "saloon", "barber", "spa", "hair", "bridal", "parlour", "සැලූන්"),
            featureSummary = "Service menu billing, client history, bridal advance ledger & retail beauty add-ons.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "VEHICLE_SERVICE",
            displayName = "Garage / Vehicle Service Center",
            group = "Services & Repair",
            subtitle = "ගරාජ් සහ සර්විස් සෙන්ටර් • Wash, Repairs & Spare Parts",
            iconEmoji = "🔧",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Full Service", "Body Wash & Detailing", "Oil & Filter Change", "Engine & Gearbox",
                "Brake & Suspension", "Wheel Alignment & Balancing", "AC & Electrical", "Tinkering & Paint", "Spare Parts"
            ),
            defaultUnits = listOf("job", "hr", "pcs", "L", "set"),
            defaultInvoicePrefix = "GAR",
            defaultReceiptFooter = "Thank you! Drive safely!",
            keywords = listOf("garage", "vehicle service", "car wash", "mechanic", "workshop", "auto repair", "ගරාජ්"),
            featureSummary = "Job + spare part billing on one receipt, client vehicle history & credit accounts.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "TECH_REPAIR",
            displayName = "Phone & Computer Repair Center",
            group = "Services & Repair",
            subtitle = "දුරකථන / පරිගණක අලුත්වැඩියා • Repairs, Parts & Software",
            iconEmoji = "💻",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Display & Glass Repair", "Battery Replacement", "Charging Port & IC", "Software & OS Install",
                "Data Recovery", "Laptop Servicing", "Diagnostics", "Spare Parts & Accessories"
            ),
            defaultUnits = listOf("job", "pcs", "hr", "set"),
            defaultInvoicePrefix = "REP",
            defaultReceiptFooter = "Thank you! Please keep receipt for service warranty.",
            keywords = listOf("repair", "phone repair", "computer repair", "service center", "it support", "අලුත්වැඩියා"),
            featureSummary = "Repair job billing, barcode job-ticket stickers, parts & client history.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "LAUNDRY",
            displayName = "Laundry & Dry Cleaning",
            group = "Services & Repair",
            subtitle = "ලොන්ඩරි සේවා • Wash/Kg, Dry Clean & Express Pressing",
            iconEmoji = "🧺",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Wash & Fold (per kg)", "Wash & Iron", "Dry Cleaning", "Pressing / Ironing",
                "Sarees & Formal Suits", "Curtains & Bedding", "Express Same-Day"
            ),
            defaultUnits = listOf("pcs", "kg", "set", "pair"),
            defaultInvoicePrefix = "LND",
            defaultReceiptFooter = "Fresh, clean & crisp! Thank you!",
            keywords = listOf("laundry", "dry clean", "wash", "ironing", "ලොන්ඩරි"),
            featureSummary = "Per-kg and per-piece laundry billing, client pick-up ledger & garment tags.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "TAILOR",
            displayName = "Tailor & Dressmaking Studio",
            group = "Services & Repair",
            subtitle = "ටේලර් / ඇඳුම් මැසීම • Custom Orders, Alterations & Deposits",
            iconEmoji = "🧵",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Shirts & Trousers", "Saree Blouses", "Frocks & Dresses", "Suits & Blazers",
                "School Uniforms", "Alterations", "Curtains", "Fabrics & Buttons"
            ),
            defaultUnits = listOf("pcs", "set", "m", "job"),
            defaultInvoicePrefix = "TLR",
            defaultReceiptFooter = "Tailored to perfection! Please bring receipt at pickup.",
            keywords = listOf("tailor", "dressmaking", "sewing", "stitching", "ටේලර්", "ඇඳුම්"),
            featureSummary = "Custom stitching billing, advance deposit/balance ledger & WhatsApp pickup receipts.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "PRINTING_STUDIO",
            displayName = "Printing Press, Studio & Photocopy",
            group = "Services & Repair",
            subtitle = "ප්‍රින්ටින්, ෆොටෝ ස්ටුඩියෝ සහ ෆොටෝකොපි",
            iconEmoji = "🖨️",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Photocopy", "Color & Laser Print", "Passport & Studio Photos", "Lamination & Binding",
                "Banners & Flex (sq.ft)", "Business Cards & Stickers", "Graphic Design", "Frames & Albums"
            ),
            defaultUnits = listOf("pcs", "sqft", "page", "set", "job"),
            defaultInvoicePrefix = "PRT",
            defaultReceiptFooter = "Thank you for printing with us!",
            keywords = listOf("print", "printing", "studio", "photo", "photocopy", "communication", "design", "ස්ටුඩියෝ"),
            featureSummary = "Per-page/sq.ft billing, design advance tracking & fast walk-in receipts.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "GYM_FITNESS",
            displayName = "Gym & Fitness Center",
            group = "Services & Repair",
            subtitle = "ජිම් සහ ශාරීරික යෝග්‍යතා මධ්‍යස්ථාන • Memberships & Supplements",
            iconEmoji = "🏋️",
            mode = BusinessWorkspaceMode.TUITION_EDUCATION,
            defaultCategories = listOf(
                "Monthly Membership", "Quarterly / Annual Plan", "Personal Training", "Day Pass",
                "Zumba / Aerobics", "Protein & Supplements", "Drinks & Water"
            ),
            defaultUnits = listOf("month", "day", "session", "pcs"),
            defaultInvoicePrefix = "GYM",
            defaultReceiptFooter = "Stay strong, stay healthy! Thank you!",
            keywords = listOf("gym", "fitness", "workout", "crossfit", "yoga", "zumba", "ජිම්"),
            featureSummary = "Member check-in attendance, QR member cards, monthly membership fee tracker & reminders.",
            terminology = TUITION_TERMS.copy(
                navPrimary = "Check-In",
                navCatalog = "Plans",
                navPeople = "Members",
                primaryActionLabel = "Member Check-In",
                secondaryActionLabel = "Collect Fees",
                itemSingular = "Plan",
                itemPlural = "Plans",
                partySingular = "Member",
                partyPlural = "Members",
                billsLabel = "Fee Receipts",
                barcodeMenuLabel = "Member ID Cards"
            )
        ),
        BusinessTypeProfile(
            id = "TRANSPORT_LOGISTICS",
            displayName = "Delivery, Transport & Hire",
            group = "Services & Repair",
            subtitle = "ප්‍රවාහන, කුරියර් සහ වාහන කුලී සේවා",
            iconEmoji = "🚚",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Local Delivery", "Express Courier", "Vehicle Hire (km/day)", "Airport Drop/Pickup",
                "Heavy Freight", "Loading & Packing", "Waiting Charges"
            ),
            defaultUnits = listOf("trip", "km", "day", "hr", "kg"),
            defaultInvoicePrefix = "TRN",
            defaultReceiptFooter = "Safe, reliable delivery! Thank you!",
            keywords = listOf("delivery", "transport", "courier", "logistics", "taxi", "hire", "rent a car", "ප්‍රවාහන"),
            featureSummary = "Per-trip/km billing, corporate client credit ledger & 60×40mm waybill stickers.",
            terminology = SERVICE_TERMS
        ),
        BusinessTypeProfile(
            id = "REAL_ESTATE_RENTAL",
            displayName = "Property, Boarding & Rental",
            group = "Services & Repair",
            subtitle = "බෝඩිං, කාමර කුලී සහ දේපළ කළමනාකරණය",
            iconEmoji = "🏢",
            mode = BusinessWorkspaceMode.SERVICES,
            defaultCategories = listOf(
                "Monthly Rent", "Key Money / Deposit", "Electricity Bill", "Water Bill",
                "Maintenance Fee", "Parking Fee", "Broker Commission"
            ),
            defaultUnits = listOf("month", "day", "unit", "job"),
            defaultInvoicePrefix = "RNT",
            defaultReceiptFooter = "Thank you for your timely payment!",
            keywords = listOf("rent", "rental", "boarding", "annex", "property", "real estate", "බෝඩිං", "කුලී"),
            featureSummary = "Tenant rent & utility receipts, due balance tracking & WhatsApp statements.",
            terminology = SERVICE_TERMS.copy(partySingular = "Tenant", partyPlural = "Tenants", navPeople = "Tenants")
        ),

        // ==================== HEALTHCARE & CLINICS ====================
        BusinessTypeProfile(
            id = "MEDICAL_CLINIC",
            displayName = "Medical Clinic / Channeling",
            group = "Healthcare & Clinics",
            subtitle = "වෛද්‍ය මධ්‍යස්ථානය • Consultations, Medicines & Patients",
            iconEmoji = "🩺",
            mode = BusinessWorkspaceMode.HEALTHCARE,
            defaultCategories = listOf(
                "Doctor Consultation", "Channeling Fee", "OPD Medicines", "Injections & Nebulizer",
                "Wound Dressing", "ECG & Checkups", "Medical Certificates", "Lab Referrals"
            ),
            defaultUnits = listOf("visit", "pcs", "tab", "strip", "btl"),
            defaultInvoicePrefix = "CLN",
            defaultReceiptFooter = "Wishing you good health! • නිරෝගී සුව පතමු!",
            keywords = listOf("clinic", "doctor", "medical", "channeling", "hospital", "dispensary", "ayurveda", "වෛද්‍ය"),
            featureSummary = "Patient billing, consultation & treatment catalog, medicine expiry alerts & clinic receipts.",
            terminology = HEALTHCARE_TERMS
        ),
        BusinessTypeProfile(
            id = "DENTAL_CLINIC",
            displayName = "Dental Clinic",
            group = "Healthcare & Clinics",
            subtitle = "දන්ත වෛද්‍ය සායනය • Treatments, X-Ray & Patient Billing",
            iconEmoji = "🦷",
            mode = BusinessWorkspaceMode.HEALTHCARE,
            defaultCategories = listOf(
                "Consultation", "Scaling & Polishing", "Tooth Filling", "Extraction",
                "Root Canal", "Braces & Orthodontics", "Dental X-Ray", "Oral Care Products"
            ),
            defaultUnits = listOf("visit", "tooth", "pkg", "pcs"),
            defaultInvoicePrefix = "DNT",
            defaultReceiptFooter = "Keep smiling! Thank you for visiting!",
            keywords = listOf("dental", "dentist", "tooth", "orthodontic", "දන්ත"),
            featureSummary = "Dental procedure billing, multi-visit installment ledger & patient records.",
            terminology = HEALTHCARE_TERMS
        ),
        BusinessTypeProfile(
            id = "DIAGNOSTIC_LAB",
            displayName = "Medical Laboratory / Diagnostics",
            group = "Healthcare & Clinics",
            subtitle = "රසායනාගාර සේවා • Blood Tests, Scans & Sample Barcodes",
            iconEmoji = "🧪",
            mode = BusinessWorkspaceMode.HEALTHCARE,
            defaultCategories = listOf(
                "FBC & Blood Tests", "Lipid & Sugar Profile", "Liver & Kidney Profile",
                "Urine & Stool Tests", "Thyroid & Hormones", "Health Packages", "Home Sample Collection"
            ),
            defaultUnits = listOf("test", "pkg", "visit"),
            defaultInvoicePrefix = "LAB",
            defaultReceiptFooter = "Accurate diagnostics, caring service. Thank you!",
            keywords = listOf("lab", "laboratory", "diagnostic", "blood test", "scan", "රසායනාගාර"),
            featureSummary = "Lab test catalog, 30×15mm sample tube barcode stickers & WhatsApp receipts.",
            terminology = HEALTHCARE_TERMS
        ),

        // ==================== HOSPITALITY & TRAVEL ====================
        BusinessTypeProfile(
            id = "HOTEL_GUESTHOUSE",
            displayName = "Hotel / Guesthouse / Villa",
            group = "Hospitality & Travel",
            subtitle = "හෝටල් / ගෙස්ට් හවුස් / විලා • Rooms, Dining & Guest Folios",
            iconEmoji = "🏨",
            mode = BusinessWorkspaceMode.HOSPITALITY,
            defaultCategories = listOf(
                "Standard Rooms", "Deluxe Rooms", "Family Suites", "Breakfast & Dining",
                "Room Service", "Mini Bar", "Laundry Service", "Airport Transfer & Tours"
            ),
            defaultUnits = listOf("night", "day", "pcs", "pkg"),
            defaultInvoicePrefix = "HTL",
            defaultReceiptFooter = "Thank you for staying with us! Safe travels!",
            keywords = listOf("hotel", "guesthouse", "guest house", "villa", "resort", "cabana", "homestay", "bnb", "විලා"),
            featureSummary = "Room & dining folio billing, guest balances & clean itemized thermal/PDF invoices.",
            terminology = HOSPITALITY_TERMS
        ),
        BusinessTypeProfile(
            id = "TRAVEL_TOURS",
            displayName = "Travel & Tour Agency",
            group = "Hospitality & Travel",
            subtitle = "සංචාරක සේවා • Tour Packages, Tickets & Transfers",
            iconEmoji = "✈️",
            mode = BusinessWorkspaceMode.HOSPITALITY,
            defaultCategories = listOf(
                "Day Tours", "Round Tours", "Airport Transfers", "Hotel Reservations",
                "Air Ticketing", "Visa & Insurance", "Safari & Excursions", "Guide Service"
            ),
            defaultUnits = listOf("pkg", "pax", "day", "trip"),
            defaultInvoicePrefix = "TRV",
            defaultReceiptFooter = "Have a memorable journey! Thank you!",
            keywords = listOf("travel", "tour", "agency", "ticketing", "safari", "visa", "සංචාරක"),
            featureSummary = "Tour package billing, advance payment ledger & WhatsApp travel invoices.",
            terminology = HOSPITALITY_TERMS
        )
    )

    val DEFAULT_PROFILE: BusinessTypeProfile = ALL_PROFILES.first()

    /**
     * Resolves any saved [businessType] string (exact display name, ID, legacy string like
     * "Grocery & Retail", or any custom user-typed industry name) to the best matching
     * [BusinessTypeProfile]. Custom names preserve their display label while inheriting the
     * smartest matching workspace mode & categories.
     */
    fun resolve(businessType: String?): BusinessTypeProfile {
        val raw = businessType?.trim().orEmpty()
        if (raw.isEmpty()) return DEFAULT_PROFILE

        // 1. Exact ID or display name match
        ALL_PROFILES.firstOrNull {
            it.id.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true)
        }?.let { return it }

        // 2. Smart keyword match across all global categories (prefer whole-word & longest keyword so
        //    short substrings like "dance" inside "attendance" never hijack the right profile)
        val lower = raw.lowercase()
        val words = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
        val matched = ALL_PROFILES
            .mapNotNull { profile ->
                val bestScore = profile.keywords.maxOfOrNull { kw ->
                    val k = kw.lowercase()
                    when {
                        lower == k -> 10_000 + k.length
                        k in words -> 1_000 + k.length
                        k.contains(' ') && lower.contains(k) -> 2_000 + k.length
                        lower.contains(k) -> k.length
                        else -> 0
                    }
                } ?: 0
                if (bestScore > 0) profile to bestScore else null
            }
            .maxByOrNull { it.second }
            ?.first
        if (matched != null) {
            return matched.copy(displayName = raw)
        }

        // 3. Unknown custom business type -> clean flexible retail/service workspace keeping user's exact name
        return DEFAULT_PROFILE.copy(
            id = "CUSTOM",
            displayName = raw,
            group = "Custom Business",
            subtitle = "Custom Business Profile",
            iconEmoji = "🏢"
        )
    }

    /** Common Sri Lankan & global tuition subjects for arrow dropdowns. */
    val TUITION_SUBJECTS: List<String> = listOf(
        "Mathematics", "Science", "English", "Sinhala", "Tamil", "ICT",
        "Combined Maths", "Physics", "Chemistry", "Biology",
        "Accounting", "Business Studies", "Economics", "Commerce",
        "History", "Geography", "Buddhism", "Art", "Music", "Dancing",
        "Scholarship (Grade 5)", "Spoken English", "Paper Class", "General"
    )

    /** Common grades / batches for tuition & academies. */
    val TUITION_GRADES: List<String> = listOf(
        "Preschool", "Grade 1", "Grade 2", "Grade 3", "Grade 4", "Grade 5 (Scholarship)",
        "Grade 6", "Grade 7", "Grade 8", "Grade 9", "Grade 10 (O/L)", "Grade 11 (O/L)",
        "2026 A/L", "2027 A/L", "2028 A/L", "Revision", "Diploma / Adult", "All Grades"
    )

    /** Common employee designations / roles for Company Attendance dropdowns. */
    val COMPANY_DESIGNATIONS: List<String> = listOf(
        "Staff", "Manager", "Assistant Manager", "Supervisor", "Team Leader",
        "Executive", "Accountant", "Accounts Clerk", "Office Clerk", "Receptionist",
        "Sales Executive", "Sales Rep", "Technician", "Machine Operator", "Quality Inspector",
        "Store Keeper", "Driver", "Delivery Rider", "Helper", "Security Officer", "Cleaner", "Intern"
    )

    /** Common office / factory / site shift schedules for dropdown selection. */
    val COMPANY_SHIFTS: List<String> = listOf(
        "08:30 AM - 05:00 PM",
        "08:00 AM - 05:00 PM",
        "09:00 AM - 06:00 PM",
        "08:00 AM - 04:30 PM",
        "Day Shift (07:00 AM - 07:00 PM)",
        "Night Shift (07:00 PM - 07:00 AM)",
        "Morning Shift (06:00 AM - 02:00 PM)",
        "Evening Shift (02:00 PM - 10:00 PM)",
        "Flexible / Field Work"
    )
}

/** Pure Kotlin helper utilities for Tuition / Academy Mode (100% JVM unit-testable). */
object TuitionHelpers {
    private val MONTH_NAMES = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun calculateNetFeeCents(monthlyFeeCents: Long, concessionPercent: Double): Long {
        if (monthlyFeeCents <= 0L) return 0L
        val pct = concessionPercent.coerceIn(0.0, 100.0)
        return kotlin.math.round(monthlyFeeCents * (1.0 - pct / 100.0)).toLong().coerceAtLeast(0L)
    }

    fun parseEnrolledClassIds(raw: String): Set<String> =
        raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun formatEnrolledClassIds(ids: Collection<String>): String =
        ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

    fun todayDateKey(epochMillis: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMillis }
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(y, m, d)
    }

    fun currentMonthKey(epochMillis: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMillis }
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        return "%04d-%02d".format(y, m)
    }

    fun shiftMonthKey(monthKey: String, deltaMonths: Int): String {
        val parts = monthKey.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return currentMonthKey()
        val m = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, y)
            set(java.util.Calendar.MONTH, m)
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            add(java.util.Calendar.MONTH, deltaMonths)
        }
        return "%04d-%02d".format(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1)
    }

    fun formatMonthLabel(monthKey: String): String {
        val parts = monthKey.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return monthKey
        val mIdx = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val name = MONTH_NAMES.getOrElse(mIdx) { parts.getOrNull(1).orEmpty() }
        return "$name $y"
    }

    fun concessionLabel(concessionPercent: Double): String = when {
        concessionPercent >= 99.5 -> "Free Card (100%)"
        concessionPercent in 49.5..50.5 -> "Half Card (50%)"
        concessionPercent > 0.0 -> "${concessionPercent.toInt()}% Off"
        else -> "Full Fee"
    }
}

/**
 * Structured time/OT/remark metadata stored safely inside TuitionAttendanceEntity.note
 * for Company Attendance Mode (zero database migration required).
 */
data class CompanyAttendanceMeta(
    val checkIn: String = "",
    val checkOut: String = "",
    val otHours: Double = 0.0,
    val remark: String = ""
)

data class EmployeeMonthlyAttendanceSummary(
    val presentDays: Int = 0,
    val lateDays: Int = 0,
    val halfDays: Int = 0,
    val leaveDays: Int = 0,
    val absentDays: Int = 0,
    val totalOtHours: Double = 0.0
) {
    val totalMarkedDays: Int get() = presentDays + lateDays + halfDays + leaveDays + absentDays
    /** Standard Sri Lanka HR payable days: Present + Late = 1.0, Half-Day = 0.5. */
    val payableDays: Double get() = presentDays + lateDays + (halfDays * 0.5)
    val attendancePercent: Int
        get() = if (totalMarkedDays <= 0) 0 else kotlin.math.round((payableDays / totalMarkedDays.toDouble()) * 100.0).toInt().coerceIn(0, 100)
}

/** Pure Kotlin utilities for Company / Workforce Attendance Mode (100% JVM unit-testable). */
object CompanyAttendanceHelpers {
    const val STATUS_PRESENT = "PRESENT"
    const val STATUS_LATE = "LATE"
    const val STATUS_HALF_DAY = "HALF_DAY"
    const val STATUS_LEAVE = "LEAVE"
    const val STATUS_ABSENT = "ABSENT"

    private const val META_PREFIX = "CA|"

    fun formatClockHHmm(epochMillis: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMillis }
        return "%02d:%02d".format(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
    }

    fun encodeMeta(meta: CompanyAttendanceMeta): String {
        val cleanIn = meta.checkIn.trim().replace("|", "")
        val cleanOut = meta.checkOut.trim().replace("|", "")
        val cleanOt = if (meta.otHours > 0.0) ((kotlin.math.round(meta.otHours * 10.0)) / 10.0) else 0.0
        val cleanRemark = meta.remark.trim().replace("|", " ").take(140)
        if (cleanIn.isEmpty() && cleanOut.isEmpty() && cleanOt <= 0.0 && cleanRemark.isEmpty()) return ""
        val parts = mutableListOf<String>()
        if (cleanIn.isNotEmpty()) parts += "IN=$cleanIn"
        if (cleanOut.isNotEmpty()) parts += "OUT=$cleanOut"
        if (cleanOt > 0.0) parts += "OT=${formatHours(cleanOt)}"
        if (cleanRemark.isNotEmpty()) parts += "NOTE=$cleanRemark"
        return META_PREFIX + parts.joinToString("|")
    }

    fun parseMeta(rawNote: String?): CompanyAttendanceMeta {
        val raw = rawNote?.trim().orEmpty()
        if (raw.isEmpty()) return CompanyAttendanceMeta()
        if (!raw.startsWith(META_PREFIX)) {
            return CompanyAttendanceMeta(remark = raw)
        }
        var checkIn = ""
        var checkOut = ""
        var ot = 0.0
        var remark = ""
        raw.removePrefix(META_PREFIX).split("|").forEach { token ->
            val eq = token.indexOf('=')
            if (eq > 0) {
                val k = token.substring(0, eq).trim().uppercase()
                val v = token.substring(eq + 1).trim()
                when (k) {
                    "IN" -> checkIn = v
                    "OUT" -> checkOut = v
                    "OT" -> ot = v.toDoubleOrNull()?.coerceIn(0.0, 24.0) ?: 0.0
                    "NOTE" -> remark = v
                }
            }
        }
        return CompanyAttendanceMeta(checkIn = checkIn, checkOut = checkOut, otHours = ot, remark = remark)
    }

    fun formatHours(hours: Double): String {
        val r = kotlin.math.round(hours * 10.0) / 10.0
        return if (r == kotlin.math.floor(r)) r.toInt().toString() else "%.1f".format(r)
    }

    fun formatDays(days: Double): String {
        val r = kotlin.math.round(days * 10.0) / 10.0
        return if (r == kotlin.math.floor(r)) r.toInt().toString() else "%.1f".format(r)
    }

    fun statusShortLabel(status: String): String = when (status.uppercase()) {
        STATUS_PRESENT -> "Present"
        STATUS_LATE -> "Late"
        STATUS_HALF_DAY -> "Half Day"
        STATUS_LEAVE -> "Leave"
        STATUS_ABSENT -> "Absent"
        else -> status
    }

    fun statusCellCode(status: String): String = when (status.uppercase()) {
        STATUS_PRESENT -> "P"
        STATUS_LATE -> "L"
        STATUS_HALF_DAY -> "H"
        STATUS_LEAVE -> "LV"
        STATUS_ABSENT -> "A"
        else -> "-"
    }

    fun summarizeRecords(records: List<Pair<String, String>>): EmployeeMonthlyAttendanceSummary {
        var present = 0
        var late = 0
        var half = 0
        var leave = 0
        var absent = 0
        var ot = 0.0
        records.forEach { (status, note) ->
            when (status.uppercase()) {
                STATUS_PRESENT -> present++
                STATUS_LATE -> late++
                STATUS_HALF_DAY -> half++
                STATUS_LEAVE -> leave++
                STATUS_ABSENT -> absent++
            }
            ot += parseMeta(note).otHours
        }
        return EmployeeMonthlyAttendanceSummary(
            presentDays = present,
            lateDays = late,
            halfDays = half,
            leaveDays = leave,
            absentDays = absent,
            totalOtHours = kotlin.math.round(ot * 10.0) / 10.0
        )
    }

    fun shiftDateKey(dateKey: String, deltaDays: Int): String {
        val parts = dateKey.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: return TuitionHelpers.todayDateKey()
        val m = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, y)
            set(java.util.Calendar.MONTH, m)
            set(java.util.Calendar.DAY_OF_MONTH, d)
            add(java.util.Calendar.DAY_OF_MONTH, deltaDays)
        }
        return "%04d-%02d-%02d".format(
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }
}

