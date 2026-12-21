package com.bendourthe.milestone.sync.webview

import android.content.Context
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bendourthe.milestone.ui.offers.OfferTile
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.ProgramOffersSource
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BindingHasher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AmexOffersImportTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val activity get() = compose.activityRule

    @Test fun signedInPageReachesDashboardStoreThroughProgramReader() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
            RoomCardRepository(db).addConnection(Connection("amex", "amex", CardSegment.PERSONAL, 0, 1))
            val product = "Hilton Honors American Express Aspire Card"
            val card = CardKey("amex", "12345")
            db.cardDao().upsertCard(CardEntity("amex", card.cardId, card.cardId, product, 0, 1, null))
            val secondProduct = "Hilton Honors American Express Surpass Card"
            val second = CardKey("amex", "23456")
            db.cardDao().upsertCard(CardEntity("amex", second.cardId, second.cardId, secondProduct, 1, 1, null))
            val testRun = java.util.UUID.randomUUID().toString()
            val fixture = """
                <button role="combobox" data-testid="simple_switcher_combobox" aria-expanded="false">Cards</button>
                <div role="listbox" data-testid="simple_switcher_listbox" hidden>
                  <div data-testid="simple_switcher_list_options_product_group"></div>
                </div>
                <div data-testid="simple_switcher_selected_option_display" aria-label="Fixture product">
                  <span data-testid="simple_switcher_display_name">$product</span>
                  <span data-testid="simple_switcher_display_number_val">12345</span>
                </div>
                <section data-testid="addedToCardViewAllContainer"><div>
                  <button data-testid="merchantOfferDetailsLink">Details</button>
                  <span data-testid="merchantOfferSuccessIcon">Added</span>
                </div></section>
                <script>
                  const products = [['$product','12345'],['$secondProduct','23456']];
                  const current = Number(sessionStorage.getItem('fixture-card') || 0);
                  const selector = document.querySelector('[data-testid=simple_switcher_selected_option_display]');
                  const menu = document.querySelector('[role=listbox]');
                  const combo = document.querySelector('[role=combobox]');
                  function identify(el, index) {
                    const [name, ending] = products[index];
                    el.setAttribute('aria-label', name + ' ending ' + ending);
                    el.querySelector('[data-testid=simple_switcher_display_name]').textContent = name;
                    el.querySelector('[data-testid=simple_switcher_display_number_val]').textContent = '\u2022\u2022\u2022 ' + ending;
                  }
                  identify(selector, current);
                  combo.onclick = () => { menu.hidden = false; combo.setAttribute('aria-expanded','true'); };
                  products.forEach((p, i) => {
                    const option = document.createElement('div');
                    option.setAttribute('role','option');
                    option.setAttribute('aria-selected', String(current === i));
                    option.innerHTML = selector.innerHTML;
                    identify(option, i);
                    option.onclick = () => {
                      sessionStorage.setItem('fixture-card', String(i));
                      identify(selector, i);
                      menu.hidden = true;
                      combo.setAttribute('aria-expanded','false');
                      // The old list remains visible until the next document loads.
                    };
                    menu.firstElementChild.appendChild(option);
                  });
                  const available = location.pathname === '/offers';
                  const key = id => '$testRun-' + id;
                  const rows = [];
                  const props = {offersList:rows};
                  const container = document.querySelector('section');
                  container.replaceChildren();
                  function render(id, title, enrolled) {
                    if (available === enrolled) return;
                    const row = {offerId:id, offerType:'MERCHANT', title, merchantName:'Example shop',
                      description:'Qualifying purchase', terms:{text:'One enrollment per member.'},
                      enrollmentDetails:{status:enrolled ? 'ENROLLED' : 'NOT_ENROLLED'}};
                    rows.push(row);
                    const tile = document.createElement('div');
                    tile.innerHTML = enrolled
                      ? '<button data-testid="merchantOfferDetailsLink">Details</button><span data-testid="merchantOfferSuccessIcon">Added</span>'
                      : '<button data-testid="merchantOfferListAddButton">+</button>';
                    const button = tile.querySelector('button');
                    if (!enrolled) button.onclick = () => {
                      if (localStorage.getItem(key(id)) !== null) throw Error('Duplicate enrollment');
                      localStorage.setItem(key(id), String(current));
                      row.enrollmentDetails.status = 'ENROLLED';
                      button.remove();
                    };
                    let cursor = {};
                    button['__reactFiber' + String.fromCharCode(36) + 'fixture'] = cursor;
                    for (let depth = 1; depth <= 7; depth++) {
                      cursor.return = {}; cursor = cursor.return;
                      if (depth === 5) cursor.key = id;
                      if (depth === 7) cursor.memoizedProps = props;
                    }
                    container.appendChild(tile);
                  }
                  render('fixture','Example merchant ' + current,true);
                  // A reused issuer ID with contradictory titles must never become a shared enrollment choice.
                  render('conflicting','Different promotion ' + current,false);
                  for (const [id,title] of [['shared','Shared merchant'],['unique','Unique merchant']]) {
                    if (id === 'unique' && current !== 1) continue;
                    const owner = localStorage.getItem(key(id));
                    if (owner === null || owner === String(current)) render(id,title,owner !== null);
                  }
                  if (available) rows.push({offerId:'promo',offerType:'CARD'});
                  if (current === 0) props.totalOffers = rows.length;
                </script>
            """.trimIndent()
            val host = object : WebViewHost {
                override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
                    lateinit var view: WebView
                    activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
                    try { block(view) } finally {
                        activity.scenario.onActivity { owner -> owner.setContentView(FrameLayout(owner)); view.destroy() }
                    }
                }
            }
            val store = RoomOffersRepository(db)
            val stages = mutableListOf<String>()
            val requests = java.util.concurrent.atomic.AtomicInteger()
            val profiles = WebViewProfileBackend()
            val keys = { BindingHasher(ByteArray(32) { 2 }) }
            val intercept: (android.webkit.WebResourceRequest) -> WebResourceResponse = { request ->
                    if (request.isForMainFrame) requests.incrementAndGet()
                    val body = when {
                        !request.isForMainFrame -> ""
                        request.url.path == "/offers/enrolled" -> fixture
                        request.url.path == "/offers" -> fixture
                        else -> ""
                    }
                    WebResourceResponse("text/html", "UTF-8", body.byteInputStream())
            }
            val source = AmexOffersSource(profiles, { true }, RoomOfferCardLinkRepository(db), store, keys,
                intercept = intercept, onStage = stages::add)
            val reads = mutableListOf<OfferRead>()
            ProgramOffersSource(mapOf("amex" to source)).readWithStoredResults(
                requireNotNull(StaticCatalogRepository().program("amex")), host, 60_000, reads::add)
            assertEquals("Stages=$stages main documents=$requests", 4, reads.size)
            assertEquals(listOf(card, card, second, second), reads.map { it.card })
            assertEquals(listOf(1, 3, 1, 4), reads.map { it.offers.size })
            val rows = store.observeOffers(setOf(card)).first().getValue(card).offers.filter { it.isCurrentAdded() }
            assertEquals(listOf("Example merchant 0"), rows.map { it.title })
            val secondRows = store.observeOffers(second).first().offers
            assertEquals("Example merchant 1", secondRows.single { it.isCurrentAdded() }.title)
            assertEquals(3, secondRows.count { it.enrollment == OfferEnrollment.NOT_ADDED })
            val choices = AmexEnrollmentChoices()
            val ledger = RoomOfferActionLedger(db)
            val enroll = AmexOffersEnrollment(source, profiles, ledger, store, choices, keys,
                { true }, { listOf(second, card) }, intercept)
            // A previous process stopped after recording dispatch. The issuer still shows this offer's Add button.
            val earlier = reads.last { it.card == second }
            ledger.enqueueRead(earlier)
            val uniqueId = keys().hash("amex:offer", "unique")
            val interrupted = ledger.observeCardWork(second).first().single { it.target.key.offerId == uniqueId }
            val request = "r_" + "a".repeat(32)
            val rule = OfferRestriction.Exclusive(keys().hash("amex:offer-member", "amex"), uniqueId, true,
                setOf(earlier.source.accountHash), selectedCard = earlier.source.accountHash)
            val attemptedAt = System.currentTimeMillis()
            assertTrue(ledger.reserve(interrupted.id, request, rule, attemptedAt) is OfferReservation.Reserved)
            assertTrue(ledger.markAttempted(interrupted.id, request, ledger.controls(second).revision, attemptedAt))
            ledger.markUnknown(interrupted.id, request, attemptedAt)
            source.read(requireNotNull(StaticCatalogRepository().program("amex")), host, 60_000)
            val recovery = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(0, recovery.confirmed)
            assertEquals(OfferActionState.FAILED, ledger.observeCardWork(second).first().single { it.id == interrupted.id }.state)
            source.readWithStoredResults(requireNotNull(StaticCatalogRepository().program("amex")), host, 60_000, reads::add)
            val firstPass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(1, firstPass.confirmed)
            assertEquals(second, firstPass.confirmations.single().card)
            val newlyAdded = store.observeOffers(second).first().offers.single { it.title == "Unique merchant" }
            assertEquals("Example shop", newlyAdded.merchant)
            assertEquals("Qualifying purchase", newlyAdded.description)
            assertEquals("One enrollment per member.", newlyAdded.terms)
            assertEquals(setOf("Example merchant 1", "Unique merchant"),
                store.observeOffers(second).first().offers.filter { it.isCurrentAdded() }.map { it.title }.toSet())
            val choice = choices.waiting.value.single()
            assertEquals("Shared merchant", choice.title)
            assertEquals(second, choice.cards.first().key)
            assertTrue(choices.choose(choice, choice.cards.last(), false))
            // Seed the same absence on both cards. Amex sends no total (owner report 2026-12-19, 73c6fe1): a list with no
            // further page whose rows all match a visible marker is whole, so each card drops the withdrawn offer.
            val withdrawnId = keys().hash("amex:offer", "withdrawn")
            for (previous in reads.groupBy { it.card }.values.map { it.last() }) {
                val absent = previous.offers.first().copy(id = withdrawnId)
                assertEquals(OfferWrite.APPLIED, store.applyRead(OfferRead(previous.source, previous.card,
                    previous.generation, System.currentTimeMillis(), OfferReadStatus.PARTIAL, listOf(absent))))
            }
            source.read(requireNotNull(StaticCatalogRepository().program("amex")), host, 60_000)
            assertEquals(OfferPresence.NO_LONGER_LISTED,
                store.observeOffers(card).first().offers.single { it.id == withdrawnId }.presence)
            assertEquals(OfferPresence.NO_LONGER_LISTED,
                store.observeOffers(second).first().offers.single { it.id == withdrawnId }.presence)
            val secondPass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(1, secondPass.confirmed)
            assertEquals(card, secondPass.confirmations.single().card)
            assertEquals(setOf("Example merchant 0", "Shared merchant"),
                store.observeOffers(card).first().offers.filter { it.isCurrentAdded() }.map { it.title }.toSet())
            choices.publish(listOf(AmexEnrollmentChoices.Choice("another-offer", "Another merchant", choice.cards)))
            assertTrue(choices.waiting.value.isNotEmpty())
            val unverified = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(0, unverified.confirmed)
            assertTrue(choices.waiting.value.isEmpty())

            val savedCard = Card("amex", second.cardId, secondProduct, 0, 1, null)
            val program = StaticCatalogRepository().program("amex")
            var opened = false
            activity.scenario.onActivity { owner ->
                owner.setContent {
                    MaterialTheme { OfferTile(newlyAdded, program, savedCard, secondProduct) { opened = true } }
                }
            }
            compose.onNodeWithText("Example shop").assertIsDisplayed().performClick()
            compose.runOnIdle { assertTrue("A tap opens the offer's details screen", opened) }
            // The details screen shows these imported texts (OffersNavigationTest covers the screen).
            val imported = listOfNotNull(newlyAdded.title, newlyAdded.description, newlyAdded.terms).joinToString("\n")
            assertTrue("Qualifying purchase" in imported)
            assertTrue("One enrollment per member." in imported)
        } finally { db.close() }
    }

    @Test fun cardOneDelayedLoadAndAsyncMultiOfferEnrollmentConfirmsAllSelectedOffers() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
            RoomCardRepository(db).addConnection(Connection("amex", "amex", CardSegment.PERSONAL, 0, 1))
            val firstProduct = "Platinum Card"
            val first = CardKey("amex", "11111")
            db.cardDao().upsertCard(CardEntity("amex", first.cardId, first.cardId, firstProduct, 0, 1, null))
            val secondProduct = "Hilton Honors American Express Aspire Card"
            val second = CardKey("amex", "22222")
            db.cardDao().upsertCard(CardEntity("amex", second.cardId, second.cardId, secondProduct, 1, 1, null))
            val testRun = java.util.UUID.randomUUID().toString()
            val fixture = """
                <button role="combobox" data-testid="simple_switcher_combobox" aria-expanded="false">Cards</button>
                <div role="listbox" data-testid="simple_switcher_listbox" hidden>
                  <div data-testid="simple_switcher_list_options_product_group"></div>
                </div>
                <div data-testid="simple_switcher_selected_option_display" aria-label="Fixture product">
                  <span data-testid="simple_switcher_display_name">$firstProduct</span>
                  <span data-testid="simple_switcher_display_number_val">11111</span>
                </div>
                <section data-testid="addedToCardViewAllContainer"></section>
                <script>
                  const products = [['$firstProduct','11111'],['$secondProduct','22222']];
                  const current = Number(sessionStorage.getItem('fixture-async-card') || 0);
                  const selector = document.querySelector('[data-testid=simple_switcher_selected_option_display]');
                  const menu = document.querySelector('[role=listbox]');
                  const combo = document.querySelector('[role=combobox]');
                  function identify(el, index) {
                    const [name, ending] = products[index];
                    el.setAttribute('aria-label', name + ' ending ' + ending);
                    el.querySelector('[data-testid=simple_switcher_display_name]').textContent = name;
                    el.querySelector('[data-testid=simple_switcher_display_number_val]').textContent = '\u2022\u2022\u2022 ' + ending;
                  }
                  identify(selector, current);
                  combo.onclick = () => { menu.hidden = false; combo.setAttribute('aria-expanded','true'); };
                  products.forEach((p, i) => {
                    const option = document.createElement('div');
                    option.setAttribute('role','option');
                    option.setAttribute('aria-selected', String(current === i));
                    option.innerHTML = selector.innerHTML;
                    identify(option, i);
                    option.onclick = () => {
                      sessionStorage.setItem('fixture-async-card', String(i));
                      identify(selector, i);
                      menu.hidden = true;
                      combo.setAttribute('aria-expanded','false');
                    };
                    menu.firstElementChild.appendChild(option);
                  });
                  const available = location.pathname === '/offers';
                  const key = id => '$testRun-' + id;
                  const container = document.querySelector('section');
                  function mountOffers() {
                    const rows = [];
                    const props = {offersList:rows};
                    container.replaceChildren();
                    function render(id, title, enrolled) {
                      if (available === enrolled) return;
                      const row = {offerId:id, offerType:'MERCHANT', title, merchantName:title,
                        description:'Qualifying purchase', terms:{text:'One enrollment per member.'},
                        enrollmentDetails:{status:enrolled ? 'ENROLLED' : 'NOT_ENROLLED'}};
                      rows.push(row);
                      const tile = document.createElement('div');
                      tile.innerHTML = enrolled
                        ? '<button data-testid="merchantOfferDetailsLink">Details</button><span data-testid="merchantOfferSuccessIcon">Added</span>'
                        : '<button data-testid="merchantOfferListAddButton">+</button>';
                      const button = tile.querySelector('button');
                      if (!enrolled) button.onclick = () => {
                        button.disabled = true;
                        setTimeout(() => {
                          localStorage.setItem(key(id), String(current));
                          // Simulate stale parent offersList on shared-2 so reload recovery is exercised too.
                          if (id !== 'shared-2') row.enrollmentDetails.status = 'ENROLLED';
                          button.remove();
                        }, 250);
                      };
                      let cursor = {};
                      button['__reactFiber' + String.fromCharCode(36) + 'fixture'] = cursor;
                      for (let depth = 1; depth <= 7; depth++) {
                        cursor.return = {}; cursor = cursor.return;
                        if (depth === 5) cursor.key = id;
                        if (depth === 7) cursor.memoizedProps = props;
                      }
                      container.appendChild(tile);
                    }
                    render('base-' + current, 'Base merchant ' + current, true);
                    for (const [id, title] of [['shared-1','Alpha Shop'],['shared-2','Beta Shop'],['shared-3','Gamma Shop']]) {
                      const owner = localStorage.getItem(key(id));
                      if (owner === null || owner === String(current)) render(id, title, owner !== null);
                    }
                  }
                  if (available) setTimeout(mountOffers, 350);
                  else mountOffers();
                </script>
            """.trimIndent()
            val host = object : WebViewHost {
                override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
                    lateinit var view: WebView
                    activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
                    try { block(view) } finally {
                        activity.scenario.onActivity { owner -> owner.setContentView(FrameLayout(owner)); view.destroy() }
                    }
                }
            }
            val store = RoomOffersRepository(db)
            val profiles = WebViewProfileBackend()
            val keys = { BindingHasher(ByteArray(32) { 3 }) }
            val intercept: (android.webkit.WebResourceRequest) -> WebResourceResponse = { request ->
                val body = when {
                    !request.isForMainFrame -> ""
                    request.url.path == "/offers/enrolled" || request.url.path == "/offers" -> fixture
                    else -> ""
                }
                WebResourceResponse("text/html", "UTF-8", body.byteInputStream())
            }
            val source = AmexOffersSource(profiles, { true }, RoomOfferCardLinkRepository(db), store, keys, intercept = intercept)
            val choices = AmexEnrollmentChoices()
            val ledger = RoomOfferActionLedger(db)
            val enroll = AmexOffersEnrollment(source, profiles, ledger, store, choices, keys,
                { true }, { listOf(first, second) }, intercept)
            val program = requireNotNull(StaticCatalogRepository().program("amex"))
            source.read(program, host, 60_000)
            val firstPass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(0, firstPass.confirmed)
            assertEquals(3, choices.waiting.value.size)
            val firstChoice = choices.waiting.value.first()
            val platinumOption = firstChoice.cards.single { it.key == first }
            assertTrue(choices.choose(firstChoice, platinumOption, true))
            assertTrue(choices.waiting.value.isEmpty())

            source.read(program, host, 60_000)
            val secondPass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(3, secondPass.confirmed)
            assertEquals(setOf("Base merchant 0", "Alpha Shop", "Beta Shop", "Gamma Shop"),
                store.observeOffers(first).first().offers.filter { it.isCurrentAdded() }.map { it.title }.toSet())
        } finally { db.close() }
    }

    @Test fun emptyToEmptySpaCardsWithPromoTilesCompleteInventoryForThirdCard() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
            RoomCardRepository(db).addConnection(Connection("amex", "amex", CardSegment.PERSONAL, 0, 1))
            val p0 = "Platinum Card"
            val c0 = CardKey("amex", "11111")
            db.cardDao().upsertCard(CardEntity("amex", c0.cardId, c0.cardId, p0, 0, 1, null))
            val p1 = "Hilton Honors American Express Aspire Card"
            val c1 = CardKey("amex", "22222")
            db.cardDao().upsertCard(CardEntity("amex", c1.cardId, c1.cardId, p1, 1, 1, null))
            val p2 = "The Business Platinum Card"
            val c2 = CardKey("amex", "33333")
            db.cardDao().upsertCard(CardEntity("amex", c2.cardId, c2.cardId, p2, 2, 1, null))
            val testRun = java.util.UUID.randomUUID().toString()
            val fixture = """
                <button role="combobox" data-testid="simple_switcher_combobox" aria-expanded="false">Cards</button>
                <div role="listbox" data-testid="simple_switcher_listbox" hidden>
                  <div data-testid="simple_switcher_list_options_product_group"></div>
                </div>
                <div data-testid="simple_switcher_selected_option_display" aria-label="Fixture product">
                  <span data-testid="simple_switcher_display_name">$p0</span>
                  <span data-testid="simple_switcher_display_number_val">11111</span>
                </div>
                <main>
                  <section data-testid="addedToCardViewAllContainer"></section>
                </main>
                <script>
                  const products = [['$p0','11111'],['$p1','22222'],['$p2','33333']];
                  let current = 0;
                  const selector = document.querySelector('[data-testid=simple_switcher_selected_option_display]');
                  const menu = document.querySelector('[role=listbox]');
                  const combo = document.querySelector('[role=combobox]');
                  const container = document.querySelector('section');
                  const available = location.pathname === '/offers';
                  const key = id => '$testRun-' + id;
                  function identify(el, index) {
                    const [name, ending] = products[index];
                    el.setAttribute('aria-label', name + ' ending ' + ending);
                    el.querySelector('[data-testid=simple_switcher_display_name]').textContent = name;
                    el.querySelector('[data-testid=simple_switcher_display_number_val]').textContent = '\u2022\u2022\u2022 ' + ending;
                  }
                  function mountCard(index) {
                    const rows = [];
                    const props = {offersList:rows};
                    container.replaceChildren();
                    if (!available) {
                      const base = {offerId:'base-' + index, offerType:'MERCHANT', title:'Base ' + index,
                        merchantName:'Base ' + index, enrollmentDetails:{status:'ENROLLED'}};
                      rows.push(base);
                      if (index === 2 && localStorage.getItem(key('biz-only')) === '2') {
                        rows.push({offerId:'biz-only', offerType:'MERCHANT', title:'Biz Exclusive',
                          merchantName:'Biz Exclusive', enrollmentDetails:{status:'ENROLLED'}});
                      }
                      for (const r of rows) {
                        const tile = document.createElement('div');
                        tile.innerHTML = '<button data-testid="merchantOfferDetailsLink">Details</button><span data-testid="merchantOfferSuccessIcon">Added</span>';
                        const btn = tile.querySelector('button');
                        let c = {}; btn['__reactFiber' + String.fromCharCode(36) + 'fixture'] = c;
                        for (let d = 1; d <= 7; d++) { c.return = {}; c = c.return; if (d === 5) c.key = r.offerId; if (d === 7) c.memoizedProps = props; }
                        container.appendChild(tile);
                      }
                      return;
                    }
                    // Cards 0 and 1 have 0 merchant offers: Card 0 has only a CARD promo tile, Card 1 has empty-state text.
                    if (index === 0) {
                      rows.push({offerId:'promo-0', offerType:'CARD', title:'Refer a friend'});
                      const promo = document.createElement('div');
                      promo.setAttribute('data-testid', 'cardOfferPromoTile');
                      promo.textContent = 'Refer a friend';
                      let c = {}; promo['__reactFiber' + String.fromCharCode(36) + 'fixture'] = c;
                      for (let d = 1; d <= 7; d++) { c.return = {}; c = c.return; if (d === 7) c.memoizedProps = props; }
                      container.appendChild(promo);
                    } else if (index === 1) {
                      container.innerHTML = '<p>You have no available offers right now. Check back soon for new offers.</p>';
                    } else if (localStorage.getItem(key('biz-only')) === null) {
                      const row = {offerId:'biz-only', offerType:'MERCHANT', title:'Biz Exclusive',
                        merchantName:'Biz Exclusive', enrollmentDetails:{status:'NOT_ENROLLED'}};
                      rows.push(row);
                      const tile = document.createElement('div');
                      tile.innerHTML = '<button data-testid="merchantOfferListAddButton">+</button>';
                      const btn = tile.querySelector('button');
                      btn.onclick = () => {
                        localStorage.setItem(key('biz-only'), '2');
                        row.enrollmentDetails.status = 'ENROLLED';
                        btn.remove();
                      };
                      let c = {}; btn['__reactFiber' + String.fromCharCode(36) + 'fixture'] = c;
                      for (let d = 1; d <= 7; d++) { c.return = {}; c = c.return; if (d === 5) c.key = row.offerId; if (d === 7) c.memoizedProps = props; }
                      container.appendChild(tile);
                    } else {
                      container.innerHTML = '<p>No offers available</p>';
                    }
                  }
                  identify(selector, current);
                  mountCard(current);
                  combo.onclick = () => { menu.hidden = false; combo.setAttribute('aria-expanded','true'); };
                  products.forEach((p, i) => {
                    const option = document.createElement('div');
                    option.setAttribute('role','option');
                    option.setAttribute('aria-selected', String(current === i));
                    option.innerHTML = selector.innerHTML;
                    identify(option, i);
                    option.onclick = () => {
                      current = i;
                      identify(selector, i);
                      menu.hidden = true;
                      combo.setAttribute('aria-expanded','false');
                      setTimeout(() => mountCard(i), 120);
                    };
                    menu.firstElementChild.appendChild(option);
                  });
                </script>
            """.trimIndent()
            val host = object : WebViewHost {
                override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
                    lateinit var view: WebView
                    activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
                    try { block(view) } finally {
                        activity.scenario.onActivity { owner -> owner.setContentView(FrameLayout(owner)); view.destroy() }
                    }
                }
            }
            val store = RoomOffersRepository(db)
            val profiles = WebViewProfileBackend()
            val keys = { BindingHasher(ByteArray(32) { 4 }) }
            val intercept: (android.webkit.WebResourceRequest) -> WebResourceResponse = { request ->
                val body = when {
                    !request.isForMainFrame -> ""
                    request.url.path == "/offers/enrolled" || request.url.path == "/offers" -> fixture
                    else -> ""
                }
                WebResourceResponse("text/html", "UTF-8", body.byteInputStream())
            }
            val source = AmexOffersSource(profiles, { true }, RoomOfferCardLinkRepository(db), store, keys, intercept = intercept)
            val choices = AmexEnrollmentChoices()
            val ledger = RoomOfferActionLedger(db)
            val enroll = AmexOffersEnrollment(source, profiles, ledger, store, choices, keys,
                { true }, { listOf(c0, c1, c2) }, intercept)
            val program = requireNotNull(StaticCatalogRepository().program("amex"))
            source.read(program, host, 60_000)
            val pass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(1, pass.confirmed)
            assertEquals(setOf("Base 2", "Biz Exclusive"),
                store.observeOffers(c2).first().offers.filter { it.isCurrentAdded() }.map { it.title }.toSet())
        } finally { db.close() }
    }

    @Test fun offerAlreadyAddedOnPersonalCardStillListedOnBusinessCardsIsTreatedAsClaimed() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
            RoomCardRepository(db).addConnection(Connection("amex", "amex", CardSegment.PERSONAL, 0, 1))
            val p0 = "Platinum Card"
            val c0 = CardKey("amex", "11111")
            db.cardDao().upsertCard(CardEntity("amex", c0.cardId, c0.cardId, p0, 0, 1, null))
            val p1 = "The Business Platinum Card"
            val c1 = CardKey("amex", "22222")
            db.cardDao().upsertCard(CardEntity("amex", c1.cardId, c1.cardId, p1, 1, 1, null))
            val p2 = "Delta SkyMiles Gold Business American Express Card"
            val c2 = CardKey("amex", "33333")
            db.cardDao().upsertCard(CardEntity("amex", c2.cardId, c2.cardId, p2, 2, 1, null))
            val testRun = java.util.UUID.randomUUID().toString()
            val fixture = """
                <button role="combobox" data-testid="simple_switcher_combobox" aria-expanded="false">Cards</button>
                <div role="listbox" data-testid="simple_switcher_listbox" hidden>
                  <div data-testid="simple_switcher_list_options_product_group"></div>
                </div>
                <div data-testid="simple_switcher_selected_option_display" aria-label="Fixture product">
                  <span data-testid="simple_switcher_display_name">$p0</span>
                  <span data-testid="simple_switcher_display_number_val">11111</span>
                </div>
                <main>
                  <section data-testid="addedToCardViewAllContainer"></section>
                </main>
                <script>
                  const products = [['$p0','11111'],['$p1','22222'],['$p2','33333']];
                  let current = 0;
                  const selector = document.querySelector('[data-testid=simple_switcher_selected_option_display]');
                  const menu = document.querySelector('[role=listbox]');
                  const combo = document.querySelector('[role=combobox]');
                  const container = document.querySelector('section');
                  const available = location.pathname === '/offers';
                  const bizKey = '$testRun-biz-owner';
                  function identify(el, index) {
                    const [name, ending] = products[index];
                    el.setAttribute('aria-label', name + ' ending ' + ending);
                    el.querySelector('[data-testid=simple_switcher_display_name]').textContent = name;
                    el.querySelector('[data-testid=simple_switcher_display_number_val]').textContent = '\u2022\u2022\u2022 ' + ending;
                  }
                  function mountCard(index) {
                    const rows = [];
                    const props = {offersList:rows};
                    container.replaceChildren();
                    const bizOwner = localStorage.getItem(bizKey);
                    function addRow(id, title, enrolled) {
                      const row = {offerId:id, offerType:'MERCHANT', title, merchantName:title,
                        enrollmentDetails:{status:enrolled ? 'ENROLLED' : 'NOT_ENROLLED'}};
                      rows.push(row);
                      const tile = document.createElement('div');
                      tile.innerHTML = enrolled
                        ? '<button data-testid="merchantOfferDetailsLink">Details</button><span data-testid="merchantOfferSuccessIcon">Added</span>'
                        : '<button data-testid="merchantOfferListAddButton">+</button>';
                      const btn = tile.querySelector('button');
                      if (!enrolled) btn.onclick = () => {
                        localStorage.setItem(bizKey, String(index));
                        row.enrollmentDetails.status = 'ENROLLED';
                        btn.remove();
                      };
                      let c = {}; btn['__reactFiber' + String.fromCharCode(36) + 'fixture'] = c;
                      for (let d = 1; d <= 7; d++) { c.return = {}; c = c.return; if (d === 5) c.key = id; if (d === 7) c.memoizedProps = props; }
                      container.appendChild(tile);
                    }
                    if (!available) {
                      addRow('base-' + index, 'Base ' + index, true);
                      if (index === 0 || bizOwner === String(index)) addRow('dual-wave', 'Dual Wave Offer', true);
                    } else if (index === 0 || bizOwner !== null) {
                      container.innerHTML = '<p>No offers available</p>';
                    } else {
                      addRow('dual-wave', 'Dual Wave Offer', false);
                    }
                  }
                  identify(selector, current);
                  mountCard(current);
                  combo.onclick = () => { menu.hidden = false; combo.setAttribute('aria-expanded','true'); };
                  products.forEach((p, i) => {
                    const option = document.createElement('div');
                    option.setAttribute('role','option');
                    option.setAttribute('aria-selected', String(current === i));
                    option.innerHTML = selector.innerHTML;
                    identify(option, i);
                    option.onclick = () => {
                      current = i;
                      identify(selector, i);
                      menu.hidden = true;
                      combo.setAttribute('aria-expanded','false');
                      setTimeout(() => mountCard(i), 80);
                    };
                    menu.firstElementChild.appendChild(option);
                  });
                </script>
            """.trimIndent()
            val host = object : WebViewHost {
                override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
                    lateinit var view: WebView
                    activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
                    try { block(view) } finally {
                        activity.scenario.onActivity { owner -> owner.setContentView(FrameLayout(owner)); view.destroy() }
                    }
                }
            }
            val store = RoomOffersRepository(db)
            val profiles = WebViewProfileBackend()
            val keys = { BindingHasher(ByteArray(32) { 5 }) }
            val intercept: (android.webkit.WebResourceRequest) -> WebResourceResponse = { request ->
                val body = when {
                    !request.isForMainFrame -> ""
                    request.url.path == "/offers/enrolled" || request.url.path == "/offers" -> fixture
                    else -> ""
                }
                WebResourceResponse("text/html", "UTF-8", body.byteInputStream())
            }
            val source = AmexOffersSource(profiles, { true }, RoomOfferCardLinkRepository(db), store, keys, intercept = intercept)
            val choices = AmexEnrollmentChoices()
            val ledger = RoomOfferActionLedger(db)
            val enroll = AmexOffersEnrollment(source, profiles, ledger, store, choices, keys,
                { true }, { listOf(c0, c1, c2) }, intercept)
            val program = requireNotNull(StaticCatalogRepository().program("amex"))
            source.read(program, host, 60_000)
            val pass = enroll.run(host, { true }) { _, _, _ -> }
            assertEquals(0, pass.confirmed)
            assertEquals(0, pass.pending)
            assertTrue(choices.waiting.value.isEmpty())
            assertEquals(setOf("Base 1"),
                store.observeOffers(c1).first().offers.filter { it.isCurrentAdded() }.map { it.title }.toSet())
        } finally { db.close() }
    }
}
