package com.example

import com.example.domain.*
import com.example.ui.PackageDisplayGroup
import com.example.ui.parseBillingFormula
import com.example.ui.toPackageDetails
import org.junit.Assert.*
import org.junit.Test

class PackageDetailsUnitTest {

    @Test
    fun testAirCargoPackageDetailsMapping() {
        val airPkg = CargoPackage(
            id = "pkg-air-123",
            tracking_number = "DEX-AIR-9988",
            consignee = "Alice Maina",
            phone = "+254712345678",
            cargo_category = "general",
            mode = "Air Freight",
            pcs = 3,
            weight = 15.5,
            unit_price_usd = 12.0,
            total_price_rmb = 1350.0,
            total_price_usd = 186.0,
            total_price_kes = 24000.0,
            status = "unpaid",
            payment_mode = "CASH",
            date_and_signature = "2026-09-12 Verified",
            origin = "Guangzhou",
            dest = "Nairobi"
        )

        val details = airPkg.toPackageDetails()

        assertEquals("DEX-AIR-9988", details.trackingNumber)
        assertEquals("Alice Maina", details.consignee)
        assertEquals("+254712345678", details.phone)
        assertEquals("General Air Cargo", details.cargoCategory)
        assertEquals(3, details.pcs)
        assertEquals(15.5, details.weight!!, 0.01)
        assertEquals(12.0, details.unitPriceUsd!!, 0.01)
        assertEquals(1350.0, details.totalPriceRmb!!, 0.01)
        assertEquals(186.0, details.totalPriceUsd!!, 0.01)
        assertEquals(24000.0, details.totalPriceKes!!, 0.01)
        assertEquals("CASH", details.paymentMode)
        assertEquals("2026-09-12 Verified", details.dateAndSignature)
    }

    @Test
    fun testSeaCargoBillingFormulaParsing() {
        val seaDetails = PackageDetails(
            id = "pkg-sea-01",
            trackingNumber = "DEX-SEA-5544",
            consignee = "David Kamau",
            phone = null,
            cargoCategory = "Sea Cargo",
            freightType = "Sea Freight",
            status = "unpaid",
            pcs = 20,
            weight = 450.0,
            volumeCbm = 9.493,
            unitPriceUsd = null,
            totalPriceRmb = null,
            totalPriceUsd = null,
            totalPriceKes = 664510.0,
            warehouseReceiptNumber = "WR-8877",
            containerPosition = "Row 4 Bay B",
            billingFormula = "9.493 * 70000 = 664510 KES",
            billingAmount = 664510.0,
            billingCurrency = "KES",
            billingRate = 70000.0,
            billingTotalCbm = 9.493
        )

        val parsed = parseBillingFormula(seaDetails)

        assertEquals(9.493, parsed.totalCbm!!, 0.001)
        assertEquals(70000.0, parsed.rate!!, 0.01)
        assertEquals(664510.0, parsed.totalCharge!!, 0.01)
        assertEquals("KES", parsed.currency)
        assertTrue(parsed.displayFormula.contains("9.493"))
        assertTrue(parsed.displayFormula.contains("70,000"))
        assertTrue(parsed.displayFormula.contains("664,510"))
    }

    @Test
    fun testGroupedSeaCargoConsignmentDetails() {
        val child1 = ManifestCargoLine(
            warehouse_receipt = "WR-101",
            descriptionField = "Solar Inverters",
            pcs = 10.0,
            weight = 200.0,
            cbm = 4.5
        )
        val child2 = ManifestCargoLine(
            warehouse_receipt = "WR-102",
            descriptionField = "Lithium Batteries",
            pcs = 15.0,
            weight = 300.0,
            cbm = 5.0
        )

        val lead = CargoPackage(
            id = "sea-parent-01",
            tracking_number = "DEX-SEA-GROUP",
            cargo_category = "sea",
            mode = "Sea Freight",
            consignee = "Solar Energy Ltd",
            status = "unpaid",
            cargo_lines = listOf(child1, child2)
        )

        val group = PackageDisplayGroup(
            groupKey = "DEX-SEA-GROUP",
            leadPackage = lead,
            isSeaGroup = true,
            childLines = listOf(child1, child2),
            totalPieces = 25,
            totalWeight = 500.0,
            totalCbm = 9.5,
            totalCost = 665000.0,
            isPaid = false,
            packagesInGroup = listOf(lead)
        )

        val details = group.toPackageDetails()

        assertEquals(25, details.pcs)
        assertEquals(500.0, details.weight!!, 0.01)
        assertEquals(9.5, details.volumeCbm!!, 0.01)
        assertEquals(665000.0, details.totalPriceKes!!, 0.01)
        assertEquals(2, details.manifestLines.size)
        assertEquals("WR-101", details.manifestLines[0].displayReceipt)
        assertEquals("Solar Inverters", details.manifestLines[0].displayDescription)
        assertEquals("WR-102", details.manifestLines[1].displayReceipt)
    }

    @Test
    fun testNoFabricatedDataWhenValuesAreMissing() {
        val minimalPkg = CargoPackage(
            id = "pkg-min-1",
            tracking_number = "DEX-MIN-1"
        )
        val details = minimalPkg.toPackageDetails()

        assertNull(details.unitPriceUsd)
        assertNull(details.totalPriceRmb)
        assertNull(details.totalPriceUsd)
        assertNull(details.phone)
        assertNull(details.paymentReference)
        assertNull(details.paymentMode)
        assertNull(details.dateAndSignature)
    }
}
