package com.bendourthe.milestone.data.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.domain.RuleCoverage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 2 real-boundary check (plan v0.8.0): the installed app's bundled library covers every institution in the
 * coverage floor and is searchable by bank, program and region; a later synthetic revision adding an unseen provider
 * becomes searchable in the same binary; a malformed revision leaves the applied one in place.
 */
@RunWith(AndroidJUnit4::class)
class CardLibraryCoverageDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun fixture(name: String) = instrumentation.context.assets.open("card-library/$name").bufferedReader().use { it.readText() }

    @Test
    fun theBundledLibraryCoversTheFloorAndIsSearchable() {
        val library = CardLibraryStore.bundled {
            instrumentation.targetContext.assets.open(CardLibraryLoader.ASSET).bufferedReader().use { it.readText() }
        }.current
        assertTrue(library.revision >= 2)
        assertEquals(14, library.institutions.size)
        assertTrue(library.products.count { it.coverage == RuleCoverage.REVIEWED } >= 150)
        assertTrue(library.search("scotiabank").isNotEmpty())
        assertTrue(library.search("aeroplan", country = "CA").isNotEmpty())
        assertTrue(library.search("sapphire preferred").any { it.id == "us.chase.sapphire-preferred" })
    }

    @Test
    fun anUnseenProviderBecomesSearchableAndAMalformedUpdateChangesNothing() {
        val store = CardLibraryStore()
        store.offer(fixture("synthetic-providers.json"))
        assertTrue(store.current.search("wattle").isEmpty())
        store.offer(fixture("synthetic-new-provider.json"))
        val applied = store.current
        assertEquals(listOf("au.wattle.everyday"), applied.search("wattle everyday", country = "AU").map { it.id })
        store.offer(fixture("synthetic-malformed.json"))
        assertSame(applied, store.current)
    }
}
