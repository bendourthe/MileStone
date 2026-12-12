package com.bendourthe.milestone.data.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.domain.CapabilityState
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.RewardRules
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 real-boundary check (plan v0.8.0): the installed app reads its bundled library through the
 * device asset manager, then the same binary accepts a synthetic multi-region catalog and a later revision that adds a
 * provider it has never seen, and rejects a malformed revision while keeping the previous one. All records are synthetic.
 */
@RunWith(AndroidJUnit4::class)
class CardLibraryDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun fixture(name: String) = instrumentation.context.assets.open("card-library/$name").bufferedReader().use { it.readText() }

    @Test
    fun theInstalledAppReadsItsBundledLibraryOnTheDevice() {
        val app = instrumentation.targetContext
        val library = CardLibraryStore.bundled {
            app.assets.open(CardLibraryLoader.ASSET).bufferedReader().use { it.readText() }
        }.current
        assertTrue(library.revision >= 1)
        CardProducts.all.forEach { assertNotNull(it.name, library.productForLegacy(it)) }
    }

    @Test
    fun theSameBinaryAddsAnUnseenProviderAsDataAndKeepsItThroughAMalformedUpdate() {
        val store = CardLibraryStore()
        assertTrue(store.offer(fixture("synthetic-providers.json")) is CardLibraryLoad.Loaded)
        assertNull(store.current.institution("au.wattle"))

        assertTrue(store.offer(fixture("synthetic-new-provider.json")) is CardLibraryLoad.Loaded)
        val added = store.current
        val wattle = added.product("au.wattle.everyday")!!
        assertEquals(BigDecimal("2"), wattle.rules.single { it.category == "groceries" }.rate)
        assertEquals(setOf("US", "CA", "GB", "AU"), added.institutions.map { it.country }.toSet())
        val caps = RewardRules.capabilities(added, added.institution("au.wattle")!!, StaticCatalogRepository(), setOf("amex", "chase"))
        assertEquals(CapabilityState.AVAILABLE, caps.catalog)
        assertEquals(CapabilityState.NOT_AVAILABLE, caps.balance)

        val rejected = store.offer(fixture("synthetic-malformed.json"))
        assertTrue(rejected is CardLibraryLoad.Rejected)
        assertSame(added, store.current)
    }
}
