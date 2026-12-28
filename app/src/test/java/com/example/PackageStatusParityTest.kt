package com.example

import com.example.domain.CargoPackage
import com.example.domain.PackageStatusHelper
import com.example.domain.PermissionCatalog
import com.example.domain.belongsTo
import org.junit.Assert.*
import org.junit.Test

class PackageStatusParityTest {

    private fun pkg(
        status: String = "registered",
        paymentStatus: String? = null,
        paidAt: String? = null,
        clearedAt: String? = null,
        collectedAt: String? = null,
        registeredAt: String? = null,
        commissionEmployeeId: String? = null,
        salesRep: String? = null
    ) = CargoPackage(
        id = "p1",
        tracking_number = "DEX-1",
        status = status,
        payment_status = paymentStatus,
        paid_at = paidAt,
        cleared_at = clearedAt,
        collected_at = collectedAt,
        registered_at = registeredAt,
        commission_employee_id = commissionEmployeeId,
        sales_rep = salesRep
    )

    @Test
    fun storedPaymentStatusWins() {
        assertEquals("part_paid", pkg(paymentStatus = "Part Paid").paymentStatus)
        assertEquals("invoice", pkg(paymentStatus = "INVOICE").paymentStatus)
        assertEquals("unpaid", pkg(paymentStatus = "unpaid", status = "paid").paymentStatus)
    }

    @Test
    fun legacyPaidSignalsMapToPaid() {
        assertEquals("paid", pkg(status = "cleared").paymentStatus)
        assertEquals("paid", pkg(status = "collected").paymentStatus)
        assertEquals("paid", pkg(paidAt = "2026-12-01T00:00:00Z").paymentStatus)
        assertEquals("unpaid", pkg(status = "registered").paymentStatus)
    }

    @Test
    fun releaseIsPhysicalNotPayment() {
        val paidNotCollected = pkg(paymentStatus = "paid")
        assertTrue(paidNotCollected.isPaid)
        assertFalse(paidNotCollected.isReleased)
        assertTrue(paidNotCollected.canBeCollected)
        assertEquals("Paid", paidNotCollected.displayStatus)

        val handedOver = pkg(paymentStatus = "paid", collectedAt = "2026-12-02T00:00:00Z")
        assertTrue(handedOver.isReleased)
        assertFalse(handedOver.canBeCollected)
        assertEquals("Released", handedOver.displayStatus)

        val clearedOnly = pkg(status = "cleared", clearedAt = "2026-12-02T00:00:00Z")
        assertFalse(clearedOnly.isReleased)
    }

    @Test
    fun countsAsReleasedMatchesDesktopRoadmapRule() {
        assertTrue(pkg(paymentStatus = "paid").countsAsReleased)
        assertTrue(pkg(status = "paid").countsAsReleased)
        assertTrue(pkg(clearedAt = "2026-12-01T00:00:00Z").countsAsReleased)
        assertTrue(pkg(collectedAt = "2026-12-01T00:00:00Z").countsAsReleased)
        assertFalse(pkg(paymentStatus = "part_paid").countsAsReleased)
        assertFalse(pkg(paymentStatus = "invoice").countsAsReleased)
        assertFalse(pkg().countsAsReleased)
        // isClearedOrBeyond now follows the roadmap rule.
        assertTrue(pkg(paymentStatus = "paid").isClearedOrBeyond)
    }

    @Test
    fun waitingDaysMeasuredFromRegistration() {
        val now = PackageStatusHelper.parseIsoMs("2026-12-28T00:00:00Z")!!
        assertEquals(
            20,
            PackageStatusHelper.daysWaitingSince("2026-12-08T00:00:00Z", now)
        )
        assertEquals(0, PackageStatusHelper.daysWaitingSince(null, now))
        assertEquals(0, PackageStatusHelper.daysWaitingSince("2027-01-01T00:00:00Z", now))
    }

    @Test
    fun overstayedEligibilityExcludesPaidCleared() {
        val waiting = pkg(registeredAt = "2026-12-01T00:00:00Z")
        val paid = pkg(registeredAt = "2026-12-01T00:00:00Z", paymentStatus = "paid")
        assertFalse(waiting.countsAsReleased)
        assertTrue(paid.countsAsReleased)
    }

    @Test
    fun permissionDefaultsMatchDesktop() {
        assertEquals(
            listOf("link_staff", "reminder", "announce"),
            PermissionCatalog.defaultActions("sales_rep")
        )
        assertEquals(
            listOf("link_payment", "add_payment", "delete_payment", "release", "location", "reminder", "announce"),
            PermissionCatalog.defaultActions("logistics_manager")
        )
        assertEquals(listOf("announce"), PermissionCatalog.defaultActions("finance_manager"))
        assertTrue(PermissionCatalog.defaultScreens("sales_rep").contains("overstayed"))
        // Desktop admin nav uses the legacy "shipments" id, which is not a
        // permission screen id; admins bypass grants entirely anyway.
        assertFalse(PermissionCatalog.defaultScreens("admin").contains("shipments"))
        assertTrue(PermissionCatalog.defaultScreens("admin").contains("overstayed"))
    }

    @Test
    fun modernAllowListParses() {
        val grant = PermissionCatalog.fromStored(
            mapOf(
                "screens" to listOf("overview", "packages", "bogus_screen"),
                "actions" to listOf("release", "announce")
            )
        )
        assertNotNull(grant)
        assertEquals(listOf("overview", "packages"), grant!!.screens)
        assertEquals(listOf("release", "announce"), grant.actions)
    }

    @Test
    fun legacyDenialListConverts() {
        val grant = PermissionCatalog.fromStored(
            mapOf(
                "pages" to listOf("shipments", "audit"),
                "actions" to listOf("link", "delete_payment")
            )
        )
        assertNotNull(grant)
        assertFalse(grant!!.screens.contains("packages"))
        assertFalse(grant.screens.contains("audit"))
        assertTrue(grant.screens.contains("overview"))
        assertFalse(grant.actions.contains("link_payment"))
        assertFalse(grant.actions.contains("link_staff"))
        assertFalse(grant.actions.contains("delete_payment"))
        assertTrue(grant.actions.contains("release"))
    }

    @Test
    fun ownershipUsesCommissionEmployeeFirst() {
        val owned = pkg(commissionEmployeeId = "emp-9", salesRep = "Someone Else")
        assertTrue(owned.belongsTo("emp-9", "Other", "other@dex.co.ke"))
        assertFalse(owned.belongsTo("emp-2", "Other", "other@dex.co.ke"))

        val legacy = pkg(salesRep = "Jane Mwangi")
        assertTrue(legacy.belongsTo(null, "Jane Mwangi", "jane@dex.co.ke"))
        assertFalse(legacy.belongsTo(null, "John Otieno", "john@dex.co.ke"))
    }
}
