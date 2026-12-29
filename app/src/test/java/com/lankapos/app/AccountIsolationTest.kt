package com.lankapos.app

import com.lankapos.app.core.AccountIsolation
import com.lankapos.app.core.AccountIsolation.ShopOwnershipSummary
import com.lankapos.app.core.AccountIsolation.WorkspaceResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying strict per-Gmail-account data isolation and zero-data-loss app upgrades.
 */
class AccountIsolationTest {

    @Test
    fun existingUserUpdatingToNewVersionClaimsLegacyDefaultShopWithZeroDataLoss() {
        val legacyShops = listOf(
            ShopOwnershipSummary(id = "default_shop", ownerUid = ""),
            ShopOwnershipSummary(id = "shop_extra1", ownerUid = "")
        )
        val res = AccountIsolation.resolveWorkspace(
            targetUid = "uid_gmail_A",
            allLocalShops = legacyShops,
            lastSignedInUid = "",
            rememberedShopIdForTarget = ""
        )
        assertTrue(res is WorkspaceResolution.UseExistingShop)
        val use = res as WorkspaceResolution.UseExistingShop
        assertEquals("default_shop", use.shopId)
        assertTrue("Legacy unowned shops must be claimed by upgrading user", use.claimUnownedForUid)
    }

    @Test
    fun switchingFromGmailAToGmailBCreatesFreshIsolatedShopAndNeverLeaksAccountA() {
        // Account A already owns default_shop (stamped on startup / sign-out)
        val shopsAfterAccountA = listOf(
            ShopOwnershipSummary(id = "default_shop", ownerUid = "uid_gmail_A"),
            ShopOwnershipSummary(id = "shop_branch2", ownerUid = "uid_gmail_A")
        )
        val resB = AccountIsolation.resolveWorkspace(
            targetUid = "uid_gmail_B",
            allLocalShops = shopsAfterAccountA,
            lastSignedInUid = "uid_gmail_A",
            rememberedShopIdForTarget = ""
        )
        assertTrue(resB is WorkspaceResolution.CreateIsolatedShop)
        val createB = resB as WorkspaceResolution.CreateIsolatedShop
        assertEquals("uid_gmail_B", createB.ownerUid)
        assertEquals(AccountIsolation.primaryShopIdForUid("uid_gmail_B"), createB.newShopId)
        assertFalse("Account B must NEVER reuse Account A's default_shop", createB.newShopId == "default_shop")
    }

    @Test
    fun switchingBackToGmailARestoresAccountAShopsIntact() {
        val multiAccountShops = listOf(
            ShopOwnershipSummary(id = "default_shop", ownerUid = "uid_gmail_A"),
            ShopOwnershipSummary(id = "shop_extraA", ownerUid = "uid_gmail_A"),
            ShopOwnershipSummary(id = AccountIsolation.primaryShopIdForUid("uid_gmail_B"), ownerUid = "uid_gmail_B")
        )
        val resA = AccountIsolation.resolveWorkspace(
            targetUid = "uid_gmail_A",
            allLocalShops = multiAccountShops,
            lastSignedInUid = "uid_gmail_B",
            rememberedShopIdForTarget = "shop_extraA"
        )
        assertTrue(resA is WorkspaceResolution.UseExistingShop)
        val useA = resA as WorkspaceResolution.UseExistingShop
        assertEquals("shop_extraA", useA.shopId)
        assertFalse(useA.claimUnownedForUid)
    }

    @Test
    fun offlineGuestAfterSignOutNeverSeesSignedInAccountsPrivateShops() {
        val shopsOwnedByA = listOf(
            ShopOwnershipSummary(id = "default_shop", ownerUid = "uid_gmail_A")
        )
        val resGuest = AccountIsolation.resolveWorkspace(
            targetUid = "",
            allLocalShops = shopsOwnedByA,
            lastSignedInUid = "uid_gmail_A",
            rememberedShopIdForTarget = ""
        )
        assertTrue(resGuest is WorkspaceResolution.CreateIsolatedShop)
        val createGuest = resGuest as WorkspaceResolution.CreateIsolatedShop
        assertEquals("", createGuest.ownerUid)
        assertEquals(AccountIsolation.OFFLINE_GUEST_SHOP_ID, createGuest.newShopId)
    }

    @Test
    fun hardAccessGuardBlocksCrossAccountAccessAndCloudIdCollisionIsIsolated() {
        assertTrue(AccountIsolation.canAccessShop("uid_A", "uid_A"))
        assertFalse(AccountIsolation.canAccessShop("uid_B", "uid_A"))
        assertFalse(AccountIsolation.canAccessShop("", "uid_A"))
        assertFalse(AccountIsolation.canAccessShop("uid_A", ""))
        assertTrue(AccountIsolation.canAccessShop("", ""))

        // Cloud restore collision: uid_A already owns local "default_shop", now uid_B restores its remote "default_shop"
        val safeIdForB = AccountIsolation.resolveRemoteShopLocalId(
            remoteShopId = "default_shop",
            uid = "uid_B_12345",
            existingOwnerOfRemoteId = "uid_A"
        )
        assertFalse("Restoring uid_B remote default_shop must NOT overwrite uid_A's local default_shop", safeIdForB == "default_shop")
        assertTrue(safeIdForB.endsWith("_default_shop"))

        // Same user restoring own shop or unowned legacy shop keeps exact ID
        val sameUserId = AccountIsolation.resolveRemoteShopLocalId(
            remoteShopId = "default_shop",
            uid = "uid_A",
            existingOwnerOfRemoteId = "uid_A"
        )
        assertEquals("default_shop", sameUserId)

        val unownedLegacyId = AccountIsolation.resolveRemoteShopLocalId(
            remoteShopId = "default_shop",
            uid = "uid_A",
            existingOwnerOfRemoteId = ""
        )
        assertEquals("default_shop", unownedLegacyId)
    }

    @Test
    fun recoversAutomaticallyFromV1161ShadowShopBugAndRestoresDefaultShop() {
        // Exact state left on a user's phone by v1.16.1:
        // Real data is sitting untouched in unowned "default_shop" & "shop_att1",
        // while v1.16.1 accidentally created an empty shadow shop "u_uidA123456_default_shop".
        val phoneState = listOf(
            ShopOwnershipSummary(id = "default_shop", ownerUid = ""),
            ShopOwnershipSummary(id = "shop_att1", ownerUid = ""),
            ShopOwnershipSummary(id = "u_uidA123456_default_shop", ownerUid = "uid_A_123456")
        )
        val res = AccountIsolation.resolveWorkspace(
            targetUid = "uid_A_123456",
            allLocalShops = phoneState,
            lastSignedInUid = "uid_A_123456",
            rememberedShopIdForTarget = "u_uidA123456_default_shop"
        )
        assertTrue(res is WorkspaceResolution.UseExistingShop)
        val recovered = res as WorkspaceResolution.UseExistingShop
        assertEquals("default_shop", recovered.shopId)
        assertTrue("Must reclaim unowned legacy shops automatically", recovered.claimUnownedForUid)
    }
}
