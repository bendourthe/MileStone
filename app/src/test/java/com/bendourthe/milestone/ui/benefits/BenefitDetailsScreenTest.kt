package com.bendourthe.milestone.ui.benefits

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.CardDraft
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.assignBenefitKeys
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** "Load terms now" on the benefit details screen (v0.10.0 Phase 5): its loading, failure and success states. */
@RunWith(AndroidJUnit4::class)
class BenefitDetailsScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val now = LocalDate.of(2026, 12, 17).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val key = CardKey("amex", "71008")
    private val cards = FakeCards()
    private val accounts = FakeAccounts()
    private val benefitKey by lazy {
        runBlocking {
            accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
            cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)
            val rows = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "Hotel Credit", 0, 20_000, 20_000, "Annual", false)))
            cards.applyCardBenefits(key, rows, now)
            rows.single().stableKey
        }
    }

    @Test fun loadTermsNowShowsLoadingThenFailureThenTheTerms() {
        val viewModel = BenefitsViewModel(cards, StaticCatalogRepository(), accounts, { now }, ZoneOffset.UTC, Locale.US)
        var loading by mutableStateOf(false)
        var requests = 0
        val opened = benefitKey
        rule.setContent {
            MileStoneTheme {
                BenefitDetailsScreen(viewModel, key, opened, onBack = {}, onLoadTerms = { requests++ }, loadingTerms = loading)
            }
        }
        rule.onNodeWithTag("benefitTerms").performScrollTo().assertTextEquals("Terms not read yet")
        rule.onNodeWithTag("loadTerms").performScrollTo().performClick()
        assertEquals(1, requests)
        rule.onNodeWithTag("benefitTermsFailed").assertDoesNotExist()

        loading = true
        rule.onNodeWithTag("benefitTermsLoading").performScrollTo().assertExists()
        loading = false
        rule.onNodeWithTag("benefitTermsFailed").performScrollTo().assertExists()
        rule.onNodeWithTag("loadTerms").assertExists()

        rule.onNodeWithTag("loadTerms").performScrollTo().performClick()
        loading = true
        runBlocking { cards.applyTerms(key, mapOf("hotel" to "Synthetic hotel terms"), now) }
        loading = false
        rule.onNodeWithTag("benefitTerms").performScrollTo().assertTextEquals("Synthetic hotel terms")
        rule.onNodeWithTag("benefitTermsRead").assertTextEquals("Details read Dec 17, 2026")
        rule.onNodeWithTag("loadTerms").assertDoesNotExist()
        rule.onNodeWithTag("benefitTermsFailed").assertDoesNotExist()
    }

}
