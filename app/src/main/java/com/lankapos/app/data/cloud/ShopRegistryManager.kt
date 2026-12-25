package com.lankapos.app.data.cloud

import android.content.Context
import android.os.Build
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.lankapos.app.BuildConfig
import com.lankapos.app.data.local.AppPreferences
import com.lankapos.app.data.local.ShopEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object OwnerAdminConfig {
    const val OWNER_EMAIL = "hashanbuddika1219@gmail.com"
    const val ONLINE_TIMEOUT_MS = 180_000L // 3 minutes live presence window
    private val EMAIL_REGEX = Regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$")

    fun isSuperAdminEmail(email: String?): Boolean =
        !email.isNullOrBlank() && email.trim().equals(OWNER_EMAIL, ignoreCase = true)

    fun isValidEmailFormat(email: String): Boolean =
        email.length <= 160 && EMAIL_REGEX.matches(email)
}

data class RegisteredShopInfo(
    val uid: String,
    val email: String = "",
    val displayName: String = "",
    val shopId: String = "default_shop",
    val shopName: String = "",
    val businessType: String = "",
    val phone: String = "",
    val address: String = "",
    val isOnline: Boolean = false,
    val lastSeenAt: Long = 0L,
    val lastSyncAt: Long = 0L,
    val productCount: Int = 0,
    val salesCount: Int = 0,
    val todaySalesCents: Long = 0L,
    val customerCount: Int = 0,
    val appVersion: String = "",
    val deviceModel: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    // Admin-controlled fields (on /registered_shops/{uid})
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, PENDING
    val plan: String = "FREE", // FREE, TRIAL, MONTHLY, YEARLY, LIFETIME
    val expiresAt: Long? = null,
    val suspendedReason: String = "",
    val adminNotice: String = "",
    val cloudSyncAllowed: Boolean = true,
    val forceSignOutAt: Long = 0L,
    // Loaded strictly from admin-only /registered_shops_private/{uid} (never readable by shop owners!)
    val adminNote: String = ""
) {
    fun isCurrentlyOnline(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isOnline || lastSeenAt <= 0L) return false
        val delta = nowMs - lastSeenAt
        return delta in -60_000L..OwnerAdminConfig.ONLINE_TIMEOUT_MS
    }

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAt != null && expiresAt in 1 until nowMs
}

data class GlobalAppConfig(
    val requireApprovalForNewShops: Boolean = false,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "",
    val globalBanner: String = "",
    val ownerSupportPhone: String = "",
    val ownerSupportEmail: String = OwnerAdminConfig.OWNER_EMAIL,
    val minAppVersion: String = "",
    val updatedAt: Long = 0L
)

data class ShopAccessState(
    val status: String = "ACTIVE", // ACTIVE, SUSPENDED, PENDING
    val plan: String = "FREE",
    val expiresAt: Long? = null,
    val suspendedReason: String = "",
    val adminNotice: String = "",
    val cloudSyncAllowed: Boolean = true,
    val forceSignOutAt: Long = 0L,
    val syncedFromCloud: Boolean = false
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAt != null && expiresAt in 1 until nowMs
}

/**
 * Manages:
 * 1) Live shop registration, presence heartbeat (`isOnline`, `lastSeenAt`), and telemetry stats in `/registered_shops/{uid}`.
 * 2) Real-time access enforcement (Active / Suspended / Pending / Expired / Maintenance / Force Sign-Out).
 * 3) Super Admin Panel live stream & control actions exclusively for verified `hashanbuddika1219@gmail.com`.
 * 4) Truly private admin notes stored in Super-Admin-only `/registered_shops_private/{uid}`.
 */
class ShopRegistryManager(
    private val context: Context,
    private val prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _myAccess = MutableStateFlow(ShopAccessState())
    val myAccess: StateFlow<ShopAccessState> = _myAccess.asStateFlow()

    private val _globalConfig = MutableStateFlow(GlobalAppConfig())
    val globalConfig: StateFlow<GlobalAppConfig> = _globalConfig.asStateFlow()

    private val _rawShops = MutableStateFlow<List<RegisteredShopInfo>>(emptyList())
    private val _privateNotes = MutableStateFlow<Map<String, String>>(emptyMap())

    private val _allShops = MutableStateFlow<List<RegisteredShopInfo>>(emptyList())
    val allShops: StateFlow<List<RegisteredShopInfo>> = _allShops.asStateFlow()

    private val _adminLoading = MutableStateFlow(false)
    val adminLoading: StateFlow<Boolean> = _adminLoading.asStateFlow()

    private val _adminError = MutableStateFlow<String?>(null)
    val adminError: StateFlow<String?> = _adminError.asStateFlow()

    private var myShopListener: ListenerRegistration? = null
    private var configListener: ListenerRegistration? = null
    private var allShopsListener: ListenerRegistration? = null
    private var privateNotesListener: ListenerRegistration? = null
    private var watchedUid: String? = null
    private var onForceSignOutCallback: (() -> Unit)? = null

    private fun mergeShopsWithPrivateNotes() {
        val notes = _privateNotes.value
        _allShops.value = _rawShops.value.map { sh ->
            val note = notes[sh.uid].orEmpty()
            if (note != sh.adminNote) sh.copy(adminNote = note) else sh
        }
    }

    private fun deviceLabel(): String {
        val mfg = Build.MANUFACTURER.orEmpty().trim()
        val mdl = Build.MODEL.orEmpty().trim()
        val raw = if (mdl.startsWith(mfg, ignoreCase = true)) mdl else "$mfg $mdl".trim()
        return raw.ifBlank { "Android ${Build.VERSION.RELEASE}" }.take(120)
    }

    fun startWatchingUser(
        uid: String,
        email: String,
        onForceSignOut: () -> Unit
    ) {
        if (watchedUid == uid && myShopListener != null) return
        stopWatchingUser()
        watchedUid = uid
        onForceSignOutCallback = onForceSignOut

        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        val isSuper = OwnerAdminConfig.isSuperAdminEmail(email)

        myShopListener = fs.collection("registered_shops").document(uid)
            .addSnapshotListener { snap, _ ->
                if (snap != null && snap.exists()) {
                    val info = snap.toRegisteredShopInfo()
                    val state = ShopAccessState(
                        status = info.status,
                        plan = info.plan,
                        expiresAt = info.expiresAt,
                        suspendedReason = info.suspendedReason,
                        adminNotice = info.adminNotice,
                        cloudSyncAllowed = info.cloudSyncAllowed,
                        forceSignOutAt = info.forceSignOutAt,
                        syncedFromCloud = true
                    )
                    _myAccess.value = state
                    scope.launch {
                        prefs.saveCachedAccess(
                            uid = uid,
                            status = info.status,
                            suspendedReason = info.suspendedReason,
                            expiresAt = info.expiresAt,
                            cloudSyncAllowed = info.cloudSyncAllowed,
                            adminNotice = info.adminNotice
                        )
                        if (!isSuper && info.forceSignOutAt > 0L) {
                            val signedInAt = prefs.getLastSignInMs()
                            if (signedInAt in 1 until info.forceSignOutAt) {
                                onForceSignOutCallback?.invoke()
                            }
                        }
                    }
                }
            }

        configListener = fs.collection("app_config").document("global")
            .addSnapshotListener { snap, _ ->
                if (snap != null && snap.exists()) {
                    _globalConfig.value = snap.toGlobalAppConfig()
                }
            }
    }

    fun stopWatchingUser() {
        myShopListener?.remove(); myShopListener = null
        configListener?.remove(); configListener = null
        watchedUid = null
        onForceSignOutCallback = null
        _myAccess.value = ShopAccessState()
    }

    /** Registers the shop on first sign-in or pushes a lightweight live presence heartbeat. */
    suspend fun pushPresenceHeartbeat(
        uid: String,
        email: String,
        displayName: String,
        shop: ShopEntity,
        productCount: Int,
        salesCount: Int,
        todaySalesCents: Long,
        customerCount: Int,
        lastSyncAt: Long,
        isOnline: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        val authUser = FirebaseBootstrap.authOrNull(context)?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        runCatching {
            val now = System.currentTimeMillis()
            val docRef = fs.collection("registered_shops").document(uid)
            // Distinguish transient network/permission error from truly missing doc!
            val existingSnap = docRef.get().await()
            val authEmail = authUser.email.orEmpty().trim().take(160)
            val safeEmail = if (authEmail.isNotBlank()) authEmail else email.trim().take(160)
            val safeName = shop.name.trim().ifBlank { "My ZELVO Shop" }.take(160)
            val safeShopId = shop.id.trim().ifBlank { "default_shop" }.take(128)
            val isVerifiedSuper = OwnerAdminConfig.isSuperAdminEmail(safeEmail) && authUser.isEmailVerified

            if (!existingSnap.exists()) {
                val cfgSnap = runCatching { fs.collection("app_config").document("global").get().await() }.getOrNull()
                val requireApproval = cfgSnap?.getBoolean("requireApprovalForNewShops") == true
                val initialStatus = if (!isVerifiedSuper && requireApproval) "PENDING" else "ACTIVE"
                val initialPayload = mapOf(
                    "uid" to uid,
                    "email" to safeEmail,
                    "displayName" to displayName.trim().take(120),
                    "shopId" to safeShopId,
                    "shopName" to safeName,
                    "businessType" to shop.businessType.trim().take(100),
                    "phone" to shop.phone.trim().take(40),
                    "address" to shop.address.trim().take(400),
                    "isOnline" to isOnline,
                    "lastSeenAt" to now,
                    "lastSyncAt" to lastSyncAt.coerceIn(0L, 9_999_999_999_999L),
                    "productCount" to productCount.coerceIn(0, 10_000_000),
                    "salesCount" to salesCount.coerceIn(0, 10_000_000),
                    "todaySalesCents" to todaySalesCents.coerceIn(0L, 9_999_999_999_999L),
                    "customerCount" to customerCount.coerceIn(0, 10_000_000),
                    "appVersion" to BuildConfig.VERSION_NAME.take(40),
                    "deviceModel" to deviceLabel(),
                    "createdAt" to now,
                    "updatedAt" to now,
                    // Locked initial admin defaults enforced by firestore.rules (26 fields total; private note lives in /registered_shops_private/{uid})
                    "status" to initialStatus,
                    "plan" to "FREE",
                    "expiresAt" to null,
                    "suspendedReason" to "",
                    "adminNotice" to "",
                    "cloudSyncAllowed" to true,
                    "forceSignOutAt" to 0L
                )
                docRef.set(initialPayload).await()
            } else {
                val created = existingSnap.getLong("createdAt") ?: 0L
                val safeUpdated = maxOf(now, created)
                val telemetryUpdate = mapOf<String, Any>(
                    "email" to safeEmail,
                    "displayName" to displayName.trim().take(120),
                    "shopId" to safeShopId,
                    "shopName" to safeName,
                    "businessType" to shop.businessType.trim().take(100),
                    "phone" to shop.phone.trim().take(40),
                    "address" to shop.address.trim().take(400),
                    "isOnline" to isOnline,
                    "lastSeenAt" to now,
                    "lastSyncAt" to lastSyncAt.coerceIn(0L, 9_999_999_999_999L),
                    "productCount" to productCount.coerceIn(0, 10_000_000),
                    "salesCount" to salesCount.coerceIn(0, 10_000_000),
                    "todaySalesCents" to todaySalesCents.coerceIn(0L, 9_999_999_999_999L),
                    "customerCount" to customerCount.coerceIn(0, 10_000_000),
                    "appVersion" to BuildConfig.VERSION_NAME.take(40),
                    "deviceModel" to deviceLabel(),
                    "updatedAt" to safeUpdated
                )
                docRef.update(telemetryUpdate).await()
            }
            Unit
        }
    }

    /** Marks the shop offline without mutating updatedAt (avoids clock-skew failure on updatedAt >= createdAt). */
    suspend fun markOffline(uid: String) = withContext(Dispatchers.IO) {
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return@withContext
        runCatching {
            val now = System.currentTimeMillis()
            fs.collection("registered_shops").document(uid)
                .update(mapOf("isOnline" to false, "lastSeenAt" to now))
                .await()
        }
    }

    suspend fun refreshAccessNow(uid: String): Result<ShopAccessState> = withContext(Dispatchers.IO) {
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            val snap = fs.collection("registered_shops").document(uid).get().await()
            if (snap.exists()) {
                val info = snap.toRegisteredShopInfo()
                val st = ShopAccessState(
                    status = info.status,
                    plan = info.plan,
                    expiresAt = info.expiresAt,
                    suspendedReason = info.suspendedReason,
                    adminNotice = info.adminNotice,
                    cloudSyncAllowed = info.cloudSyncAllowed,
                    forceSignOutAt = info.forceSignOutAt,
                    syncedFromCloud = true
                )
                _myAccess.value = st
                prefs.saveCachedAccess(uid, info.status, info.suspendedReason, info.expiresAt, info.cloudSyncAllowed, info.adminNotice)
                st
            } else {
                _myAccess.value
            }
        }
    }

    // ==================== SUPER ADMIN ONLY (verified hashanbuddika1219@gmail.com) ====================

    private fun currentVerifiedSuperAdminUid(): String? {
        val user = FirebaseBootstrap.authOrNull(context)?.currentUser ?: return null
        return if (OwnerAdminConfig.isSuperAdminEmail(user.email) && user.isEmailVerified) user.uid else null
    }

    fun startWatchingAllShopsForAdmin() {
        val adminUid = currentVerifiedSuperAdminUid()
        if (adminUid == null) {
            _adminError.value = "Owner Google account (hashanbuddika1219@gmail.com) with verified email is required."
            return
        }
        if (allShopsListener != null) return
        val fs = FirebaseBootstrap.firestoreOrNull(context) ?: return
        _adminLoading.value = true
        _adminError.value = null

        allShopsListener = fs.collection("registered_shops")
            .orderBy("lastSeenAt", Query.Direction.DESCENDING)
            .limit(500)
            .addSnapshotListener { snap, err ->
                _adminLoading.value = false
                if (err != null) {
                    _adminError.value = err.localizedMessage ?: "Failed to load registered shops"
                    return@addSnapshotListener
                }
                if (snap != null) {
                    _adminError.value = null
                    _rawShops.value = snap.documents.map { it.toRegisteredShopInfo() }
                    mergeShopsWithPrivateNotes()
                }
            }

        privateNotesListener = fs.collection("registered_shops_private")
            .limit(500)
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    _privateNotes.value = snap.documents.associate { doc ->
                        doc.id to doc.getString("adminNote").orEmpty()
                    }
                    mergeShopsWithPrivateNotes()
                }
            }
    }

    fun stopWatchingAllShopsForAdmin() {
        allShopsListener?.remove(); allShopsListener = null
        privateNotesListener?.remove(); privateNotesListener = null
    }

    suspend fun adminQuickSetStatus(
        target: RegisteredShopInfo,
        newStatus: String,
        reason: String = ""
    ): Result<Unit> = adminUpdateShop(
        target = target,
        status = newStatus,
        plan = target.plan,
        expiresAt = target.expiresAt,
        suspendedReason = if (newStatus == "ACTIVE") "" else reason.ifBlank { target.suspendedReason },
        adminNote = target.adminNote,
        adminNotice = target.adminNotice,
        cloudSyncAllowed = target.cloudSyncAllowed,
        triggerForceSignOut = false
    )

    suspend fun adminUpdateShop(
        target: RegisteredShopInfo,
        status: String,
        plan: String,
        expiresAt: Long?,
        suspendedReason: String,
        adminNote: String,
        adminNotice: String,
        cloudSyncAllowed: Boolean,
        triggerForceSignOut: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val adminUid = currentVerifiedSuperAdminUid()
            ?: return@withContext Result.failure(SecurityException("Verified owner account required"))
        if (target.uid == adminUid && status != "ACTIVE") {
            return@withContext Result.failure(IllegalArgumentException("Cannot deactivate your own owner account"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            val now = System.currentTimeMillis()
            val safeUpdated = maxOf(now, target.createdAt)
            val safeStatus = if (status in listOf("ACTIVE", "SUSPENDED", "PENDING")) status else "ACTIVE"
            val safePlan = if (plan in listOf("FREE", "TRIAL", "MONTHLY", "YEARLY", "LIFETIME")) plan else "FREE"
            val updates = hashMapOf<String, Any?>(
                "status" to safeStatus,
                "plan" to safePlan,
                "expiresAt" to expiresAt,
                "suspendedReason" to suspendedReason.trim().take(400),
                "adminNotice" to adminNotice.trim().take(400),
                "cloudSyncAllowed" to cloudSyncAllowed,
                "forceSignOutAt" to if (triggerForceSignOut) now else target.forceSignOutAt,
                "updatedAt" to safeUpdated
            )
            fs.collection("registered_shops").document(target.uid).update(updates).await()

            // Store truly private admin note in Super-Admin-only collection
            val trimmedNote = adminNote.trim().take(500)
            if (trimmedNote.isNotEmpty() || target.adminNote.isNotEmpty()) {
                fs.collection("registered_shops_private").document(target.uid)
                    .set(mapOf("uid" to target.uid, "adminNote" to trimmedNote, "updatedAt" to now))
                    .await()
            }
        }
    }

    suspend fun adminDeleteShopRecord(target: RegisteredShopInfo): Result<Unit> = withContext(Dispatchers.IO) {
        val adminUid = currentVerifiedSuperAdminUid()
            ?: return@withContext Result.failure(SecurityException("Verified owner account required"))
        if (target.uid == adminUid) {
            return@withContext Result.failure(IllegalArgumentException("Cannot delete your own owner admin record"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            fs.collection("registered_shops").document(target.uid).delete().await()
            runCatching { fs.collection("registered_shops_private").document(target.uid).delete().await() }
            Unit
        }
    }

    suspend fun adminSaveGlobalConfig(config: GlobalAppConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (currentVerifiedSuperAdminUid() == null) {
            return@withContext Result.failure(SecurityException("Verified owner account required"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            val now = System.currentTimeMillis()
            val trimmedEmail = config.ownerSupportEmail.trim().take(160)
            val safeSupportEmail = when {
                trimmedEmail.isEmpty() -> ""
                OwnerAdminConfig.isValidEmailFormat(trimmedEmail) -> trimmedEmail
                else -> OwnerAdminConfig.OWNER_EMAIL
            }
            val payload = mapOf(
                "requireApprovalForNewShops" to config.requireApprovalForNewShops,
                "maintenanceMode" to config.maintenanceMode,
                "maintenanceMessage" to config.maintenanceMessage.trim().take(400),
                "globalBanner" to config.globalBanner.trim().take(400),
                "ownerSupportPhone" to config.ownerSupportPhone.trim().take(40),
                "ownerSupportEmail" to safeSupportEmail,
                "minAppVersion" to config.minAppVersion.trim().take(40),
                "updatedAt" to now
            )
            fs.collection("app_config").document("global").set(payload).await()
            _globalConfig.value = config.copy(ownerSupportEmail = safeSupportEmail, updatedAt = now)
        }
    }

    private fun DocumentSnapshot.toRegisteredShopInfo(): RegisteredShopInfo = RegisteredShopInfo(
        uid = getString("uid") ?: id,
        email = getString("email").orEmpty(),
        displayName = getString("displayName").orEmpty(),
        shopId = getString("shopId") ?: "default_shop",
        shopName = getString("shopName").orEmpty(),
        businessType = getString("businessType").orEmpty(),
        phone = getString("phone").orEmpty(),
        address = getString("address").orEmpty(),
        isOnline = getBoolean("isOnline") ?: false,
        lastSeenAt = getLong("lastSeenAt") ?: 0L,
        lastSyncAt = getLong("lastSyncAt") ?: 0L,
        productCount = (getLong("productCount") ?: 0L).toInt(),
        salesCount = (getLong("salesCount") ?: 0L).toInt(),
        todaySalesCents = getLong("todaySalesCents") ?: 0L,
        customerCount = (getLong("customerCount") ?: 0L).toInt(),
        appVersion = getString("appVersion").orEmpty(),
        deviceModel = getString("deviceModel").orEmpty(),
        createdAt = getLong("createdAt") ?: 0L,
        updatedAt = getLong("updatedAt") ?: 0L,
        status = getString("status") ?: "ACTIVE",
        plan = getString("plan") ?: "FREE",
        expiresAt = getLong("expiresAt"),
        suspendedReason = getString("suspendedReason").orEmpty(),
        adminNotice = getString("adminNotice").orEmpty(),
        cloudSyncAllowed = getBoolean("cloudSyncAllowed") ?: true,
        forceSignOutAt = getLong("forceSignOutAt") ?: 0L
    )

    private fun DocumentSnapshot.toGlobalAppConfig(): GlobalAppConfig = GlobalAppConfig(
        requireApprovalForNewShops = getBoolean("requireApprovalForNewShops") ?: false,
        maintenanceMode = getBoolean("maintenanceMode") ?: false,
        maintenanceMessage = getString("maintenanceMessage").orEmpty(),
        globalBanner = getString("globalBanner").orEmpty(),
        ownerSupportPhone = getString("ownerSupportPhone").orEmpty(),
        ownerSupportEmail = getString("ownerSupportEmail")?.ifBlank { OwnerAdminConfig.OWNER_EMAIL } ?: OwnerAdminConfig.OWNER_EMAIL,
        minAppVersion = getString("minAppVersion").orEmpty(),
        updatedAt = getLong("updatedAt") ?: 0L
    )
}
