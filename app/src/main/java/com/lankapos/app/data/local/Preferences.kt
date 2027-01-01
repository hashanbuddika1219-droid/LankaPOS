package com.lankapos.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lankapos.app.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.lankaDataStore by preferencesDataStore(name = "lankapos_prefs")

data class CachedShopAccessPrefs(
    val uid: String = "",
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, PENDING
    val suspendedReason: String = "",
    val expiresAt: Long = 0L, // 0 = no expiry
    val createdAt: Long = 0L, // registration/activation start timestamp
    val cloudSyncAllowed: Boolean = true,
    val adminNotice: String = "",
    val signInAtMs: Long = 0L
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val LANG = stringPreferencesKey("lang")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val ACTIVE_SHOP_ID = stringPreferencesKey("active_shop_id")
        val POS_GRID_MODE = booleanPreferencesKey("pos_grid_mode")
        val LOCK_ENABLED = booleanPreferencesKey("lock_enabled")
        val OWNER_PIN_HASH = stringPreferencesKey("owner_pin_hash")
        val OWNER_PIN_SALT = stringPreferencesKey("owner_pin_salt")
        val LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
        val AUTH_SKIPPED_OFFLINE = booleanPreferencesKey("auth_skipped_offline")
        // Delta sync cursors
        val LAST_PULL_UID = stringPreferencesKey("last_pull_uid")
        val LAST_PULL_SHOP_ID = stringPreferencesKey("last_pull_shop_id")
        val LAST_PRODUCT_PULL_MS = longPreferencesKey("last_product_pull_ms")
        val LAST_CUSTOMER_PULL_MS = longPreferencesKey("last_customer_pull_ms")
        val LAST_SALE_PULL_MS = longPreferencesKey("last_sale_pull_ms")
        val LAST_EXPENSE_PULL_MS = longPreferencesKey("last_expense_pull_ms")
        val LAST_SUPPLIER_PULL_MS = longPreferencesKey("last_supplier_pull_ms")
        // Cached admin access control state (prevents offline bypass after suspension)
        val CACHED_ACCESS_UID = stringPreferencesKey("cached_access_uid")
        val CACHED_ACCESS_STATUS = stringPreferencesKey("cached_access_status")
        val CACHED_SUSPENDED_REASON = stringPreferencesKey("cached_suspended_reason")
        val CACHED_EXPIRES_AT = longPreferencesKey("cached_expires_at")
        val CACHED_CREATED_AT = longPreferencesKey("cached_created_at")
        val CACHED_CLOUD_SYNC_ALLOWED = booleanPreferencesKey("cached_cloud_sync_allowed")
        val CACHED_ADMIN_NOTICE = stringPreferencesKey("cached_admin_notice")
        val LAST_SIGN_IN_MS = longPreferencesKey("last_sign_in_ms")
        val PRINTER_WORK_MODE = stringPreferencesKey("printer_work_mode")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val LAST_AUTO_BACKUP_MS = longPreferencesKey("last_auto_backup_ms")
        val LAST_AUTO_BACKUP_SUMMARY = stringPreferencesKey("last_auto_backup_summary")
        // Saved Barcode Sticker Size & Auto-Customize preferences
        val BARCODE_SIZE_CODE = stringPreferencesKey("barcode_size_code")
        val BARCODE_CUSTOM_W_MM = stringPreferencesKey("barcode_custom_w_mm")
        val BARCODE_CUSTOM_H_MM = stringPreferencesKey("barcode_custom_h_mm")
        val BARCODE_SHOW_SHOP = booleanPreferencesKey("barcode_show_shop")
        val BARCODE_SHOW_PRICE = booleanPreferencesKey("barcode_show_price")
        val BARCODE_SHOW_UNIT = booleanPreferencesKey("barcode_show_unit")
        val BARCODE_SHOW_CODE = booleanPreferencesKey("barcode_show_code")
        // Pending 4-digit Sales Rep referral code entered before/during sign-in
        val PENDING_REP_CODE = stringPreferencesKey("pending_rep_code")
        // User-saved custom dropdown values (permanently persisted across restarts)
        val CUSTOM_SHIFTS = stringSetPreferencesKey("custom_shifts")
        val CUSTOM_DEPARTMENTS = stringSetPreferencesKey("custom_departments")
        val CUSTOM_DESIGNATIONS = stringSetPreferencesKey("custom_designations")
        // Attendance auto-calculation rules
        val ATT_GRACE_MIN = stringPreferencesKey("att_grace_min")
        val ATT_HALF_DAY_LATE_MIN = stringPreferencesKey("att_half_day_late_min")
        val ATT_MIN_FULL_PCT = stringPreferencesKey("att_min_full_pct")
        val ATT_OT_GRACE_MIN = stringPreferencesKey("att_ot_grace_min")
        // Multi-account workspace isolation tracking
        val LAST_SIGNED_IN_UID = stringPreferencesKey("last_signed_in_uid")
        // Persistent PIN brute-force lockout state (survives force-stop/restart)
        val PIN_FAIL_COUNT = longPreferencesKey("pin_fail_count")
        val PIN_LOCKOUT_UNTIL_MS = longPreferencesKey("pin_lockout_until_ms")
    }

    val languageFlow: Flow<AppLanguage> = context.lankaDataStore.data.map {
        AppLanguage.fromCode(it[Keys.LANG] ?: "en")
    }
    val darkModeFlow: Flow<Boolean> = context.lankaDataStore.data.map { it[Keys.DARK_MODE] ?: false }
    val activeShopIdFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.ACTIVE_SHOP_ID] ?: "default_shop" }
    val posGridModeFlow: Flow<Boolean> = context.lankaDataStore.data.map { it[Keys.POS_GRID_MODE] ?: true }
    val lockEnabledFlow: Flow<Boolean> = context.lankaDataStore.data.map { it[Keys.LOCK_ENABLED] ?: false }
    val ownerPinHashFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.OWNER_PIN_HASH] ?: "" }
    val ownerPinSaltFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.OWNER_PIN_SALT] ?: "" }
    val pinFailCountFlow: Flow<Int> = context.lankaDataStore.data.map { (it[Keys.PIN_FAIL_COUNT] ?: 0L).toInt().coerceAtLeast(0) }
    val pinLockoutUntilMsFlow: Flow<Long> = context.lankaDataStore.data.map { (it[Keys.PIN_LOCKOUT_UNTIL_MS] ?: 0L).coerceAtLeast(0L) }
    val lastSyncMsFlow: Flow<Long> = context.lankaDataStore.data.map { it[Keys.LAST_SYNC_MS] ?: 0L }
    val authSkippedOfflineFlow: Flow<Boolean> = context.lankaDataStore.data.map { it[Keys.AUTH_SKIPPED_OFFLINE] ?: false }
    val printerWorkModeFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.PRINTER_WORK_MODE] ?: "AUTO" }
    val dismissedUpdateVersionFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.DISMISSED_UPDATE_VERSION] ?: "" }
    val lastAutoBackupMsFlow: Flow<Long> = context.lankaDataStore.data.map { it[Keys.LAST_AUTO_BACKUP_MS] ?: 0L }
    val lastAutoBackupSummaryFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.LAST_AUTO_BACKUP_SUMMARY] ?: "" }
    val pendingRepCodeFlow: Flow<String> = context.lankaDataStore.data.map { it[Keys.PENDING_REP_CODE] ?: "" }
    val customShiftsFlow: Flow<List<String>> = context.lankaDataStore.data.map {
        (it[Keys.CUSTOM_SHIFTS] ?: emptySet()).filter { s -> s.isNotBlank() }.sorted()
    }
    val customDepartmentsFlow: Flow<List<String>> = context.lankaDataStore.data.map {
        (it[Keys.CUSTOM_DEPARTMENTS] ?: emptySet()).filter { s -> s.isNotBlank() }.sorted()
    }
    val customDesignationsFlow: Flow<List<String>> = context.lankaDataStore.data.map {
        (it[Keys.CUSTOM_DESIGNATIONS] ?: emptySet()).filter { s -> s.isNotBlank() }.sorted()
    }
    val attendanceAutoRulesFlow: Flow<com.lankapos.app.core.AttendanceAutoRules> = context.lankaDataStore.data.map { p ->
        com.lankapos.app.core.AttendanceAutoRules(
            graceMinutes = (p[Keys.ATT_GRACE_MIN]?.toIntOrNull() ?: 15).coerceIn(0, 90),
            halfDayLateMinutes = (p[Keys.ATT_HALF_DAY_LATE_MIN]?.toIntOrNull() ?: 120).coerceIn(30, 360),
            minFullDayWorkPercent = (p[Keys.ATT_MIN_FULL_PCT]?.toIntOrNull() ?: 60).coerceIn(30, 90),
            otGraceMinutes = (p[Keys.ATT_OT_GRACE_MIN]?.toIntOrNull() ?: 15).coerceIn(5, 90)
        )
    }

    val barcodeLabelConfigFlow: Flow<com.lankapos.app.core.BarcodeLabelConfig> = context.lankaDataStore.data.map { p ->
        com.lankapos.app.core.BarcodeLabelConfig(
            size = com.lankapos.app.core.BarcodeLabelSize.fromCode(p[Keys.BARCODE_SIZE_CODE] ?: "AUTO"),
            customWidthMm = (p[Keys.BARCODE_CUSTOM_W_MM]?.toIntOrNull() ?: 30).coerceIn(20, 80),
            customHeightMm = (p[Keys.BARCODE_CUSTOM_H_MM]?.toIntOrNull() ?: 15).coerceIn(12, 60),
            showShopName = p[Keys.BARCODE_SHOW_SHOP] ?: true,
            showPrice = p[Keys.BARCODE_SHOW_PRICE] ?: true,
            showUnit = p[Keys.BARCODE_SHOW_UNIT] ?: true,
            showBarcodeText = p[Keys.BARCODE_SHOW_CODE] ?: true
        )
    }

    val cachedAccessFlow: Flow<CachedShopAccessPrefs> = context.lankaDataStore.data.map { p ->
        CachedShopAccessPrefs(
            uid = p[Keys.CACHED_ACCESS_UID] ?: "",
            status = p[Keys.CACHED_ACCESS_STATUS] ?: "ACTIVE",
            suspendedReason = p[Keys.CACHED_SUSPENDED_REASON] ?: "",
            expiresAt = p[Keys.CACHED_EXPIRES_AT] ?: 0L,
            createdAt = p[Keys.CACHED_CREATED_AT] ?: 0L,
            cloudSyncAllowed = p[Keys.CACHED_CLOUD_SYNC_ALLOWED] ?: true,
            adminNotice = p[Keys.CACHED_ADMIN_NOTICE] ?: "",
            signInAtMs = p[Keys.LAST_SIGN_IN_MS] ?: 0L
        )
    }

    suspend fun setLanguage(lang: AppLanguage) { context.lankaDataStore.edit { it[Keys.LANG] = lang.code } }
    suspend fun setDarkMode(enabled: Boolean) { context.lankaDataStore.edit { it[Keys.DARK_MODE] = enabled } }
    suspend fun setActiveShopId(shopId: String) { context.lankaDataStore.edit { it[Keys.ACTIVE_SHOP_ID] = shopId } }
    suspend fun setPosGridMode(grid: Boolean) { context.lankaDataStore.edit { it[Keys.POS_GRID_MODE] = grid } }
    suspend fun setLockEnabled(enabled: Boolean) { context.lankaDataStore.edit { it[Keys.LOCK_ENABLED] = enabled } }
    suspend fun setPrinterWorkMode(modeCode: String) { context.lankaDataStore.edit { it[Keys.PRINTER_WORK_MODE] = modeCode } }
    suspend fun setDismissedUpdateVersion(ver: String) { context.lankaDataStore.edit { it[Keys.DISMISSED_UPDATE_VERSION] = ver } }
    suspend fun recordAutoBackup(ms: Long, summary: String) {
        context.lankaDataStore.edit {
            it[Keys.LAST_AUTO_BACKUP_MS] = ms
            it[Keys.LAST_AUTO_BACKUP_SUMMARY] = summary
        }
    }
    suspend fun saveBarcodeLabelConfig(cfg: com.lankapos.app.core.BarcodeLabelConfig) {
        context.lankaDataStore.edit {
            it[Keys.BARCODE_SIZE_CODE] = cfg.size.code
            it[Keys.BARCODE_CUSTOM_W_MM] = cfg.safeCustomWidthMm.toString()
            it[Keys.BARCODE_CUSTOM_H_MM] = cfg.safeCustomHeightMm.toString()
            it[Keys.BARCODE_SHOW_SHOP] = cfg.showShopName
            it[Keys.BARCODE_SHOW_PRICE] = cfg.showPrice
            it[Keys.BARCODE_SHOW_UNIT] = cfg.showUnit
            it[Keys.BARCODE_SHOW_CODE] = cfg.showBarcodeText
        }
    }

    suspend fun setOwnerPin(hash: String, salt: String) {
        context.lankaDataStore.edit {
            it[Keys.OWNER_PIN_HASH] = hash
            it[Keys.OWNER_PIN_SALT] = salt
            it[Keys.LOCK_ENABLED] = true
            it[Keys.PIN_FAIL_COUNT] = 0L
            it[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun savePinLockoutState(failCount: Int, lockoutUntilMs: Long) {
        context.lankaDataStore.edit {
            it[Keys.PIN_FAIL_COUNT] = failCount.coerceAtLeast(0).toLong()
            it[Keys.PIN_LOCKOUT_UNTIL_MS] = lockoutUntilMs.coerceAtLeast(0L)
        }
    }

    suspend fun clearPinLockoutState() {
        context.lankaDataStore.edit {
            it[Keys.PIN_FAIL_COUNT] = 0L
            it[Keys.PIN_LOCKOUT_UNTIL_MS] = 0L
        }
    }

    suspend fun setLastSyncMs(ms: Long) { context.lankaDataStore.edit { it[Keys.LAST_SYNC_MS] = ms } }
    suspend fun setAuthSkippedOffline(skipped: Boolean) { context.lankaDataStore.edit { it[Keys.AUTH_SKIPPED_OFFLINE] = skipped } }
    suspend fun setPendingRepCode(code: String) {
        val clean = com.lankapos.app.core.SalesRepUtils.sanitizeCodeInput(code)
        context.lankaDataStore.edit { it[Keys.PENDING_REP_CODE] = clean }
    }
    suspend fun getPendingRepCode(): String =
        com.lankapos.app.core.SalesRepUtils.normalizeValidCode(context.lankaDataStore.data.first()[Keys.PENDING_REP_CODE])

    suspend fun recordSignInTime(ms: Long) {
        context.lankaDataStore.edit { it[Keys.LAST_SIGN_IN_MS] = ms }
    }

    suspend fun getLastSignInMs(): Long = context.lankaDataStore.data.first()[Keys.LAST_SIGN_IN_MS] ?: 0L

    suspend fun saveCachedAccess(
        uid: String,
        status: String,
        suspendedReason: String,
        expiresAt: Long?,
        cloudSyncAllowed: Boolean,
        adminNotice: String,
        createdAt: Long = 0L
    ) {
        context.lankaDataStore.edit {
            it[Keys.CACHED_ACCESS_UID] = uid
            it[Keys.CACHED_ACCESS_STATUS] = status
            it[Keys.CACHED_SUSPENDED_REASON] = suspendedReason
            it[Keys.CACHED_EXPIRES_AT] = expiresAt ?: 0L
            if (createdAt > 0L) it[Keys.CACHED_CREATED_AT] = createdAt
            it[Keys.CACHED_CLOUD_SYNC_ALLOWED] = cloudSyncAllowed
            it[Keys.CACHED_ADMIN_NOTICE] = adminNotice
        }
    }

    suspend fun clearCachedAccess() {
        context.lankaDataStore.edit {
            it[Keys.CACHED_ACCESS_UID] = ""
            it[Keys.CACHED_ACCESS_STATUS] = "ACTIVE"
            it[Keys.CACHED_SUSPENDED_REASON] = ""
            it[Keys.CACHED_EXPIRES_AT] = 0L
            it[Keys.CACHED_CREATED_AT] = 0L
            it[Keys.CACHED_CLOUD_SYNC_ALLOWED] = true
            it[Keys.CACHED_ADMIN_NOTICE] = ""
        }
    }

    suspend fun getDeltaPullCursors(uid: String, shopId: String): Pair<Long, Long> {
        val prefs = context.lankaDataStore.data.first()
        if (prefs[Keys.LAST_PULL_UID] != uid || prefs[Keys.LAST_PULL_SHOP_ID] != shopId) {
            return 0L to 0L
        }
        return (prefs[Keys.LAST_PRODUCT_PULL_MS] ?: 0L) to (prefs[Keys.LAST_CUSTOMER_PULL_MS] ?: 0L)
    }

    suspend fun getExtendedPullCursors(uid: String, shopId: String): Triple<Long, Long, Long> {
        val prefs = context.lankaDataStore.data.first()
        if (prefs[Keys.LAST_PULL_UID] != uid || prefs[Keys.LAST_PULL_SHOP_ID] != shopId) {
            return Triple(0L, 0L, 0L)
        }
        return Triple(
            prefs[Keys.LAST_SALE_PULL_MS] ?: 0L,
            prefs[Keys.LAST_EXPENSE_PULL_MS] ?: 0L,
            prefs[Keys.LAST_SUPPLIER_PULL_MS] ?: 0L
        )
    }

    suspend fun saveDeltaPullCursors(
        uid: String,
        shopId: String,
        productPullMs: Long,
        customerPullMs: Long,
        salePullMs: Long = 0L,
        expensePullMs: Long = 0L,
        supplierPullMs: Long = 0L
    ) {
        context.lankaDataStore.edit {
            it[Keys.LAST_PULL_UID] = uid
            it[Keys.LAST_PULL_SHOP_ID] = shopId
            it[Keys.LAST_PRODUCT_PULL_MS] = productPullMs
            it[Keys.LAST_CUSTOMER_PULL_MS] = customerPullMs
            it[Keys.LAST_SALE_PULL_MS] = salePullMs
            it[Keys.LAST_EXPENSE_PULL_MS] = expensePullMs
            it[Keys.LAST_SUPPLIER_PULL_MS] = supplierPullMs
        }
    }

    suspend fun resetDeltaPullCursors() {
        context.lankaDataStore.edit {
            it[Keys.LAST_PULL_UID] = ""
            it[Keys.LAST_PULL_SHOP_ID] = ""
            it[Keys.LAST_PRODUCT_PULL_MS] = 0L
            it[Keys.LAST_CUSTOMER_PULL_MS] = 0L
            it[Keys.LAST_SALE_PULL_MS] = 0L
            it[Keys.LAST_EXPENSE_PULL_MS] = 0L
            it[Keys.LAST_SUPPLIER_PULL_MS] = 0L
        }
    }

    suspend fun addCustomShift(value: String) {
        val clean = value.trim().take(80)
        if (clean.isEmpty()) return
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_SHIFTS] ?: emptySet()
            prefs[Keys.CUSTOM_SHIFTS] = cur + clean
        }
    }

    suspend fun removeCustomShift(value: String) {
        val clean = value.trim()
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_SHIFTS] ?: emptySet()
            prefs[Keys.CUSTOM_SHIFTS] = cur.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        }
    }

    suspend fun addCustomDepartment(value: String) {
        val clean = value.trim().take(80)
        if (clean.isEmpty()) return
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_DEPARTMENTS] ?: emptySet()
            prefs[Keys.CUSTOM_DEPARTMENTS] = cur + clean
        }
    }

    suspend fun removeCustomDepartment(value: String) {
        val clean = value.trim()
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_DEPARTMENTS] ?: emptySet()
            prefs[Keys.CUSTOM_DEPARTMENTS] = cur.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        }
    }

    suspend fun addCustomDesignation(value: String) {
        val clean = value.trim().take(80)
        if (clean.isEmpty()) return
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_DESIGNATIONS] ?: emptySet()
            prefs[Keys.CUSTOM_DESIGNATIONS] = cur + clean
        }
    }

    suspend fun removeCustomDesignation(value: String) {
        val clean = value.trim()
        context.lankaDataStore.edit { prefs ->
            val cur = prefs[Keys.CUSTOM_DESIGNATIONS] ?: emptySet()
            prefs[Keys.CUSTOM_DESIGNATIONS] = cur.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        }
    }

    suspend fun saveAttendanceAutoRules(rules: com.lankapos.app.core.AttendanceAutoRules) {
        context.lankaDataStore.edit { prefs ->
            prefs[Keys.ATT_GRACE_MIN] = rules.graceMinutes.coerceIn(0, 90).toString()
            prefs[Keys.ATT_HALF_DAY_LATE_MIN] = rules.halfDayLateMinutes.coerceIn(30, 360).toString()
            prefs[Keys.ATT_MIN_FULL_PCT] = rules.minFullDayWorkPercent.coerceIn(30, 90).toString()
            prefs[Keys.ATT_OT_GRACE_MIN] = rules.otGraceMinutes.coerceIn(5, 90).toString()
        }
    }

    suspend fun getLastSignedInUid(): String =
        context.lankaDataStore.data.first()[Keys.LAST_SIGNED_IN_UID] ?: ""

    suspend fun setLastSignedInUid(uid: String) {
        context.lankaDataStore.edit { it[Keys.LAST_SIGNED_IN_UID] = uid.trim() }
    }

    private fun activeShopKeyForUid(uid: String) =
        stringPreferencesKey("active_shop_for_${uid.trim().ifBlank { "offline_guest" }.take(36)}")

    suspend fun getLastActiveShopForUid(uid: String): String =
        context.lankaDataStore.data.first()[activeShopKeyForUid(uid)] ?: ""

    suspend fun setLastActiveShopForUid(uid: String, shopId: String) {
        context.lankaDataStore.edit { it[activeShopKeyForUid(uid)] = shopId.trim() }
    }
}

