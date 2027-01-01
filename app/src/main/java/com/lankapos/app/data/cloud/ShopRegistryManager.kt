package com.lankapos.app.data.cloud

import android.content.Context
import android.os.Build
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.lankapos.app.BuildConfig
import com.lankapos.app.core.SalesRepUtils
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
    // Sales Rep referral attribution (immutable to shop owners once set)
    val repCode: String = "",
    val repName: String = "",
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

data class SalesRepInfo(
    val email: String, // lowercased Google/Auth email (document ID in /sales_reps)
    val repCode: String, // unique 4-digit numeric code (0000..9999)
    val name: String,
    val phone: String = "",
    val area: String = "",
    val commissionPerShopCents: Long = 0L,
    val active: Boolean = true,
    val notes: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class RepCodeLookupResult(
    val code: String,
    val repName: String,
    val active: Boolean
)

data class HeartbeatOutcome(
    val linkedRepMessage: String? = null,
    val repWarningMessage: String? = null
)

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
    val createdAt: Long = 0L,
    val suspendedReason: String = "",
    val adminNotice: String = "",
    val cloudSyncAllowed: Boolean = true,
    val forceSignOutAt: Long = 0L,
    val repCode: String = "",
    val repName: String = "",
    val syncedFromCloud: Boolean = false
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAt != null && expiresAt in 1 until nowMs
}

/**
 * Manages:
 * 1) Live shop registration, presence heartbeat (`isOnline`, `lastSeenAt`), and telemetry stats in `/registered_shops/{uid}`.
 * 2) Real-time access enforcement (Active / Suspended / Pending / Expired / Maintenance / Force Sign-Out).
 * 3) Sales Rep Partner detection (`/sales_reps/{email}`), 4-digit referral code verification (`/rep_codes/{code}`),
 *    and live referred-shops feed for active Sales Reps.
 * 4) Super Admin Panel live stream & control actions (Shops, Sales Reps, Global Controls) exclusively for verified `hashanbuddika1219@gmail.com`.
 * 5) Truly private admin notes stored in Super-Admin-only `/registered_shops_private/{uid}`.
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

    private val _myRepProfile = MutableStateFlow<SalesRepInfo?>(null)
    val myRepProfile: StateFlow<SalesRepInfo?> = _myRepProfile.asStateFlow()

    private val _myReferredShops = MutableStateFlow<List<RegisteredShopInfo>>(emptyList())
    val myReferredShops: StateFlow<List<RegisteredShopInfo>> = _myReferredShops.asStateFlow()

    private val _repPortalLoading = MutableStateFlow(false)
    val repPortalLoading: StateFlow<Boolean> = _repPortalLoading.asStateFlow()

    private val _repPortalError = MutableStateFlow<String?>(null)
    val repPortalError: StateFlow<String?> = _repPortalError.asStateFlow()

    private val _rawShops = MutableStateFlow<List<RegisteredShopInfo>>(emptyList())
    private val _privateNotes = MutableStateFlow<Map<String, String>>(emptyMap())

    private val _allShops = MutableStateFlow<List<RegisteredShopInfo>>(emptyList())
    val allShops: StateFlow<List<RegisteredShopInfo>> = _allShops.asStateFlow()

    private val _allReps = MutableStateFlow<List<SalesRepInfo>>(emptyList())
    val allReps: StateFlow<List<SalesRepInfo>> = _allReps.asStateFlow()

    private val _adminLoading = MutableStateFlow(false)
    val adminLoading: StateFlow<Boolean> = _adminLoading.asStateFlow()

    private val _adminError = MutableStateFlow<String?>(null)
    val adminError: StateFlow<String?> = _adminError.asStateFlow()

    private var myShopListener: ListenerRegistration? = null
    private var configListener: ListenerRegistration? = null
    private var myRepListener: ListenerRegistration? = null
    private var myReferredShopsListener: ListenerRegistration? = null
    private var watchedRepCode: String? = null
    private var allShopsListener: ListenerRegistration? = null
    private var allRepsListener: ListenerRegistration? = null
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
        val authUser = FirebaseBootstrap.authOrNull(context)?.currentUser
        val isSuper = OwnerAdminConfig.isSuperAdminEmail(email)

        myShopListener = fs.collection("registered_shops").document(uid)
            .addSnapshotListener { snap, _ ->
                if (snap != null && snap.exists()) {
                    val info = snap.toRegisteredShopInfo()
                    val state = ShopAccessState(
                        status = info.status,
                        plan = info.plan,
                        expiresAt = info.expiresAt,
                        createdAt = info.createdAt,
                        suspendedReason = info.suspendedReason,
                        adminNotice = info.adminNotice,
                        cloudSyncAllowed = info.cloudSyncAllowed,
                        forceSignOutAt = info.forceSignOutAt,
                        repCode = info.repCode,
                        repName = info.repName,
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
                            adminNotice = info.adminNotice,
                            createdAt = info.createdAt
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

        // Automatically detect if this verified signed-in account is a registered BILLQIVA Sales Rep
        val cleanEmail = (authUser?.email ?: email).trim().lowercase()
        if (authUser?.isEmailVerified == true && OwnerAdminConfig.isValidEmailFormat(cleanEmail)) {
            myRepListener = fs.collection("sales_reps").document(cleanEmail)
                .addSnapshotListener { snap, _ ->
                    if (snap != null && snap.exists()) {
                        val rep = snap.toSalesRepInfo()
                        _myRepProfile.value = rep
                        if (rep.active && SalesRepUtils.isValid4DigitCode(rep.repCode)) {
                            startWatchingMyReferredShops(fs, rep.repCode)
                        } else {
                            stopWatchingMyReferredShops()
                        }
                    } else {
                        _myRepProfile.value = null
                        stopWatchingMyReferredShops()
                    }
                }
        }
    }

    private fun startWatchingMyReferredShops(
        fs: com.google.firebase.firestore.FirebaseFirestore,
        repCode: String
    ) {
        if (watchedRepCode == repCode && myReferredShopsListener != null) return
        stopWatchingMyReferredShops()
        watchedRepCode = repCode
        _repPortalLoading.value = true
        _repPortalError.value = null

        // Single-field equality filter (matches Firestore rule statically; sorted locally by createdAt DESC -> zero composite index required!)
        myReferredShopsListener = fs.collection("registered_shops")
            .whereEqualTo("repCode", repCode)
            .limit(300)
            .addSnapshotListener { snap, err ->
                _repPortalLoading.value = false
                if (err != null) {
                    _repPortalError.value = err.localizedMessage ?: "Failed to load referred shops"
                    return@addSnapshotListener
                }
                if (snap != null) {
                    _repPortalError.value = null
                    _myReferredShops.value = snap.documents
                        .map { it.toRegisteredShopInfo() }
                        .sortedByDescending { it.createdAt }
                }
            }
    }

    private fun stopWatchingMyReferredShops() {
        myReferredShopsListener?.remove(); myReferredShopsListener = null
        watchedRepCode = null
        _myReferredShops.value = emptyList()
        _repPortalLoading.value = false
        _repPortalError.value = null
    }

    fun stopWatchingUser() {
        myShopListener?.remove(); myShopListener = null
        configListener?.remove(); configListener = null
        myRepListener?.remove(); myRepListener = null
        stopWatchingMyReferredShops()
        watchedUid = null
        onForceSignOutCallback = null
        _myAccess.value = ShopAccessState()
        _myRepProfile.value = null
    }

    /**
     * Verifies a 4-digit Sales Rep code against `/rep_codes/{code}` while authenticated,
     * rejecting missing, inactive, or self-referral codes.
     */
    private suspend fun verifyRepCodeForBinding(
        fs: com.google.firebase.firestore.FirebaseFirestore,
        code: String,
        authEmailLower: String,
        isEmailVerified: Boolean
    ): Result<RepCodeLookupResult> {
        val clean = SalesRepUtils.normalizeValidCode(code)
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a valid 4-digit Rep code (e.g. 4821)"))
        }
        val codeSnap = runCatching { fs.collection("rep_codes").document(clean).get().await() }
            .getOrElse { return Result.failure(IllegalStateException("Could not verify Rep code $clean — check internet")) }
        if (!codeSnap.exists()) {
            return Result.failure(IllegalArgumentException("Rep code #$clean not found"))
        }
        val active = codeSnap.getBoolean("active") == true
        val repName = codeSnap.getString("repName").orEmpty().trim().take(120)
        if (!active || repName.isBlank()) {
            return Result.failure(IllegalArgumentException("Rep code #$clean is currently inactive"))
        }
        // Prevent self-referral if the signed-in user is themselves the Rep owning this code
        val localOwnCode = _myRepProfile.value?.repCode
        if (localOwnCode == clean) {
            return Result.failure(IllegalArgumentException("You cannot use your own Rep code (#$clean) for your own shop"))
        }
        if (isEmailVerified && OwnerAdminConfig.isValidEmailFormat(authEmailLower)) {
            val ownRepSnap = runCatching { fs.collection("sales_reps").document(authEmailLower).get().await() }.getOrNull()
            if (ownRepSnap != null && ownRepSnap.exists() && ownRepSnap.getString("repCode") == clean) {
                return Result.failure(IllegalArgumentException("You cannot use your own Rep code (#$clean) for your own shop"))
            }
        }
        return Result.success(RepCodeLookupResult(code = clean, repName = repName, active = true))
    }

    /** Authenticated lookup for 4-digit Rep code preview in Cloud Sync screen. */
    suspend fun lookupRepCode(rawCode: String): Result<RepCodeLookupResult?> = withContext(Dispatchers.IO) {
        val clean = SalesRepUtils.normalizeValidCode(rawCode)
        if (clean.isEmpty()) return@withContext Result.success(null)
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        if (FirebaseBootstrap.authOrNull(context)?.currentUser == null) {
            return@withContext Result.failure(IllegalStateException("Sign in first to verify Rep code"))
        }
        runCatching {
            val snap = fs.collection("rep_codes").document(clean).get().await()
            if (!snap.exists()) null
            else RepCodeLookupResult(
                code = snap.getString("code") ?: clean,
                repName = snap.getString("repName").orEmpty(),
                active = snap.getBoolean("active") == true
            )
        }
    }

    /** One-time post-sign-in Rep code bind for shops that didn't enter a code on first registration. */
    suspend fun attachRepCodeToMyShop(uid: String, rawCode: String): Result<RepCodeLookupResult> = withContext(Dispatchers.IO) {
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        val authUser = FirebaseBootstrap.authOrNull(context)?.currentUser
            ?: return@withContext Result.failure(IllegalStateException("Not signed in"))
        val authEmailLower = authUser.email.orEmpty().trim().lowercase()
        val verified = verifyRepCodeForBinding(fs, rawCode, authEmailLower, authUser.isEmailVerified)
            .getOrElse { return@withContext Result.failure(it) }

        runCatching {
            val docRef = fs.collection("registered_shops").document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                throw IllegalStateException("Please tap 'Sync Now' once first, then enter your Rep code.")
            }
            val existingCode = snap.getString("repCode").orEmpty()
            if (existingCode.isNotBlank()) {
                throw IllegalStateException("This shop is already linked to Rep #$existingCode.")
            }
            val now = System.currentTimeMillis()
            val created = snap.getLong("createdAt") ?: 0L
            val safeUpdated = maxOf(now, created)
            docRef.update(
                mapOf(
                    "repCode" to verified.code,
                    "repName" to verified.repName,
                    "updatedAt" to safeUpdated
                )
            ).await()
            prefs.setPendingRepCode("")
            _myAccess.value = _myAccess.value.copy(repCode = verified.code, repName = verified.repName)
            verified
        }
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
    ): Result<HeartbeatOutcome> = withContext(Dispatchers.IO) {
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
            val safeName = shop.name.trim().ifBlank { "My BILLQIVA Shop" }.take(160)
            val safeShopId = shop.id.trim().ifBlank { "default_shop" }.take(128)
            val isVerifiedSuper = OwnerAdminConfig.isSuperAdminEmail(safeEmail) && authUser.isEmailVerified
            val pendingCode = prefs.getPendingRepCode()

            var linkedRepMsg: String? = null
            var repWarnMsg: String? = null

            if (!existingSnap.exists()) {
                val cfgSnap = runCatching { fs.collection("app_config").document("global").get().await() }.getOrNull()
                val requireApproval = cfgSnap?.getBoolean("requireApprovalForNewShops") == true
                val initialStatus = if (!isVerifiedSuper && requireApproval) "PENDING" else "ACTIVE"

                var boundRepCode = ""
                var boundRepName = ""
                if (pendingCode.isNotBlank()) {
                    verifyRepCodeForBinding(fs, pendingCode, safeEmail.lowercase(), authUser.isEmailVerified)
                        .onSuccess { res ->
                            boundRepCode = res.code
                            boundRepName = res.repName
                            linkedRepMsg = "🤝 Linked to Rep: ${res.repName} (#${res.code}) ✓"
                        }
                        .onFailure { err ->
                            repWarnMsg = "${err.localizedMessage ?: "Invalid Rep code #$pendingCode"} — you can re-enter it in Cloud Sync."
                        }
                    prefs.setPendingRepCode("")
                }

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
                    "lastSyncAt" to lastSyncAt.coerceIn(0L, now),
                    "productCount" to productCount.coerceIn(0, 10_000_000),
                    "salesCount" to salesCount.coerceIn(0, 10_000_000),
                    "todaySalesCents" to todaySalesCents.coerceIn(0L, 9_999_999_999_999L),
                    "customerCount" to customerCount.coerceIn(0, 10_000_000),
                    "appVersion" to BuildConfig.VERSION_NAME.take(40),
                    "deviceModel" to deviceLabel(),
                    "createdAt" to now,
                    "updatedAt" to now,
                    // Locked initial admin defaults enforced by firestore.rules
                    "status" to initialStatus,
                    "plan" to "FREE",
                    "expiresAt" to null,
                    "suspendedReason" to "",
                    "adminNotice" to "",
                    "cloudSyncAllowed" to true,
                    "forceSignOutAt" to 0L,
                    // Verified Sales Rep referral attribution
                    "repCode" to boundRepCode,
                    "repName" to boundRepName
                )
                docRef.set(initialPayload).await()
            } else {
                val created = existingSnap.getLong("createdAt") ?: 0L
                val safeUpdated = maxOf(now, created)
                val existingRepCode = existingSnap.getString("repCode").orEmpty()
                val telemetryUpdate = mutableMapOf<String, Any>(
                    "email" to safeEmail,
                    "displayName" to displayName.trim().take(120),
                    "shopId" to safeShopId,
                    "shopName" to safeName,
                    "businessType" to shop.businessType.trim().take(100),
                    "phone" to shop.phone.trim().take(40),
                    "address" to shop.address.trim().take(400),
                    "isOnline" to isOnline,
                    "lastSeenAt" to now,
                    "lastSyncAt" to lastSyncAt.coerceIn(0L, now),
                    "productCount" to productCount.coerceIn(0, 10_000_000),
                    "salesCount" to salesCount.coerceIn(0, 10_000_000),
                    "todaySalesCents" to todaySalesCents.coerceIn(0L, 9_999_999_999_999L),
                    "customerCount" to customerCount.coerceIn(0, 10_000_000),
                    "appVersion" to BuildConfig.VERSION_NAME.take(40),
                    "deviceModel" to deviceLabel(),
                    "updatedAt" to safeUpdated
                )
                if (existingRepCode.isBlank() && pendingCode.isNotBlank()) {
                    verifyRepCodeForBinding(fs, pendingCode, safeEmail.lowercase(), authUser.isEmailVerified)
                        .onSuccess { res ->
                            telemetryUpdate["repCode"] = res.code
                            telemetryUpdate["repName"] = res.repName
                            linkedRepMsg = "🤝 Linked to Rep: ${res.repName} (#${res.code}) ✓"
                        }
                        .onFailure { err ->
                            repWarnMsg = "${err.localizedMessage ?: "Invalid Rep code #$pendingCode"} — you can re-enter it in Cloud Sync."
                        }
                    prefs.setPendingRepCode("")
                } else if (existingRepCode.isNotBlank() && pendingCode.isNotBlank()) {
                    // Shop already bound to a Rep; clear stale pending code without touching existing attribution
                    prefs.setPendingRepCode("")
                }
                docRef.update(telemetryUpdate).await()
            }
            HeartbeatOutcome(linkedRepMessage = linkedRepMsg, repWarningMessage = repWarnMsg)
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
                    createdAt = info.createdAt,
                    suspendedReason = info.suspendedReason,
                    adminNotice = info.adminNotice,
                    cloudSyncAllowed = info.cloudSyncAllowed,
                    forceSignOutAt = info.forceSignOutAt,
                    repCode = info.repCode,
                    repName = info.repName,
                    syncedFromCloud = true
                )
                _myAccess.value = st
                prefs.saveCachedAccess(uid, info.status, info.suspendedReason, info.expiresAt, info.cloudSyncAllowed, info.adminNotice, info.createdAt)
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

        // Do NOT use Firestore `.orderBy("lastSeenAt")` here because Firestore silently omits any
        // document missing that field; fetch the full collection and sort cleanly in memory.
        allShopsListener = fs.collection("registered_shops")
            .limit(1000)
            .addSnapshotListener { snap, err ->
                _adminLoading.value = false
                if (err != null) {
                    _adminError.value = err.localizedMessage ?: "Failed to load registered shops"
                    return@addSnapshotListener
                }
                if (snap != null) {
                    _adminError.value = null
                    _rawShops.value = snap.documents
                        .map { it.toRegisteredShopInfo() }
                        .sortedByDescending { maxOf(it.lastSeenAt, it.createdAt) }
                    mergeShopsWithPrivateNotes()
                }
            }

        privateNotesListener = fs.collection("registered_shops_private")
            .limit(1000)
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    _privateNotes.value = snap.documents.associate { doc ->
                        doc.id to doc.getString("adminNote").orEmpty()
                    }
                    mergeShopsWithPrivateNotes()
                }
            }

        allRepsListener = fs.collection("sales_reps")
            .limit(500)
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    _allReps.value = snap.documents
                        .map { it.toSalesRepInfo() }
                        .sortedByDescending { it.createdAt }
                }
            }
    }

    /** Forces a fresh server fetch of every registered shop for the Admin Panel refresh button. */
    suspend fun refreshAllShopsNow(): Result<Int> = withContext(Dispatchers.IO) {
        val adminUid = currentVerifiedSuperAdminUid()
            ?: return@withContext Result.failure(IllegalStateException("Owner Google account required"))
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        _adminLoading.value = true
        runCatching {
            val snap = runCatching {
                fs.collection("registered_shops").limit(1000).get(com.google.firebase.firestore.Source.SERVER).await()
            }.getOrElse {
                fs.collection("registered_shops").limit(1000).get().await()
            }
            val list = snap.documents
                .map { it.toRegisteredShopInfo() }
                .sortedByDescending { maxOf(it.lastSeenAt, it.createdAt) }
            _rawShops.value = list
            mergeShopsWithPrivateNotes()
            _adminError.value = null
            list.size
        }.also {
            _adminLoading.value = false
        }
    }

    fun stopWatchingAllShopsForAdmin() {
        allShopsListener?.remove(); allShopsListener = null
        privateNotesListener?.remove(); privateNotesListener = null
        allRepsListener?.remove(); allRepsListener = null
    }

    suspend fun adminQuickSetStatus(
        target: RegisteredShopInfo,
        newStatus: String,
        reason: String = ""
    ): Result<Unit> {
        val now = System.currentTimeMillis()
        val activatingFresh = newStatus == "ACTIVE" && (target.expiresAt == null || target.isExpired(now))
        val nextExpires = if (activatingFresh) com.lankapos.app.core.ActivationCountdown.thirtyDaysFrom(now) else target.expiresAt
        val nextPlan = if (activatingFresh && target.plan == "FREE") "MONTHLY" else target.plan
        return adminUpdateShop(
            target = target,
            status = newStatus,
            plan = nextPlan,
            expiresAt = nextExpires,
            suspendedReason = if (newStatus == "ACTIVE") "" else reason.ifBlank { target.suspendedReason },
            adminNote = target.adminNote,
            adminNotice = target.adminNotice,
            cloudSyncAllowed = target.cloudSyncAllowed,
            triggerForceSignOut = false,
            repCode = target.repCode,
            repName = target.repName
        )
    }

    /** 1-tap renew/activate for a fresh 30-day cycle starting today (Day 1/30 -> Day 30/30). */
    suspend fun adminRenew30Days(target: RegisteredShopInfo): Result<Unit> {
        val now = System.currentTimeMillis()
        return adminUpdateShop(
            target = target,
            status = "ACTIVE",
            plan = if (target.plan == "FREE" || target.plan == "TRIAL") "MONTHLY" else target.plan,
            expiresAt = com.lankapos.app.core.ActivationCountdown.thirtyDaysFrom(now),
            suspendedReason = "",
            adminNote = target.adminNote,
            adminNotice = target.adminNotice,
            cloudSyncAllowed = true,
            triggerForceSignOut = false,
            repCode = target.repCode,
            repName = target.repName
        )
    }

    suspend fun adminUpdateShop(
        target: RegisteredShopInfo,
        status: String,
        plan: String,
        expiresAt: Long?,
        suspendedReason: String,
        adminNote: String,
        adminNotice: String,
        cloudSyncAllowed: Boolean,
        triggerForceSignOut: Boolean,
        repCode: String = target.repCode,
        repName: String = target.repName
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
            val safeRepCode = SalesRepUtils.normalizeValidCode(repCode)
            val safeRepName = if (safeRepCode.isEmpty()) "" else repName.trim().ifBlank { "Rep #$safeRepCode" }.take(120)
            val updates = hashMapOf<String, Any?>(
                "status" to safeStatus,
                "plan" to safePlan,
                "expiresAt" to expiresAt,
                "suspendedReason" to suspendedReason.trim().take(400),
                "adminNotice" to adminNotice.trim().take(400),
                "cloudSyncAllowed" to cloudSyncAllowed,
                "forceSignOutAt" to if (triggerForceSignOut) now else target.forceSignOutAt,
                "repCode" to safeRepCode,
                "repName" to safeRepName,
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

    suspend fun adminSaveSalesRep(
        email: String,
        repCode: String,
        name: String,
        phone: String,
        area: String,
        commissionPerShopCents: Long,
        active: Boolean,
        notes: String,
        existingRep: SalesRepInfo? = null
    ): Result<SalesRepInfo> = withContext(Dispatchers.IO) {
        if (currentVerifiedSuperAdminUid() == null) {
            return@withContext Result.failure(SecurityException("Verified owner account required"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))

        val cleanEmail = (existingRep?.email ?: email).trim().lowercase().take(160)
        if (!OwnerAdminConfig.isValidEmailFormat(cleanEmail)) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid Google/Gmail address for the Sales Rep"))
        }
        val cleanName = name.trim().take(120)
        if (cleanName.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Sales Rep name is required"))
        }
        val cleanCode = SalesRepUtils.normalizeValidCode(repCode)
        if (cleanCode.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Rep Code must be exactly 4 digits (e.g. 4821)"))
        }
        val safeCommission = commissionPerShopCents.coerceIn(0L, 100_000_000L)

        runCatching {
            val now = System.currentTimeMillis()
            val codeChanged = existingRep == null || existingRep.repCode != cleanCode

            // Enforce uniqueness of 4-digit Rep Code across both local cache and server `/rep_codes/{code}`
            val localConflict = _allReps.value.firstOrNull { it.repCode == cleanCode && it.email != cleanEmail }
            if (localConflict != null) {
                throw IllegalArgumentException("Code #$cleanCode is already assigned to ${localConflict.name}. Pick another 4-digit code.")
            }
            if (codeChanged) {
                val remoteCodeSnap = fs.collection("rep_codes").document(cleanCode).get().await()
                if (remoteCodeSnap.exists()) {
                    val ownerName = remoteCodeSnap.getString("repName").orEmpty().ifBlank { "another Rep" }
                    throw IllegalArgumentException("Code #$cleanCode is already in use by $ownerName. Pick another 4-digit code.")
                }
            }

            val existingDocSnap = if (existingRep == null) {
                fs.collection("sales_reps").document(cleanEmail).get().await()
            } else null
            if (existingRep == null && existingDocSnap != null && existingDocSnap.exists()) {
                throw IllegalArgumentException("A Sales Rep with email $cleanEmail already exists. Edit them from the Reps list instead.")
            }

            val createdAt = existingRep?.createdAt?.takeIf { it > 0L } ?: now
            val safeUpdated = maxOf(now, createdAt)

            val repPayload = mapOf(
                "email" to cleanEmail,
                "repCode" to cleanCode,
                "name" to cleanName,
                "phone" to phone.trim().take(40),
                "area" to area.trim().take(100),
                "commissionPerShopCents" to safeCommission,
                "active" to active,
                "notes" to notes.trim().take(400),
                "createdAt" to createdAt,
                "updatedAt" to safeUpdated
            )
            val codePayload = mapOf(
                "code" to cleanCode,
                "repName" to cleanName,
                "active" to active,
                "updatedAt" to safeUpdated
            )

            val batch = fs.batch()
            batch.set(fs.collection("sales_reps").document(cleanEmail), repPayload)
            batch.set(fs.collection("rep_codes").document(cleanCode), codePayload)

            if (existingRep != null && existingRep.repCode.isNotBlank() && existingRep.repCode != cleanCode) {
                batch.delete(fs.collection("rep_codes").document(existingRep.repCode))
                // Migrate already-referred shops so none become orphaned when a Rep's code changes
                _allShops.value
                    .filter { it.repCode == existingRep.repCode }
                    .take(400)
                    .forEach { sh ->
                        batch.update(
                            fs.collection("registered_shops").document(sh.uid),
                            mapOf(
                                "repCode" to cleanCode,
                                "repName" to cleanName,
                                "updatedAt" to maxOf(now, sh.createdAt)
                            )
                        )
                    }
            } else if (existingRep != null && existingRep.name != cleanName) {
                // Keep referred shop badges synchronized if the Rep's display name was updated
                _allShops.value
                    .filter { it.repCode == cleanCode }
                    .take(400)
                    .forEach { sh ->
                        batch.update(
                            fs.collection("registered_shops").document(sh.uid),
                            mapOf(
                                "repName" to cleanName,
                                "updatedAt" to maxOf(now, sh.createdAt)
                            )
                        )
                    }
            }
            batch.commit().await()

            SalesRepInfo(
                email = cleanEmail,
                repCode = cleanCode,
                name = cleanName,
                phone = phone.trim().take(40),
                area = area.trim().take(100),
                commissionPerShopCents = safeCommission,
                active = active,
                notes = notes.trim().take(400),
                createdAt = createdAt,
                updatedAt = safeUpdated
            )
        }
    }

    suspend fun adminToggleSalesRepActive(rep: SalesRepInfo, active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (currentVerifiedSuperAdminUid() == null) {
            return@withContext Result.failure(SecurityException("Verified owner account required"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            val now = System.currentTimeMillis()
            val safeUpdated = maxOf(now, rep.createdAt)
            val batch = fs.batch()
            batch.update(
                fs.collection("sales_reps").document(rep.email),
                mapOf("active" to active, "updatedAt" to safeUpdated)
            )
            if (SalesRepUtils.isValid4DigitCode(rep.repCode)) {
                batch.set(
                    fs.collection("rep_codes").document(rep.repCode),
                    mapOf(
                        "code" to rep.repCode,
                        "repName" to rep.name.ifBlank { "Rep #${rep.repCode}" }.take(120),
                        "active" to active,
                        "updatedAt" to safeUpdated
                    )
                )
            }
            batch.commit().await()
            Unit
        }
    }

    suspend fun adminDeleteSalesRep(rep: SalesRepInfo): Result<Unit> = withContext(Dispatchers.IO) {
        if (currentVerifiedSuperAdminUid() == null) {
            return@withContext Result.failure(SecurityException("Verified owner account required"))
        }
        val fs = FirebaseBootstrap.firestoreOrNull(context)
            ?: return@withContext Result.failure(IllegalStateException("Firebase not configured"))
        runCatching {
            val batch = fs.batch()
            batch.delete(fs.collection("sales_reps").document(rep.email))
            if (SalesRepUtils.isValid4DigitCode(rep.repCode)) {
                batch.delete(fs.collection("rep_codes").document(rep.repCode))
            }
            batch.commit().await()
            Unit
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
            val now = System.currentTimeMillis()
            val safeUpdated = maxOf(now, target.createdAt)
            // Step 1: Deactivate + force sign-out so any live open session gets locked immediately
            runCatching {
                fs.collection("registered_shops").document(target.uid).update(
                    mapOf(
                        "status" to "SUSPENDED",
                        "cloudSyncAllowed" to false,
                        "forceSignOutAt" to now,
                        "suspendedReason" to "Shop deactivated and removed by BILLQIVA Admin.",
                        "updatedAt" to safeUpdated
                    )
                ).await()
                kotlinx.coroutines.delay(250L)
            }
            // Step 2: Permanently remove from registered_shops & private admin notes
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
        forceSignOutAt = getLong("forceSignOutAt") ?: 0L,
        repCode = getString("repCode").orEmpty(),
        repName = getString("repName").orEmpty()
    )

    private fun DocumentSnapshot.toSalesRepInfo(): SalesRepInfo = SalesRepInfo(
        email = getString("email") ?: id,
        repCode = getString("repCode").orEmpty(),
        name = getString("name").orEmpty(),
        phone = getString("phone").orEmpty(),
        area = getString("area").orEmpty(),
        commissionPerShopCents = getLong("commissionPerShopCents") ?: 0L,
        active = getBoolean("active") ?: true,
        notes = getString("notes").orEmpty(),
        createdAt = getLong("createdAt") ?: 0L,
        updatedAt = getLong("updatedAt") ?: 0L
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
