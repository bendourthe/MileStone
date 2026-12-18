package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AmexOffersPageReaderTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)

    @Test fun readsOnlyTheSelectedCardsConfirmedMerchantRows() = runBlocking {
        val page = "https://global.americanexpress.com/offers/enrolled"
        val html = """
            <div data-testid="simple_switcher_selected_option_display" aria-label="Example Card 12345">
              <span data-testid="simple_switcher_display_name" style="display:none">Example Card</span>
              <span data-testid="simple_switcher_display_number_val">&bull;&bull;&bull; 12345</span>
            </div>
            <section data-testid="addedToCardViewAllContainer"><div>
              <button data-testid="merchantOfferDetailsLink">Details</button>
              <span data-testid="merchantOfferSuccessIcon">Added</span>
            </div></section>
            <script>
              let cursor = {};
              document.querySelector('button')['__reactFiber' + String.fromCharCode(36) + 'fixture'] = cursor;
              for (let depth = 1; depth <= 7; depth++) {
                  cursor.return = {};
                  cursor = cursor.return;
                  if (depth === 5) cursor.key = 'fixture-id';
                  if (depth === 7) cursor.memoizedProps = {offersList: [{
                      offerId: 'fixture-id', offerType: 'MERCHANT', title: 'Fixture merchant',
                      enrollmentDetails: {status: 'ENROLLED'},
                      terms: {expandLabel: 'Terms', details: ['Use the card <b>once</b>.', 'Offer ends 1/31.']}
                  }]};
              }
            </script>
        """.trimIndent()
        val loaded = CountDownLatch(1)
        lateinit var view: WebView
        activity.scenario.onActivity { host ->
            view = WebView(host)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { loaded.countDown() }
            }
            host.setContentView(view)
            view.loadDataWithBaseURL(page, html, "text/html", "UTF-8", page)
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            val reader = AmexOffersPageReader(view) { 1L }
            val card = requireNotNull(reader.selected())
            assertEquals("Example Card", card.product)
            val enrolled = requireNotNull(reader.added(card)).single()
            assertEquals("fixture-id", enrolled.id)
            assertEquals("Fixture merchant", enrolled.title)
            // Amex keeps terms in terms.details (owner's log, 2026-12-18); markup becomes plain text.
            assertEquals("Use the card once.\nOffer ends 1/31.", enrolled.terms)
            activity.scenario.onActivity { view.evaluateJavascript("document.querySelector('section').replaceChildren()", null) }
            assertNull(reader.added(card))
            activity.scenario.onActivity {
                view.evaluateJavascript("""document.querySelector('section').innerHTML = '<p>No offers added to this card.</p>'""", null)
            }
            assertTrue(requireNotNull(reader.added(card)).isEmpty())
            assertNull(reader.added(AmexOffersPageReader.Card("Other", "99999", "Other 99999")))
        } finally {
            activity.scenario.onActivity { host ->
                host.setContentView(android.widget.FrameLayout(host))
                view.destroy()
            }
        }
    }

    @Test fun readsEligibleRouteWithQueryAndShiftedFiberDepth() = runBlocking {
        val page = "https://global.americanexpress.com/offers/eligible?inav=menu"
        val html = """
            <div data-testid="simple_switcher_selected_option_display" aria-label="Example Card 12345">
              <span data-testid="simple_switcher_display_name">Example Card</span>
              <span data-testid="simple_switcher_display_number_val">&bull;&bull;&bull;&bull;&bull; 12345</span>
            </div>
            <main>
              <button data-testid="merchantOfferListAddButton">+</button>
            </main>
            <script>
              const row = {
                offerId: 'shifted-id', offerType: 'MERCHANT', title: 'Shifted depth merchant',
                enrollmentDetails: {status: 'NOT_ENROLLED'}
              };
              const props = {offersList: [row], totalOffers: 1};
              let cursor = {};
              document.querySelector('button')['__reactFiber' + String.fromCharCode(36) + 'fixture'] = cursor;
              for (let depth = 1; depth <= 10; depth++) {
                  cursor.return = {};
                  cursor = cursor.return;
                  if (depth === 6) cursor.memoizedProps = {offer: row};
                  if (depth === 10) cursor.memoizedProps = props;
              }
            </script>
        """.trimIndent()
        val loaded = CountDownLatch(1)
        lateinit var view: WebView
        activity.scenario.onActivity { host ->
            view = WebView(host)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { loaded.countDown() }
            }
            host.setContentView(view)
            view.loadDataWithBaseURL(page, html, "text/html", "UTF-8", page)
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            val reader = AmexOffersPageReader(view) { 1L }
            val card = requireNotNull(reader.selected())
            assertEquals("12345", card.ending)
            val available = requireNotNull(reader.available(card))
            assertTrue(available.complete)
            assertTrue(available.countedAll)
            assertEquals("shifted-id", available.rows.single().id)
        } finally {
            activity.scenario.onActivity { host ->
                host.setContentView(android.widget.FrameLayout(host))
                view.destroy()
            }
        }
    }
}
