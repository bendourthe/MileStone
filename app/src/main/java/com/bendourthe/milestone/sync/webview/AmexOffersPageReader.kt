package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.domain.OfferActionTarget
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.OfferEligibility
import com.bendourthe.milestone.domain.OfferEnrollment
import com.bendourthe.milestone.domain.MerchantOffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Reads visible Offers pages within an already connected Amex WebView. */
internal class AmexOffersPageReader(private val view: WebView, private val generation: () -> Long) {
    class Card(val product: String, val ending: String, val label: String) {
        internal fun argument(): JSONObject = JSONObject()
            .put("product", product).put("ending", ending).put("label", label)
    }

    class Row(val id: String, val title: String, val expiration: String?, val merchant: String?,
        val description: String?, val terms: String?) {
        fun stored(card: CardKey, keys: BindingHasher, state: OfferEnrollment) =
            MerchantOffer(card, keys.hash("amex:offer", id), merchant ?: title.take(256), title, description,
                eligibility = if (state == OfferEnrollment.NOT_ADDED) OfferEligibility.ELIGIBLE else OfferEligibility.UNKNOWN,
                enrollment = state, expiryLabel = expiration, terms = terms,
                expiryEpochDay = AmexOffersSource.expiryDay(expiration), sourceFresh = true)
    }

    private fun asset(name: String): String = view.context.assets.open(name)
        .bufferedReader(Charsets.UTF_8).use { it.readText().trimEnd().removeSuffix(";") }

    private val picker by lazy { asset("amex-offers-picker.js") }
    private val offers by lazy { asset("amex-offers-document.js") }
    private var lastProbeEpoch = -1L
    private var nullPollsForEpoch = 0
    private var lastListProbeKey = ""
    private var listNullPolls = 0

    suspend fun selected(): Card? {
        val found = (evaluate(picker, "selected()") as? JSONObject)?.let(::card)
        if (found != null) return found
        val epoch = generation()
        if (epoch != lastProbeEpoch) {
            nullPollsForEpoch++
            if (nullPollsForEpoch >= 30) {
                lastProbeEpoch = epoch
                nullPollsForEpoch = 0
                logSelectedProbe()
            }
        }
        return null
    }

    private suspend fun logSelectedProbe() {
        val probe = """(() => {
            const vis = n => n.getClientRects().length > 0 && getComputedStyle(n).visibility === 'visible' && !n.closest('[hidden], [inert], [aria-hidden="true"]');
            const q = s => [...document.querySelectorAll(s)];
            const selRaw = q('[data-testid="simple_switcher_selected_option_display"]');
            const selVis = selRaw.filter(vis);
            const first = selVis[0] || selRaw[0] || null;
            const nameRaw = first ? [...first.querySelectorAll('[data-testid="simple_switcher_display_name"]')] : [];
            const numRaw = first ? [...first.querySelectorAll('[data-testid="simple_switcher_display_number_val"]')] : [];
            const digits = numRaw[0] ? (numRaw[0].textContent || '').replace(/\D/g, '') : '';
            const comboRaw = q('[data-testid="simple_switcher_combobox"]');
            return {
                path: location.pathname,
                ready: document.readyState,
                selRaw: selRaw.length,
                selVis: selVis.length,
                comboRaw: comboRaw.length,
                comboVis: comboRaw.filter(vis).length,
                nameRaw: nameRaw.length,
                nameVis: nameRaw.filter(vis).length,
                numRaw: numRaw.length,
                numVis: numRaw.filter(vis).length,
                digitsLen: digits.length,
                ariaLabel: Boolean(first && first.getAttribute('aria-label') && first.getAttribute('aria-label').trim()),
                addedScope: q('[data-testid="addedToCardViewAllContainer"]').length,
                details: q('[data-testid="merchantOfferDetailsLink"]').length,
                addBtns: q('[data-testid="merchantOfferListAddButton"]').length,
                pwInputs: q('input[type="password"]').length,
                bodyLen: (document.body && document.body.innerText || '').length,
                vw: window.innerWidth,
                vh: window.innerHeight
            };
        })()"""
        val info = evaluateRaw(probe) as? JSONObject ?: return
        DiagnosticLog.i("MileStoneOffers", "amex page probe: $info")
    }

    suspend fun openPicker(before: Card): Boolean =
        evaluate(picker, "openPicker(${JSONObject.quote(before.label)})") == true

    suspend fun options(): List<Card>? {
        val rows = evaluate(picker, "readOptions()") as? JSONArray ?: return null
        return List(rows.length()) { card(rows.optJSONObject(it) ?: return null) ?: return null }
    }

    suspend fun select(before: Card, target: Card): Boolean =
        evaluate(picker, "changeCard(${JSONObject.quote(before.label)},${target.argument()})") == true

    suspend fun markBeforeSwitch(available: Boolean): Boolean {
        val route = if (available) "/offers" else "/offers/enrolled"
        return evaluate(offers, "markBeforeSwitch(${JSONObject.quote(route)})") == true
    }

    suspend fun switchState(expected: Card, available: Boolean): String? {
        val route = if (available) "/offers" else "/offers/enrolled"
        return evaluate(offers, "switchState(${JSONObject.quote(expected.label)},${JSONObject.quote(route)})") as? String
    }

    suspend fun actionState(expected: Card, offerId: String): String? =
        evaluate(offers, "actionState(${JSONObject.quote(expected.label)},${JSONObject.quote(offerId)})") as? String

    /** A partial list cannot establish that an offer is unique to a single card. */
    class Available(val rows: List<Row>, val complete: Boolean, val countedAll: Boolean)

    suspend fun available(expected: Card): Available? {
        val result = evaluate(offers, "readAvailable(${JSONObject.quote(expected.label)})") as? JSONObject
            ?: run { maybeLogListProbe("available"); return null }
        val rows = result.optJSONArray("visibleIds") ?: return null
        val ids = buildSet {
            for (i in 0 until rows.length()) {
                val id = rows.opt(i) as? String ?: return null
                if (id.isBlank() || id.length > 160 || !add(id)) return null
            }
        }
        val available = decode(result.optJSONArray("rows") ?: return null) ?: return null
        if (available.map { it.id }.toSet() != ids || available.size != ids.size) return null
        return Available(available, result.optBoolean("complete") && result.optInt("merchantAvailable", -1) == ids.size,
            result.optBoolean("countedAll"))
    }

    /** Call only for reserved work. A click is never proof that Amex enrolled the offer. */
    suspend fun clickReserved(target: OfferActionTarget, expected: Card, keys: BindingHasher, expectedRow: Row? = null,
        stillReserved: suspend () -> Boolean): Boolean {
        val product = CardProducts.match("amex", expected.product) ?: return false
        if (target.source.programId != "amex" || target.source.connectionId != "amex" ||
            target.card.displayDigits != expected.ending ||
            target.source.accountHash != keys.hash("amex:offers-card", product.name + ":" + expected.ending)) return false
        val row = expectedRow ?: available(expected)?.takeIf { it.complete }?.rows?.singleOrNull {
            keys.hash("amex:offer", it.id) == target.key.offerId
        } ?: return false
        if (keys.hash("amex:offer", row.id) != target.key.offerId || !stillReserved()) return false
        val expiry = row.expiration?.let { JSONObject.quote(it) } ?: "null"
        return evaluate(offers, "dispatch(${JSONObject.quote(expected.label)},${JSONObject.quote(row.id)}," +
            "${JSONObject.quote(row.title)},$expiry)") == true
    }

    class Added(val rows: List<Row>, val countedAll: Boolean, val partial: Boolean)

    private val loggedOfferFields = mutableSetOf<String>()

    suspend fun added(expected: Card): List<Row>? = addedList(expected)?.rows

    suspend fun addedList(expected: Card): Added? {
        val result = evaluate(offers, "readAdded(${JSONObject.quote(expected.label)})") as? JSONObject
            ?: run { maybeLogListProbe("added"); return null }
        val rows = decode(result.optJSONArray("rows") ?: return null) ?: return null
        // Owner report 2026-12-18: no Amex offer had terms. Field names only, once per card, never the card label.
        result.optJSONArray("fields")?.takeIf { it.length() > 0 && loggedOfferFields.add(expected.label) }?.let { names ->
            DiagnosticLog.i("MileStoneOffers", "amex offer fields without terms: " +
                (0 until names.length()).map { names.optString(it) }.filter { OFFER_FIELD_NAME.matches(it) }.joinToString(","))
        }
        return Added(rows, result.optBoolean("countedAll"), result.optBoolean("partial"))
    }

    private suspend fun maybeLogListProbe(kind: String) {
        val key = "$kind:${generation()}"
        if (key == lastListProbeKey) return
        listNullPolls++
        if (listNullPolls < 30) return
        lastListProbeKey = key
        listNullPolls = 0
        val probe = """(() => {
            const vis = n => n.getClientRects().length > 0 && getComputedStyle(n).visibility === 'visible' && !n.closest('[hidden], [inert], [aria-hidden="true"]');
            const q = s => [...document.querySelectorAll(s)];
            const own = (o, k) => o && Object.getOwnPropertyDescriptor(o, k)?.value;
            const scopes = q('[data-testid="addedToCardViewAllContainer"]');
            const scopeVis = scopes.filter(vis);
            const scope = scopeVis[0] || scopes[0] || document;
            const detailsRaw = [...scope.querySelectorAll('button[data-testid="merchantOfferDetailsLink"]')];
            const detailsVis = detailsRaw.filter(vis);
            const succRaw = [...scope.querySelectorAll('[data-testid="merchantOfferSuccessIcon"]')];
            const succVis = succRaw.filter(vis);
            const addRaw = q('button[data-testid="merchantOfferListAddButton"]');
            const addVis = addRaw.filter(vis);
            const sample = detailsVis[0] || addVis[0] || null;
            let listDepth = -1, listLen = -1, merchantCount = 0, cardCount = 0, otherCount = 0, enrolledCount = 0;
            const candidates = sample ? [sample] : q('[data-testid]').filter(el => !(el.getAttribute('data-testid') || '').startsWith('simple_switcher_') && vis(el)).slice(0, 120);
            for (const cand of candidates) {
                const hk = Object.getOwnPropertyNames(cand).filter(k => /^__react(?:Fiber|InternalInstance)\$/.test(k));
                let f = hk.length === 1 ? own(cand, hk[0]) : null;
                for (let d = 0; f && d <= 25; d++, f = own(f, 'return')) {
                    const p = own(f, 'memoizedProps');
                    const l = own(p, 'offersList');
                    if (Array.isArray(l)) {
                        listDepth = d; listLen = l.length;
                        for (const r of l) {
                            const t = own(r, 'offerType');
                            const st = own(own(r, 'enrollmentDetails'), 'status');
                            if (t === 'MERCHANT') { merchantCount++; if (st === 'ENROLLED' || st === 'enrolled') enrolledCount++; }
                            else if (t === 'CARD') cardCount++;
                            else otherCount++;
                        }
                        break;
                    }
                }
                if (listDepth >= 0) break;
            }
            const mainVis = q('main, [role="main"]').filter(vis);
            const busyVis = q('[aria-busy="true"], [role="progressbar"]').filter(vis);
            return {
                kind: '$kind', path: location.pathname,
                scopeRaw: scopes.length, scopeVis: scopeVis.length,
                detailsRaw: detailsRaw.length, detailsVis: detailsVis.length,
                succRaw: succRaw.length, succVis: succVis.length,
                addRaw: addRaw.length, addVis: addVis.length,
                dialogsVis: q('[role="dialog"], dialog[open]').filter(vis).length,
                mainVis: mainVis.length, busyVis: busyVis.length,
                testIdsVis: q('[data-testid]').filter(vis).length,
                listDepth, listLen, merchantCount, enrolledCount, cardCount, otherCount
            };
        })()"""
        val info = evaluateRaw(probe) as? JSONObject ?: return
        DiagnosticLog.i("MileStoneOffers", "amex list probe: $info")
    }

    private fun decode(rows: JSONArray): List<Row>? {
        return List(rows.length()) { index ->
            val item = rows.optJSONObject(index) ?: return null
            val id = item.opt("id") as? String ?: return null
            val title = item.opt("title") as? String ?: return null
            if (id.isBlank() || id.length > 160 || title.isBlank() || title.length > 500) return null
            Row(id, title, item.opt("expiration") as? String, item.opt("merchant") as? String,
                item.opt("description") as? String, item.opt("terms") as? String)
        }
    }

    private fun card(raw: JSONObject): Card? {
        val product = raw.opt("product") as? String ?: return null
        val ending = raw.opt("ending") as? String ?: return null
        val label = raw.opt("label") as? String ?: return null
        return Card(product, ending, label)
    }

    private suspend fun evaluate(script: String, call: String): Any? = evaluateRaw("($script).$call")

    private suspend fun evaluateRaw(expression: String): Any? = withContext(Dispatchers.Main.immediate) {
        val url = view.url ?: return@withContext null
        if (HostPolicy.httpsHost(url) != "global.americanexpress.com") return@withContext null
        val epoch = generation()
        val result = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript(expression) { value ->
                    if (continuation.isActive) continuation.resume(value?.takeIf {
                        it.length <= 2_097_152 && view.url == url && generation() == epoch
                    })
                }
            }
        } ?: return@withContext null
        runCatching { JSONTokener(result).nextValue() }.getOrNull()
    }
}

/** An offer field name as the script reports it: letters only, one optional nested level; never a value or an id. */
private val OFFER_FIELD_NAME = Regex("^[a-z][A-Za-z]{0,39}(\\.[a-z][A-Za-z]{0,39})?$")
