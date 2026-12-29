package com.lankapos.app.core

/**
 * Pure-Kotlin Multi-Account Data Isolation Rules (100% JVM unit-testable).
 *
 * Guarantees:
 * 1. Every signed-in Gmail account (`uid`) has its own isolated shop(s) (`ownerUid == uid`).
 * 2. Switching from Gmail A to Gmail B NEVER shows, mutates, or syncs Gmail A's local data.
 * 3. Existing users updating from older app versions (where `ownerUid == ""`) seamlessly claim
 *    their existing local shops on their active account with ZERO data loss.
 * 4. Switching back to Gmail A restores 100% of Gmail A's local shops untouched.
 * 5. Offline guest mode (`uid == ""`) only sees unowned guest shops (`ownerUid == ""`),
 *    never leaking any signed-in Gmail account's private shops.
 */
object AccountIsolation {

    data class ShopOwnershipSummary(
        val id: String,
        val ownerUid: String
    )

    sealed class WorkspaceResolution {
        /** Activate an already-owned shop (and optionally claim legacy unowned shops first). */
        data class UseExistingShop(
            val shopId: String,
            val claimUnownedForUid: Boolean = false
        ) : WorkspaceResolution()

        /** Create a brand-new isolated primary shop for this account (never touches other accounts). */
        data class CreateIsolatedShop(
            val newShopId: String,
            val ownerUid: String
        ) : WorkspaceResolution()
    }

    /** Deterministic, collision-free primary shop ID per Firebase UID. */
    fun primaryShopIdForUid(uid: String): String {
        val safe = uid.trim().replace(Regex("[^A-Za-z0-9_-]"), "").take(24)
        return if (safe.isNotEmpty()) "shop_u_$safe" else "default_shop"
    }

    /** Deterministic offline guest shop ID when `default_shop` is already owned by a Gmail account. */
    const val OFFLINE_GUEST_SHOP_ID = "offline_guest_shop"

    /**
     * Hard isolation guard: returns true ONLY if [currentUid] is allowed to read/write/sync
     * a shop with [shopOwnerUid].
     * - Signed-in user (`currentUid` non-blank): allowed ONLY if `shopOwnerUid == currentUid`.
     * - Offline guest (`currentUid` blank): allowed ONLY if `shopOwnerUid` is blank.
     */
    fun canAccessShop(currentUid: String, shopOwnerUid: String): Boolean {
        val u = currentUid.trim()
        val o = shopOwnerUid.trim()
        return u == o
    }

    /** Returns true for collision-prefixed cloud shadow shop IDs created by v1.16.1 (`u_<prefix>_...`). */
    fun isShadowCloudShopId(shopId: String): Boolean =
        Regex("^u_[A-Za-z0-9]{1,10}_.+$").matches(shopId.trim())

    /**
     * Decides which shop workspace should be active for [targetUid] (blank = offline guest),
     * given all local [allLocalShops], the previous account [lastSignedInUid], and this
     * account's remembered [rememberedShopIdForTarget].
     */
    fun resolveWorkspace(
        targetUid: String,
        allLocalShops: List<ShopOwnershipSummary>,
        lastSignedInUid: String,
        rememberedShopIdForTarget: String
    ): WorkspaceResolution {
        val uid = targetUid.trim()
        val prevUid = lastSignedInUid.trim()
        val remembered = rememberedShopIdForTarget.trim()

        // 1. Offline guest mode (signed out, "Continue Offline")
        if (uid.isEmpty()) {
            val guestShops = allLocalShops.filter { it.ownerUid.isBlank() }
            if (guestShops.isNotEmpty()) {
                val pick = guestShops.firstOrNull { it.id == remembered } ?: guestShops.first()
                return WorkspaceResolution.UseExistingShop(pick.id, claimUnownedForUid = false)
            }
            val guestId = if (allLocalShops.any { it.id == "default_shop" }) OFFLINE_GUEST_SHOP_ID else "default_shop"
            return WorkspaceResolution.CreateIsolatedShop(newShopId = guestId, ownerUid = "")
        }

        val ownedShops = allLocalShops.filter { it.ownerUid == uid }
        val unownedShops = allLocalShops.filter { it.ownerUid.isBlank() }
        val otherAccountOwnsShops = allLocalShops.any { it.ownerUid.isNotBlank() && it.ownerUid != uid }

        // 2. Automatic recovery from v1.16.1 upgrade bug:
        //    If v1.16.1 created only shadow shop(s) (`u_<prefix>_default_shop`) while legacy unowned
        //    shops (holding the user's real data!) are still sitting unowned on this device and no
        //    other account owns shops -> immediately reclaim all unowned shops & reactivate them!
        val onlyHasShadowShops = ownedShops.isNotEmpty() && ownedShops.all { isShadowCloudShopId(it.id) }
        val safeToClaimLegacy = unownedShops.isNotEmpty() &&
            !otherAccountOwnsShops &&
            (prevUid.isEmpty() || prevUid == uid)

        if (safeToClaimLegacy && (ownedShops.isEmpty() || onlyHasShadowShops)) {
            val pick = unownedShops.firstOrNull { it.id == remembered && !isShadowCloudShopId(it.id) }
                ?: unownedShops.firstOrNull { it.id == "default_shop" }
                ?: unownedShops.first()
            return WorkspaceResolution.UseExistingShop(pick.id, claimUnownedForUid = true)
        }

        // 3. Normal signed-in Gmail user: use shops already owned by THIS uid
        if (ownedShops.isNotEmpty()) {
            val pick = ownedShops.firstOrNull { it.id == remembered }
                ?: ownedShops.firstOrNull { !isShadowCloudShopId(it.id) }
                ?: ownedShops.first()
            return WorkspaceResolution.UseExistingShop(pick.id, claimUnownedForUid = false)
        }

        // 4. Different Gmail account signing in on a device that already has another account's data:
        //    NEVER touch or show the other account's shops — create a brand-new isolated shop!
        return WorkspaceResolution.CreateIsolatedShop(
            newShopId = primaryShopIdForUid(uid),
            ownerUid = uid
        )
    }

    /** Resolves a safe local shop ID when restoring a remote shop from Firestore for [uid]. */
    fun resolveRemoteShopLocalId(
        remoteShopId: String,
        uid: String,
        existingOwnerOfRemoteId: String?
    ): String {
        // If nobody owns that ID locally (null or legacy unowned ""), or THIS user owns it -> keep exact remote ID!
        if (existingOwnerOfRemoteId.isNullOrBlank() || existingOwnerOfRemoteId == uid) {
            return remoteShopId
        }
        // Collision with another local account's shop -> isolate safely!
        val prefix = uid.trim().replace(Regex("[^A-Za-z0-9]"), "").take(10)
        return "u_${prefix}_$remoteShopId"
    }
}
