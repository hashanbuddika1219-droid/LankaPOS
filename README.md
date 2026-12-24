# LankaPOS — Fast Offline-First Android POS

A brand-new, clean white & royal blue Point of Sale (POS) and Retail Management System built from scratch for Sri Lankan shops (groceries, supermarkets, pharmacies, hardware, clothing & retail).

- **Package ID:** `com.lankapos.app`
- **Architecture:** Kotlin + Jetpack Compose (Material 3) + **Room SQLite (WAL mode)** offline-first + optional **Firebase Auth & Firestore** cloud sync
- **Defaults:** `LKR`, `Asia/Colombo`, `DD/MM/YYYY`, tax disabled by default (`taxEnabled = false`), English / සිංහල / தமிழ்

## Key Features
- **Ultra-Fast 1-Tap Billing:** Instant search, Camera Barcode Scanner (ML Kit, 13 formats, continuous mode, torch, 2x zoom), external Bluetooth/USB HID scanner support, 1-tap product add with haptic feedback, single-step Checkout sheet (`Exact`, `500`, `1000`, `2000`, `5000` cash presets), live emerald **Change** display, split payments, credit sales, hold/resume bills, returns & exchanges.
- **Exact Integer-Cent Financial Math:** All monetary values stored in Room as `Long` cents — zero floating-point drift.
- **Thermal Printing (ESC/POS):** Bluetooth Classic (RFCOMM), BLE (GATT), Wi-Fi/LAN TCP (port 9100), USB OTG, 58mm/80mm, **Sinhala/Tamil/English raster bitmap printing** + logo + BRN/TIN, verified connection state only.
- **Inventory & Bulk Tools:** Indexed catalog ready for 50,000+ products with pagination, Low/Out/Expiring/Expired filters, EAN-13 generator & label preview, RFC-4180 CSV import & Excel UTF-8 BOM export.
- **Customers, Suppliers, Purchases, Expenses, Cash Drawer & Reports:** Credit limits, customer discount %, PO draft/order → receive stock, Cash In/Out & shift reconciliation (shortage/excess variance), real-COGS Profit & Loss (P&L), best/slow sellers, cashier performance, PDF exports.
- **Multi-Branch, Batches & Security:** Branch switcher, atomic stock transfers, batch/expiry tracking, Staff roles (`OWNER`/`MANAGER`/`CASHIER`/`INVENTORY`/`CUSTOM`), salted stretched SHA-256 PIN lock screen, System Status, and manual JSON backup.

## Connecting Firebase Cloud Sync (Optional)
LankaPOS works 100% offline right after installing. To enable cloud backup & sync across devices:
1. Create a Firebase project and register Android package `com.lankapos.app`.
2. Enable **Email/Password Authentication** and **Cloud Firestore**.
3. Deploy `firestore.rules` from this repo.
4. Put the contents of `google-services.json` into GitHub repo secret `GOOGLE_SERVICES_JSON` (or place it locally at `app/google-services.json`) and re-run the **Build LankaPOS APK** GitHub Action.
