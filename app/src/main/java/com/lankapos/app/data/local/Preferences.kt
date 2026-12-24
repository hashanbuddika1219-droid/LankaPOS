package com.lankapos.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lankapos.app.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.lankaDataStore by preferencesDataStore(name = "lankapos_prefs")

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
    val lastSyncMsFlow: Flow<Long> = context.lankaDataStore.data.map { it[Keys.LAST_SYNC_MS] ?: 0L }
    val authSkippedOfflineFlow: Flow<Boolean> = context.lankaDataStore.data.map { it[Keys.AUTH_SKIPPED_OFFLINE] ?: false }

    suspend fun setLanguage(lang: AppLanguage) {
        context.lankaDataStore.edit { it[Keys.LANG] = lang.code }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.lankaDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setActiveShopId(shopId: String) {
        context.lankaDataStore.edit { it[Keys.ACTIVE_SHOP_ID] = shopId }
    }

    suspend fun setPosGridMode(grid: Boolean) {
        context.lankaDataStore.edit { it[Keys.POS_GRID_MODE] = grid }
    }

    suspend fun setLockEnabled(enabled: Boolean) {
        context.lankaDataStore.edit { it[Keys.LOCK_ENABLED] = enabled }
    }

    suspend fun setOwnerPin(hash: String, salt: String) {
        context.lankaDataStore.edit {
            it[Keys.OWNER_PIN_HASH] = hash
            it[Keys.OWNER_PIN_SALT] = salt
            it[Keys.LOCK_ENABLED] = true
        }
    }

    suspend fun setLastSyncMs(ms: Long) {
        context.lankaDataStore.edit { it[Keys.LAST_SYNC_MS] = ms }
    }

    suspend fun setAuthSkippedOffline(skipped: Boolean) {
        context.lankaDataStore.edit { it[Keys.AUTH_SKIPPED_OFFLINE] = skipped }
    }
}
