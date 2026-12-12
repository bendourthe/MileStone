package com.bendourthe.milestone.data.catalog

import com.bendourthe.milestone.domain.CardLibrary
import com.bendourthe.milestone.domain.ProductStatus
import com.bendourthe.milestone.domain.RuleCoverage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Library search by bank, product, program and region (plan v0.8.0 T004-T006), on the bundled and synthetic catalogs. */
class CardLibrarySearchTest {
    private fun load(path: String): CardLibrary =
        (CardLibraryLoader.parse(File(path).readText()) as CardLibraryLoad.Loaded).library

    private val bundled = load("src/main/assets/${CardLibraryLoader.ASSET}")
    private val synthetic = load("src/test/resources/card-library/synthetic-providers.json")

    @Test
    fun theBundledLibraryCoversEveryInstitutionInTheFloor() {
        val floor = setOf("us.amex", "us.chase", "us.capitalone", "us.citi", "us.bofa", "us.wellsfargo", "us.usbank", "us.discover",
            "ca.rbc", "ca.td", "ca.cibc", "ca.scotiabank", "ca.bmo", "ca.nbc")
        assertEquals(floor, bundled.institutions.map { it.id }.toSet())
        assertTrue(bundled.products.count { it.coverage == RuleCoverage.REVIEWED } >= 150)
        assertTrue(bundled.products.filter { it.country == "CA" }.all { it.currency == "CAD" || it.name.contains("U.S. Dollar") })
    }

    @Test
    fun searchFindsProductsByBankProgramAndRegion() {
        assertTrue(bundled.search("scotiabank").isNotEmpty())
        assertTrue(bundled.search("scotiabank").all { it.institutionId == "ca.scotiabank" })
        val aeroplan = bundled.search("aeroplan")
        assertTrue(aeroplan.map { it.institutionId }.toSet().containsAll(setOf("us.chase", "ca.td", "ca.cibc")))
        assertEquals(setOf("CA"), bundled.search("aeroplan", country = "CA").map { it.country }.toSet())
        assertTrue(bundled.search("sapphire preferred").any { it.id == "us.chase.sapphire-preferred" })
        assertEquals(emptyList<Any>(), bundled.search("no such product anywhere"))
    }

    @Test
    fun searchIgnoresCaseAccentsAndMarksAndPrefersCurrentProducts() {
        // National Bank's "À la carte Rewards Plan" is found without the accent, and the accent changes nothing.
        assertTrue(bundled.search("a la carte").isNotEmpty())
        assertEquals(bundled.search("a la carte"), bundled.search("À LA CARTE"))
        val chase = bundled.search("chase freedom")
        assertEquals(ProductStatus.CURRENT, chase.first().status)
        assertTrue(chase.any { it.status == ProductStatus.LEGACY })
    }

    @Test
    fun aNewProviderAddedAsDataIsSearchableByNameAliasAndRegion() {
        assertEquals(listOf("us.northwind.stars-plus"), synthetic.search("stars plus").map { it.id })
        assertEquals(listOf("us.northwind.stars-plus"), synthetic.search("northwind stars").map { it.id })
        assertEquals(listOf("ca.maple.cash-everyday"), synthetic.search("maple", country = "CA").map { it.id })
        assertEquals(listOf("gb.harbour.everyday"), synthetic.search("gb").map { it.id })
    }
}
