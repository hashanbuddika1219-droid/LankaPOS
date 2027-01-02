package com.lankapos.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ErpDao {
    // Settings
    @Query("SELECT * FROM erp_settings WHERE shopId = :shopId LIMIT 1")
    fun observeSettings(shopId: String): Flow<ErpSettingsEntity?>

    @Query("SELECT * FROM erp_settings WHERE shopId = :shopId LIMIT 1")
    suspend fun getSettings(shopId: String): ErpSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: ErpSettingsEntity)

    // Dynamic Menus
    @Query("SELECT * FROM erp_menus WHERE shopId = :shopId ORDER BY displayOrder ASC, createdAt ASC")
    fun observeMenus(shopId: String): Flow<List<ErpMenuEntity>>

    @Query("SELECT * FROM erp_menus WHERE shopId = :shopId ORDER BY displayOrder ASC, createdAt ASC")
    suspend fun getMenus(shopId: String): List<ErpMenuEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMenu(menu: ErpMenuEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMenus(menus: List<ErpMenuEntity>)

    @Query("DELETE FROM erp_menus WHERE shopId = :shopId AND id = :menuId")
    suspend fun deleteMenuById(shopId: String, menuId: String)

    @Query("DELETE FROM erp_menus WHERE shopId = :shopId AND isSample = 1")
    suspend fun deleteAllSampleMenus(shopId: String): Int

    // Dynamic Modules
    @Query("SELECT * FROM erp_modules WHERE shopId = :shopId")
    fun observeModules(shopId: String): Flow<List<ErpModuleEntity>>

    @Query("SELECT * FROM erp_modules WHERE shopId = :shopId")
    suspend fun getModules(shopId: String): List<ErpModuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModule(module: ErpModuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModules(modules: List<ErpModuleEntity>)

    // Append-Only Audit Logs (no update or delete queries exposed for operational audit trail)
    @Query("SELECT * FROM erp_audit_logs WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 150")
    fun observeAuditLogs(shopId: String): Flow<List<ErpAuditLogEntity>>

    @Query("SELECT * FROM erp_audit_logs WHERE shopId = :shopId ORDER BY createdAt DESC LIMIT 150")
    suspend fun getAuditLogs(shopId: String): List<ErpAuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAuditLog(log: ErpAuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAuditLogs(logs: List<ErpAuditLogEntity>)
}
