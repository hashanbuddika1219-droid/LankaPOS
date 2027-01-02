package com.lankapos.app.data

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Query
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Offline-first + Cloud Firestore synchronized repository for BILLQIVA's Universal Manufacturing ERP.
 * Strictly tenant-isolated by `shopId` locally and `/users/{uid}/shops/{shopId}/erp*` in Firestore.
 */
class ErpRepository(
    private val context: Context,
    private val db: LankaPosDatabase
) {
    private val dao: ErpDao = db.erpDao()

    fun observeSettings(shopId: String): Flow<ErpSettingsEntity?> = dao.observeSettings(shopId)
    fun observeMenus(shopId: String): Flow<List<ErpMenuEntity>> = dao.observeMenus(shopId)
    fun observeModules(shopId: String): Flow<List<ErpModuleEntity>> = dao.observeModules(shopId)
    fun observeAuditLogs(shopId: String): Flow<List<ErpAuditLogEntity>> = dao.observeAuditLogs(shopId)

    private fun currentUid(): String = runCatching { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }.getOrDefault("")

    private fun remoteShopId(localShopId: String): String =
        Regex("^u_[A-Za-z0-9]{1,10}_(.+)$").find(localShopId)?.groupValues?.getOrNull(1) ?: localShopId

    suspend fun ensureInitialized(shop: ShopEntity, actorName: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val existing = dao.getSettings(shop.id)
        if (existing == null) {
            val settings = ErpSettingsEntity(
                shopId = shop.id,
                currency = shop.currency.ifBlank { "LKR" }.take(10),
                timeZone = shop.timeZone.ifBlank { "Asia/Colombo" }.take(64),
                sampleInitialized = true,
                updatedAt = now
            )
            dao.upsertSettings(settings)
            val mods = ErpModuleCatalog.ALL_MODULES.map { m ->
                ErpModuleEntity(
                    shopId = shop.id,
                    moduleKey = m.key,
                    displayName = m.defaultName,
                    isEnabled = true,
                    configJson = "{}",
                    updatedAt = now
                )
            }
            dao.upsertModules(mods)
            val sampleMenu = ErpMenuEntity(
                id = "sample_erp_overview",
                shopId = shop.id,
                name = "Sample Overview",
                icon = "layout-dashboard",
                description = "Optional demonstration menu (SAMPLE / DEMO). Edit or delete anytime without affecting business records.",
                displayOrder = 1,
                parentMenuId = "",
                moduleKey = "dashboard",
                isActive = true,
                isArchived = false,
                isSample = true,
                createdAt = now,
                updatedAt = now
            )
            dao.upsertMenu(sampleMenu)
            logAudit(
                shopId = shop.id,
                actorName = actorName,
                action = "ERP_INIT",
                entityType = "erpSettings",
                entityId = "default",
                summary = "Initialized clean Manufacturing ERP tenant with 19 configurable modules and 1 removable sample menu."
            )
            pushSettingsToCloud(settings)
            mods.forEach { pushModuleToCloud(it) }
            pushMenuToCloud(sampleMenu)
        }
        pullFromCloud(shop.id)
    }

    suspend fun pullFromCloud(localShopId: String) = withContext(Dispatchers.IO) {
        val uid = currentUid()
        if (uid.isBlank()) return@withContext
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return@withContext
        val rShopId = remoteShopId(localShopId)
        val shopRef = fs.collection("users").document(uid).collection("shops").document(rShopId)

        runCatching {
            val sDoc = shopRef.collection("erpSettings").document("default").get().await()
            if (sDoc.exists()) {
                val remoteUpdated = sDoc.getLong("updatedAt") ?: 0L
                val local = dao.getSettings(localShopId)
                if (local == null || remoteUpdated > local.updatedAt) {
                    @Suppress("UNCHECKED_CAST")
                    fun listCsv(key: String, fallback: String): String =
                        (sDoc.get(key) as? List<*>)?.mapNotNull { it?.toString() }?.joinToString(",") ?: fallback
                    dao.upsertSettings(
                        ErpSettingsEntity(
                            shopId = localShopId,
                            companyLogoUrl = sDoc.getString("companyLogoUrl").orEmpty(),
                            registrationDetails = sDoc.getString("registrationDetails").orEmpty(),
                            currency = sDoc.getString("currency") ?: "LKR",
                            timeZone = sDoc.getString("timeZone") ?: "Asia/Colombo",
                            dateFormat = sDoc.getString("dateFormat") ?: "YYYY-MM-DD",
                            language = sDoc.getString("language") ?: "en",
                            measurementUnitsCsv = listCsv("measurementUnits", "pcs,kg,g,L,ml,m,box,roll,set,ton"),
                            allowNegativeStock = sDoc.getBoolean("allowNegativeStock") ?: false,
                            orderTypesCsv = listCsv("orderTypes", "Customer Order,Internal Order"),
                            orderStatusesCsv = listCsv("orderStatuses", "Draft,Planned,In Progress,Completed,Closed"),
                            productionStagesCsv = listCsv("productionStages", ""),
                            inventoryTypesCsv = listCsv("inventoryTypes", "Raw Material,Semi-Finished Product,Finished Product,Consumable,Packaging Material"),
                            dashboardWidgetsCsv = listCsv("dashboardWidgets", "active_menus,enabled_modules,inventory_overview,job_orders,material_requests,recent_audit"),
                            sampleInitialized = sDoc.getBoolean("sampleInitialized") ?: false,
                            updatedAt = remoteUpdated
                        )
                    )
                }
            }

            val menuSnaps = shopRef.collection("erpMenus").get().await()
            if (!menuSnaps.isEmpty) {
                val localById = dao.getMenus(localShopId).associateBy { it.id }
                val toUpsert = mutableListOf<ErpMenuEntity>()
                for (doc in menuSnaps.documents) {
                    val id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                    val rUpdated = doc.getLong("updatedAt") ?: 0L
                    val existing = localById[id]
                    if (existing == null || rUpdated > existing.updatedAt) {
                        val roles = (doc.get("allowedRoleIds") as? List<*>)?.mapNotNull { it?.toString() }?.joinToString(",")
                            ?: ErpModuleCatalog.DEFAULT_ROLES.joinToString(",") { it.first }
                        toUpsert.add(
                            ErpMenuEntity(
                                id = id,
                                shopId = localShopId,
                                name = doc.getString("name").orEmpty().ifBlank { "Menu" },
                                icon = doc.getString("icon").orEmpty().ifBlank { "folder" },
                                description = doc.getString("description").orEmpty(),
                                displayOrder = (doc.getLong("displayOrder") ?: 1L).toInt(),
                                parentMenuId = doc.getString("parentMenuId").orEmpty(),
                                moduleKey = doc.getString("moduleKey").orEmpty().ifBlank { "dashboard" },
                                allowedRoleIdsCsv = roles,
                                isActive = doc.getBoolean("isActive") ?: true,
                                isArchived = doc.getBoolean("isArchived") ?: false,
                                isSample = doc.getBoolean("isSample") ?: false,
                                createdAt = doc.getLong("createdAt") ?: rUpdated,
                                updatedAt = rUpdated
                            )
                        )
                    }
                }
                if (toUpsert.isNotEmpty()) dao.upsertMenus(toUpsert)
            }

            val modSnaps = shopRef.collection("erpModules").get().await()
            if (!modSnaps.isEmpty) {
                val localByKey = dao.getModules(localShopId).associateBy { it.moduleKey }
                val toUpsert = mutableListOf<ErpModuleEntity>()
                for (doc in modSnaps.documents) {
                    val key = doc.getString("moduleKey")?.takeIf { it.isNotBlank() } ?: doc.id
                    val rUpdated = doc.getLong("updatedAt") ?: 0L
                    val existing = localByKey[key]
                    if (existing == null || rUpdated > existing.updatedAt) {
                        toUpsert.add(
                            ErpModuleEntity(
                                shopId = localShopId,
                                moduleKey = key,
                                displayName = doc.getString("displayName") ?: ErpModuleCatalog.metaFor(key).defaultName,
                                isEnabled = doc.getBoolean("isEnabled") ?: true,
                                configJson = doc.getString("configJson") ?: "{}",
                                updatedAt = rUpdated
                            )
                        )
                    }
                }
                if (toUpsert.isNotEmpty()) dao.upsertModules(toUpsert)
            }

            val logSnaps = shopRef.collection("erpAuditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .get()
                .await()
            if (!logSnaps.isEmpty) {
                val logs = logSnaps.documents.map { doc ->
                    ErpAuditLogEntity(
                        id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id,
                        shopId = localShopId,
                        actorUid = doc.getString("actorUid").orEmpty(),
                        actorName = doc.getString("actorName").orEmpty(),
                        actorRole = doc.getString("actorRole").orEmpty(),
                        action = doc.getString("action").orEmpty(),
                        entityType = doc.getString("entityType").orEmpty(),
                        entityId = doc.getString("entityId").orEmpty(),
                        summary = doc.getString("summary").orEmpty(),
                        createdAt = doc.getLong("createdAt") ?: 0L
                    )
                }
                dao.insertAuditLogs(logs)
            }
        }
    }

    suspend fun saveMenu(
        shopId: String,
        existing: ErpMenuEntity?,
        name: String,
        icon: String,
        description: String,
        displayOrder: Int,
        parentMenuId: String,
        moduleKey: String,
        allowedRoleIds: List<String>,
        isActive: Boolean,
        actorName: String
    ): ErpMenuEntity = withContext(Dispatchers.IO) {
        val cleanName = name.trim().take(100)
        require(cleanName.isNotEmpty()) { "Menu name is required" }
        val safeParent = if (existing != null && parentMenuId == existing.id) "" else parentMenuId.trim().take(128)
        val now = System.currentTimeMillis()
        val entity = ErpMenuEntity(
            id = existing?.id ?: "menu_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            name = cleanName,
            icon = icon.ifBlank { "folder" }.take(64),
            description = description.trim().take(300),
            displayOrder = displayOrder.coerceIn(1, 100000),
            parentMenuId = safeParent,
            moduleKey = moduleKey.ifBlank { "dashboard" }.take(64),
            allowedRoleIdsCsv = allowedRoleIds.take(50).joinToString(","),
            isActive = isActive,
            isArchived = existing?.isArchived ?: false,
            isSample = existing?.isSample ?: false,
            createdAt = existing?.createdAt ?: now,
            updatedAt = maxOf(now, existing?.createdAt ?: now)
        )
        dao.upsertMenu(entity)
        pushMenuToCloud(entity)
        logAudit(
            shopId = shopId,
            actorName = actorName,
            action = if (existing == null) "MENU_CREATE" else "MENU_UPDATE",
            entityType = "erpMenus",
            entityId = entity.id,
            summary = "${if (existing == null) "Created" else "Updated"} menu \"$cleanName\" linked to ${ErpModuleCatalog.metaFor(entity.moduleKey).defaultName}."
        )
        entity
    }

    suspend fun reorderMenus(shopId: String, ordered: List<ErpMenuEntity>, actorName: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val updated = ordered.mapIndexed { idx, m ->
            m.copy(displayOrder = idx + 1, updatedAt = maxOf(now, m.createdAt))
        }
        dao.upsertMenus(updated)
        updated.forEach { pushMenuToCloud(it) }
        logAudit(shopId, actorName, "MENU_REORDER", "erpMenus", "order", "Reordered ${updated.size} navigation menus.")
    }

    suspend fun toggleMenuActive(menu: ErpMenuEntity, actorName: String) = withContext(Dispatchers.IO) {
        val updated = menu.copy(isActive = !menu.isActive, updatedAt = maxOf(System.currentTimeMillis(), menu.createdAt))
        dao.upsertMenu(updated)
        pushMenuToCloud(updated)
        logAudit(
            menu.shopId,
            actorName,
            "MENU_UPDATE",
            "erpMenus",
            menu.id,
            "${if (updated.isActive) "Enabled" else "Disabled"} menu \"${menu.name}\"."
        )
    }

    suspend fun archiveMenu(menu: ErpMenuEntity, actorName: String) = withContext(Dispatchers.IO) {
        val updated = menu.copy(isActive = false, isArchived = true, updatedAt = maxOf(System.currentTimeMillis(), menu.createdAt))
        dao.upsertMenu(updated)
        pushMenuToCloud(updated)
        logAudit(
            menu.shopId,
            actorName,
            "MENU_ARCHIVE",
            "erpMenus",
            menu.id,
            "Archived menu \"${menu.name}\" (underlying business data preserved; menu can be restored)."
        )
    }

    suspend fun restoreMenu(menu: ErpMenuEntity, actorName: String) = withContext(Dispatchers.IO) {
        val updated = menu.copy(isActive = true, isArchived = false, updatedAt = maxOf(System.currentTimeMillis(), menu.createdAt))
        dao.upsertMenu(updated)
        pushMenuToCloud(updated)
        logAudit(menu.shopId, actorName, "MENU_RESTORE", "erpMenus", menu.id, "Restored menu \"${menu.name}\" to active navigation.")
    }

    suspend fun permanentlyDeleteMenu(menu: ErpMenuEntity, actorName: String) = withContext(Dispatchers.IO) {
        dao.deleteMenuById(menu.shopId, menu.id)
        deleteMenuFromCloud(menu.shopId, menu.id)
        logAudit(
            menu.shopId,
            actorName,
            "MENU_DELETE",
            "erpMenus",
            menu.id,
            "Permanently deleted menu \"${menu.name}\" (zero underlying business data deleted)."
        )
    }

    suspend fun clearAllSampleMenus(shopId: String, actorName: String): Int = withContext(Dispatchers.IO) {
        val sampleMenus = dao.getMenus(shopId).filter { it.isSample }
        val removed = dao.deleteAllSampleMenus(shopId)
        sampleMenus.forEach { deleteMenuFromCloud(shopId, it.id) }
        val existingSettings = dao.getSettings(shopId)
        if (existingSettings != null) {
            val next = existingSettings.copy(sampleInitialized = false, updatedAt = System.currentTimeMillis())
            dao.upsertSettings(next)
            pushSettingsToCloud(next)
        }
        logAudit(
            shopId,
            actorName,
            "SAMPLE_CLEAR",
            "erpMenus",
            "sample",
            "Removed $removed SAMPLE / DEMO menu item(s). Clean empty workspace active."
        )
        removed
    }

    suspend fun addOptionalSampleMenu(shopId: String, actorName: String) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val sample = ErpMenuEntity(
            id = "sample_erp_overview",
            shopId = shopId,
            name = "Sample Overview",
            icon = "layout-dashboard",
            description = "Optional demonstration menu (SAMPLE / DEMO). Edit or delete anytime without affecting business records.",
            displayOrder = 1,
            parentMenuId = "",
            moduleKey = "dashboard",
            isActive = true,
            isArchived = false,
            isSample = true,
            createdAt = now,
            updatedAt = now
        )
        dao.upsertMenu(sample)
        pushMenuToCloud(sample)
        logAudit(shopId, actorName, "SAMPLE_RESTORE", "erpMenus", sample.id, "Added optional removable SAMPLE / DEMO menu.")
    }

    suspend fun toggleModule(shopId: String, moduleKey: String, enabled: Boolean, actorName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val meta = ErpModuleCatalog.metaFor(moduleKey)
            if (meta.protectedCore && !enabled) {
                return@withContext Result.failure(IllegalStateException("Core Settings module is protected and cannot be disabled."))
            }
            val entity = ErpModuleEntity(
                shopId = shopId,
                moduleKey = moduleKey,
                displayName = meta.defaultName,
                isEnabled = enabled,
                configJson = "{}",
                updatedAt = System.currentTimeMillis()
            )
            dao.upsertModule(entity)
            pushModuleToCloud(entity)
            logAudit(
                shopId,
                actorName,
                if (enabled) "MODULE_ENABLE" else "MODULE_DISABLE",
                "erpModules",
                moduleKey,
                "${if (enabled) "Enabled" else "Disabled"} module \"${meta.defaultName}\" (existing data preserved)."
            )
            Result.success(Unit)
        }

    private suspend fun logAudit(
        shopId: String,
        actorName: String,
        action: String,
        entityType: String,
        entityId: String,
        summary: String
    ) {
        val uid = currentUid()
        val log = ErpAuditLogEntity(
            id = "erplog_${UUID.randomUUID().toString().replace("-", "").take(16)}",
            shopId = shopId,
            actorUid = uid,
            actorName = actorName.ifBlank { "Company Admin" }.take(120),
            actorRole = "Company Owner",
            action = action.take(64),
            entityType = entityType.take(64),
            entityId = entityId.take(128),
            summary = summary.take(500),
            createdAt = System.currentTimeMillis()
        )
        dao.insertAuditLog(log)
        pushAuditLogToCloud(log)
    }

    private suspend fun pushSettingsToCloud(s: ErpSettingsEntity) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val rShopId = remoteShopId(s.shopId)
        val map = mapOf(
            "id" to "default",
            "shopId" to rShopId,
            "ownerUid" to uid,
            "companyLogoUrl" to s.companyLogoUrl,
            "registrationDetails" to s.registrationDetails,
            "currency" to s.currency,
            "timeZone" to s.timeZone,
            "dateFormat" to s.dateFormat,
            "language" to s.language,
            "measurementUnits" to s.measurementUnitsCsv.split(",").filter { it.isNotBlank() },
            "allowNegativeStock" to s.allowNegativeStock,
            "orderTypes" to s.orderTypesCsv.split(",").filter { it.isNotBlank() },
            "orderStatuses" to s.orderStatusesCsv.split(",").filter { it.isNotBlank() },
            "productionStages" to s.productionStagesCsv.split(",").filter { it.isNotBlank() },
            "inventoryTypes" to s.inventoryTypesCsv.split(",").filter { it.isNotBlank() },
            "dashboardWidgets" to s.dashboardWidgetsCsv.split(",").filter { it.isNotBlank() },
            "sampleInitialized" to s.sampleInitialized,
            "updatedAt" to s.updatedAt
        )
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpSettings").document("default").set(map).await()
        }
    }

    private suspend fun pushMenuToCloud(m: ErpMenuEntity) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val rShopId = remoteShopId(m.shopId)
        val map = mapOf(
            "id" to m.id,
            "shopId" to rShopId,
            "ownerUid" to uid,
            "name" to m.name,
            "icon" to m.icon,
            "description" to m.description,
            "displayOrder" to m.displayOrder,
            "parentMenuId" to m.parentMenuId,
            "moduleKey" to m.moduleKey,
            "allowedRoleIds" to m.allowedRoleIdsCsv.split(",").filter { it.isNotBlank() },
            "isActive" to m.isActive,
            "isArchived" to m.isArchived,
            "isSample" to m.isSample,
            "createdAt" to m.createdAt,
            "updatedAt" to m.updatedAt
        )
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpMenus").document(m.id).set(map).await()
        }
    }

    private suspend fun deleteMenuFromCloud(localShopId: String, menuId: String) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val rShopId = remoteShopId(localShopId)
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpMenus").document(menuId).delete().await()
        }
    }

    private suspend fun pushModuleToCloud(m: ErpModuleEntity) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val rShopId = remoteShopId(m.shopId)
        val map = mapOf(
            "id" to m.moduleKey,
            "shopId" to rShopId,
            "ownerUid" to uid,
            "moduleKey" to m.moduleKey,
            "displayName" to m.displayName,
            "isEnabled" to m.isEnabled,
            "configJson" to m.configJson,
            "updatedAt" to m.updatedAt
        )
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpModules").document(m.moduleKey).set(map).await()
        }
    }

    private suspend fun pushAuditLogToCloud(l: ErpAuditLogEntity) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val rShopId = remoteShopId(l.shopId)
        val map = mapOf(
            "id" to l.id,
            "shopId" to rShopId,
            "ownerUid" to uid,
            "actorUid" to uid,
            "actorName" to l.actorName,
            "actorRole" to l.actorRole,
            "action" to l.action,
            "entityType" to l.entityType,
            "entityId" to l.entityId,
            "summary" to l.summary,
            "createdAt" to l.createdAt
        )
        runCatching {
            fs.collection("users").document(uid).collection("shops").document(rShopId)
                .collection("erpAuditLogs").document(l.id).set(map).await()
        }
    }
}
