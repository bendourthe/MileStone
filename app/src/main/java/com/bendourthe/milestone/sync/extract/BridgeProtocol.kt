package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BalanceUnit
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.sync.mfa.VerificationMethod
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

sealed interface BridgeEvent {
    data class Extracted(val balance: Long) : BridgeEvent
    data object LoginRequired : BridgeEvent
    data class Failed(val reason: FailureReason) : BridgeEvent

    /** This device's WebView lacks the message listener or document-start script feature. */
    data object Unsupported : BridgeEvent

    /** MileStone's own sign-in was refused or could not finish; [why] decides whether it may try again. */
    data class AutoSignInStopped(val why: SignInStop) : BridgeEvent
}

enum class SignInStop {
    /** The sign-in form came back showing the site's error after the password was submitted. */
    REFUSED,

    /** A texted code was needed and none could be entered. */
    NO_CODE,

    /** The issuer requires app approval or a verification choice that needs the user. */
    VERIFICATION_REQUIRED,

    /** The form could not be filled, so no password was sent. */
    NOT_FILLED,

    /** The sign-in ended short of the account: on another page, or back on the form with no error shown. */
    UNFINISHED,

    /** The page showed a visible robot check (CAPTCHA); MileStone never answers one. */
    CHALLENGE,

    /** A verification step offered nothing MileStone recognizes: the site changed its sign-in steps. */
    UNKNOWN_STEP,

    /** The site rejected an entered code; codes are never retried, since banks lock code entry. */
    CODE_REJECTED,

    /** Only app approval remains and nobody tapped "Approve sign-in", or the approval expired or was denied. */
    APPROVAL_NEEDED,
}

/** Messages posted by `assets/extract.js`. */
sealed interface BridgeMessage {
    /** A new document or single-page navigation; the app answers with [BridgeProtocol.config]. */
    data object Ready : BridgeMessage
    data class Event(val event: BridgeEvent) : BridgeMessage

    /** No balance appeared in time; [awaitingInput] is true when the page shows a field to type into. */
    data class Timeout(val awaitingInput: Boolean) : BridgeMessage

    /** The page asks for a one-time code and shows no password field. */
    data object CodeRequested : BridgeMessage

    /** An issuer verification method cannot be completed automatically. */
    data object VerificationRequired : BridgeMessage

    /** The script filled and submitted a form for a fill or code command; [submitted] is false when it found no form. */
    data class Filled(val submitted: Boolean, val fields: String? = null) : BridgeMessage

    /** Fixed field roles prepared by the current command; no values and no submission acknowledgment. */
    data class Prepared(val fields: String) : BridgeMessage

    /** The submitted form stayed on screen without an error, so the script pressed its button once more. */
    data object PressedAgain : BridgeMessage

    /** After MileStone's submit, the sign-in form came back showing the site's error. */
    data object Refused : BridgeMessage

    /**
     * A verification page's offered methods as counts, never labels. [inventoryId] changes whenever the page's
     * offer changes after settling; [anotherWay] is true when the page shows a "Try another way" style control.
     */
    data class MethodsOffered(val inventoryId: Int, val counts: Map<VerificationMethod, Int>, val anotherWay: Boolean) : BridgeMessage

    /** The page already sent a code, with no choice offered, over [channels] (SMS_CODE and/or EMAIL_CODE). */
    data class CodeSent(val channels: Set<VerificationMethod>) : BridgeMessage

    /** The page already sent an app-approval push without MileStone choosing it ("check your app"). */
    data object ApprovalPending : BridgeMessage

    /** A recognized verification page on which no method could be recognized. */
    data object UnknownStep : BridgeMessage

    /** The page shows a visible robot check (CAPTCHA). */
    data object Challenge : BridgeMessage

    /** The page acted on a `useMethod` command for [method]. */
    data class MethodStarted(val method: VerificationMethod) : BridgeMessage

    /** The page showed how [method] ended: the site rejected the code, or refused the approval. */
    data class MethodResult(val method: VerificationMethod, val outcome: MethodOutcome) : BridgeMessage

    enum class MethodOutcome { REJECTED, DENIED }

    /** The page had no "another way" control to press. */
    data object AnotherWayMissing : BridgeMessage

    /** Benefits mode: the card switcher's cards (name and last digits only). */
    data class Cards(val list: CardList) : BridgeMessage

    /**
     * Benefits mode: one card's trackers and listed benefits, read on its activity, Rewards, or view-all page. [ready]
     * holds the page's count-only diagnostics, or null when the page sent none or sent them malformed. [next] is
     * `viewAll` when a Rewards page is about to open the card's view-all page (ADR-0008, 2026-11-12 amendment).
     */
    data class Benefits(
        val lastDigits: String,
        val page: String,
        val drafts: List<BenefitDraft>,
        val ready: PageDiagnostics? = null,
        val next: String? = null,
        /** The page's link to the card product's terms page, as its validated slug (v0.10.0 Phase 5). */
        val termsSlug: String? = null,
    ) : BridgeMessage

    /** One benefit's terms (v0.10.0 Phase 5): its [title] and the text of its terms container only. */
    data class BenefitTerms(val title: String, val terms: String) : BridgeMessage {
        override fun toString() = "BenefitTerms(title=${title.length} chars, terms=${terms.length} chars)"
    }

    /** A terms page sent all its terms; [headings] is how many it found. */
    data class TermsDone(val headings: Int) : BridgeMessage

    /** Benefits mode: the page could not be read; [why] is one of a fixed set of reasons, [ready] as for [Benefits]. */
    data class BenefitsUnreadable(val why: String, val ready: PageDiagnostics? = null) : BridgeMessage

    /** Chase benefits mode (ADR-0009): the card-selector sheet's cards; [complete] only when every entry was valid. */
    data class ChaseCards(val cards: List<ChaseCardOption>, val complete: Boolean) : BridgeMessage

    /**
     * Chase benefits mode: how the home page groups cards, as card ending to true when the card sits under a business
     * rather than under Personal. The group headings themselves (a business's name) never leave the page.
     */
    data class ChaseKinds(val business: Map<String, Boolean>) : BridgeMessage

    /**
     * Chase benefits mode: one card's drafts; [control] is the selected card's page control id (memory only).
     * [credits] is how many credit pages the read planned to open and [used] how many gave a used amount; [opened] is
     * how many of those pages showed, [missed] how many visits ended without a steady gauge, and [expanded] how many
     * in-page "Show more" controls the read pressed (all log only).
     */
    data class ChaseBenefits(
        val control: String,
        val drafts: List<BenefitDraft>,
        val rows: Int,
        val trackers: Int,
        val credits: Int = 0,
        val used: Int = 0,
        val opened: Int = 0,
        val missed: Int = 0,
        val expanded: Int = 0,
        /** "skipTag=.. noAmount=.. noPage=.. noGauge=.. unsteady=..": why rows got no visit and why visits gave up. */
        val visitFacts: String = "",
        /** How many page panels held the terms blocks (log only): above 1 could mean another card's terms are in the page. */
        val termsPanels: Int = 0,
    ) : BridgeMessage {
        override fun toString() = "ChaseBenefits(control=<redacted>, drafts=${drafts.size}, rows=$rows, trackers=$trackers, " +
            "credits=$credits, used=$used, opened=$opened, missed=$missed, expanded=$expanded, $visitFacts, termsPanels=$termsPanels)"
    }

    /** Chase benefits mode: the page could not be read; [why] and [step] are from fixed sets. */
    /** [counts] are the page's navigation counts at a failed step (see `navigationCounts` in extract.js), digits only. */
    data class ChaseUnreadable(val why: String, val step: String?, val counts: String? = null) : BridgeMessage
}

object BridgeProtocol {
    const val JS_OBJECT_NAME = "MileStoneBridge"
    const val DEFAULT_TIMEOUT_MS = 20_000L
    private const val MAX_TEXT = 200

    /** Field names only, from a fixed list, so a filled report can never carry a typed value. */
    private val FILLED_FIELDS = Regex("^(username|lastName|password)(,(username|lastName|password)){0,2}$")

    /**
     * [watchCodes] asks the script to report code fields independently of permission to read texts; [afterSignIn] lets it pick a texted code and confirm
     * "remember this device" once MileStone has submitted the sign-in itself; [openSignIn] lets it press a "Sign in"
     * control on a page that shows no sign-in form, such as a site whose form opens from its header.
     */
    fun config(
        strategy: SelectorStrategy,
        expression: String,
        nonce: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        watchCodes: Boolean = false,
        afterSignIn: Boolean = false,
        openSignIn: Boolean = false,
        reveal: String? = null,
        handleVerification: Boolean = false,
        allowTextDelivery: Boolean = false,
        signedOutSelector: String? = null,
    ): String =
        buildJsonObject {
            if (reveal != null) put("reveal", reveal)
            if (signedOutSelector != null) put("signedOutSelector", signedOutSelector)
            put("strategy", strategy.name)
            put("expression", expression)
            put("timeoutMs", timeoutMs)
            put("nonce", nonce)
            put("watchCodes", watchCodes)
            put("handleVerification", handleVerification)
            put("allowTextDelivery", allowTextDelivery)
            put("afterSignIn", afterSignIn)
            put("openSignIn", openSignIn)
        }.toString()

    /**
     * Benefits mode (ADR-0008). [listCards] asks for the switcher's card list; [targetDigits] asks the script to
     * switch to that card before reading. [activityPage] false tells a Rewards page to post its own trackers instead of
     * following its activity link; [viewAllPage] false tells it not to open its view-all list (the read budget cuts
     * view-all pages first). The selectors come from the program's [BenefitsSpec].
     */
    fun benefitsConfig(
        spec: BenefitsSpec,
        nonce: String,
        timeoutMs: Long,
        listCards: Boolean,
        targetDigits: String? = null,
        activityPage: Boolean = true,
        viewAllPage: Boolean = true,
        expand: Boolean = true,
    ): String = buildJsonObject {
        put("mode", "benefits")
        put("nonce", nonce)
        put("timeoutMs", timeoutMs)
        put("listCards", listCards)
        put("activityPage", activityPage)
        put("viewAllPage", viewAllPage)
        // False once a card's read has loaded more pages than a read needs: a pressed control changed the address.
        put("expand", expand)
        if (targetDigits != null) put("targetDigits", targetDigits)
        put("selectors", buildJsonObject { spec.selectors.forEach { (key, value) -> put(key, value) } })
    }.toString()

    /**
     * Benefit terms mode (v0.10.0 Phase 5): read the terms page's headings and the text after each, click nothing,
     * and report each benefit's terms, then [BridgeMessage.TermsDone].
     */
    fun benefitTermsConfig(spec: BenefitsSpec, nonce: String, timeoutMs: Long): String = buildJsonObject {
        put("mode", "benefitTerms")
        put("nonce", nonce)
        put("timeoutMs", timeoutMs)
        put("selectors", buildJsonObject { spec.selectors["termsHeading"]?.let { put("termsHeading", it) } })
    }.toString()

    /**
     * Chase benefits mode (ADR-0009). [listCards] asks for the card-selector sheet's cards; [targetControl] asks the
     * script to select that card first. The control id travels only between this app and the page.
     */
    fun chaseBenefitsConfig(spec: BenefitsSpec, nonce: String, timeoutMs: Long, listCards: Boolean, targetControl: String? = null): String =
        buildJsonObject {
            put("mode", "chaseBenefits")
            put("nonce", nonce)
            put("timeoutMs", timeoutMs)
            put("listCards", listCards)
            if (targetControl != null) put("targetControl", targetControl)
            put("selectors", buildJsonObject { spec.selectors.forEach { (key, value) -> put(key, value) } })
        }.toString()

    /** Sent only to a page on the program's own hosts, in reply to its sign-in report. */
    fun fillCommand(nonce: String, username: String, password: String, lastName: String = ""): String = buildJsonObject {
        put("command", "fill")
        put("nonce", nonce)
        put("username", username)
        put("password", password)
        if (lastName.isNotEmpty()) put("lastName", lastName)
    }.toString()

    /** Asks the page to act on [method] from the inventory [inventoryId]; the page re-checks the control first. */
    fun useMethodCommand(nonce: String, method: VerificationMethod, inventoryId: Int): String = buildJsonObject {
        put("command", "useMethod")
        put("nonce", nonce)
        put("method", method.name)
        put("inventoryId", inventoryId)
    }.toString()

    /** Asks the page to press its own "Try another way" control on the verification page of [inventoryId]. */
    fun anotherWayCommand(nonce: String, inventoryId: Int): String = buildJsonObject {
        put("command", "anotherWay")
        put("nonce", nonce)
        put("inventoryId", inventoryId)
    }.toString()

    fun codeCommand(nonce: String, code: String): String = buildJsonObject {
        put("command", "code")
        put("nonce", nonce)
        put("code", code)
    }.toString()

    private const val MAX_BENEFITS_MESSAGE = 256 * 1024
    private val BENEFITS_TYPES = setOf("cards", "benefits", "benefitsUnreadable", "benefitTerms", "termsDone")
    private val UNREADABLE_REASONS = setOf("timeout", "switch", "noSuchCard", "page")
    private val PAGES = setOf("activity", "rewards", "viewAll")
    private val TOP_FIELDS = mapOf(
        "cards" to setOf("type", "nonce", "cards", "complete"),
        "benefits" to setOf("type", "nonce", "lastDigits", "page", "trackers", "listed", "ready", "next", "highlights", "termsPath"),
        "benefitsUnreadable" to setOf("type", "nonce", "why", "trackers", "switcher", "ready"),
        "benefitTerms" to setOf("type", "nonce", "title", "terms"),
        "termsDone" to setOf("type", "nonce", "headings"),
    )

    /** The most benefits one terms page may report (the 2026-12-17 Platinum capture has 82). */
    const val MAX_TERMS_HEADINGS = 200

    /**
     * Returns null for anything malformed or carrying a nonce other than [expectedNonce]. Benefits messages are
     * accepted only when [benefits] is given and [pageUrl], the WebView's current address, is one of its pages.
     */
    fun parse(
        data: String?,
        expectedNonce: String?,
        unit: BalanceUnit = BalanceUnit.POINTS,
        pageUrl: String? = null,
        benefits: BenefitsSpec? = null,
    ): BridgeMessage? {
        if (data == null || data.length > MAX_BENEFITS_MESSAGE) return null
        val json = runCatching { Json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return null
        val type = json.string("type") ?: return null
        if (type == "ready") return if (json.size == 1) BridgeMessage.Ready else null
        if (expectedNonce == null || json.string("nonce") != expectedNonce) return null
        if (type in BENEFITS_TYPES) {
            if (benefits == null || !benefits.accepts(pageUrl) || !TOP_FIELDS.getValue(type).containsAll(json.keys)) return null
            return parseBenefits(type, json, benefits.kindOf(pageUrl))
        }
        if (type in CHASE_FIELDS) {
            val optional = CHASE_OPTIONAL_FIELDS[type].orEmpty()
            if (benefits == null || !benefits.accepts(pageUrl) || json.keys - optional != CHASE_FIELDS.getValue(type)) return null
            return parseChase(type, json)
        }
        return when (type) {
            "login" -> BridgeMessage.Event(BridgeEvent.LoginRequired)
            "refused" -> BridgeMessage.Refused
            "timeout" -> BridgeMessage.Timeout((json["awaitingInput"] as? JsonPrimitive)?.booleanOrNull == true)
            "code" -> BridgeMessage.CodeRequested
            "verification" -> if (json.keys == setOf("type", "nonce")) BridgeMessage.VerificationRequired else null
            "pressedAgain" -> BridgeMessage.PressedAgain
            "methods" -> parseMethods(json)
            "codeSent" -> parseCodeSent(json)
            "approvalPending" -> if (json.keys == setOf("type", "nonce")) BridgeMessage.ApprovalPending else null
            "unknownStep" -> if (json.keys == setOf("type", "nonce")) BridgeMessage.UnknownStep else null
            "challenge" -> if (json.keys == setOf("type", "nonce")) BridgeMessage.Challenge else null
            "anotherWayMissing" -> if (json.keys == setOf("type", "nonce")) BridgeMessage.AnotherWayMissing else null
            "methodStarted" -> if (json.keys == setOf("type", "nonce", "method"))
                VerificationMethod.fromName(json.string("method"))?.let { BridgeMessage.MethodStarted(it) } else null
            "methodResult" -> if (json.keys == setOf("type", "nonce", "method", "outcome")) {
                val method = VerificationMethod.fromName(json.string("method"))
                val outcome = BridgeMessage.MethodOutcome.entries.firstOrNull { it.name == json.string("outcome") }
                if (method != null && outcome != null) BridgeMessage.MethodResult(method, outcome) else null
            } else null
            "prepared" -> if (json.keys == setOf("type", "nonce", "fields"))
                json.string("fields")?.takeIf { FILLED_FIELDS.matches(it) }?.let { BridgeMessage.Prepared(it) } else null
            "filled" -> BridgeMessage.Filled(
                (json["submitted"] as? JsonPrimitive)?.booleanOrNull == true,
                json.string("fields")?.takeIf { FILLED_FIELDS.matches(it) },
            )
            "balance" -> {
                val raw = json.string("raw")?.takeIf { it.length <= MAX_TEXT } ?: return null
                val matchCount = (json["matchCount"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 1 } ?: return null
                val event = when {
                    matchCount > 1 -> BridgeEvent.Failed(FailureReason.SelectorAmbiguous)
                    else -> BalanceParser.parse(raw, unit)?.let { BridgeEvent.Extracted(it) } ?: BridgeEvent.Failed(FailureReason.Unparseable)
                }
                BridgeMessage.Event(event)
            }
            else -> null
        }
    }

    /**
     * [pageKind] is the kind the page address says; a message whose `page` or diagnostics kind differs is dropped,
     * and so is a Rewards message carrying listed benefits (only the activity and view-all pages list them).
     */
    private fun parseBenefits(type: String, json: JsonObject, pageKind: String?): BridgeMessage? = when (type) {
        "cards" -> {
            val complete = (json["complete"] as? JsonPrimitive)?.booleanOrNull
            complete?.let { BenefitsReader.cards(json["cards"], it) }?.let { BridgeMessage.Cards(it) }
        }
        "benefits" -> {
            val digits = json.string("lastDigits")?.takeIf { CardKey.isValidLastDigits(it) }
            val page = json.string("page")?.takeIf { it in PAGES && it == pageKind }
            val listsOnRewards = page == "rewards" && (json["listed"] as? JsonArray)?.isNotEmpty() == true
            // `highlights` names only: the Rewards page's own benefit titles, used to name a finished tracker.
            val highlights = json["highlights"]?.let { field -> if (page == "rewards") BenefitsReader.highlights(field) ?: return null else return null }
            val drafts = BenefitsReader.benefits(json["trackers"], json["listed"])
                ?.let { BenefitsReader.nameFinished(it, highlights.orEmpty()) }
            val ready = PageDiagnostics.parse(json["ready"])
            // `next` is a control field: only `viewAll`, only from a Rewards page.
            val next = json["next"]?.let { field -> (field as? JsonPrimitive)?.takeIf { it.isString && it.content == "viewAll" && page == "rewards" }?.content ?: return null }
            // `termsPath` names the card product's terms page; a path outside the fixed terms prefix is ignored.
            val termsSlug = json["termsPath"]?.let { field ->
                (field as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(BenefitTermsReader::productSlug)
            }
            if (digits == null || page == null || drafts == null || listsOnRewards || ready?.kind?.let { it != pageKind } == true) {
                null
            } else {
                BridgeMessage.Benefits(digits, page, drafts, ready, next, termsSlug)
            }
        }
        "benefitTerms" -> {
            val title = json.string("title")?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT }
            val terms = json.string("terms")?.takeIf { it.isNotBlank() && it.length <= com.bendourthe.milestone.domain.BenefitTerms.MAX_CHARS }
            if (title == null || terms == null) null else BridgeMessage.BenefitTerms(title, terms)
        }
        "termsDone" -> (json["headings"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..MAX_TERMS_HEADINGS }?.let { BridgeMessage.TermsDone(it) }
        else -> {
            val ready = PageDiagnostics.parse(json["ready"])
            if (ready != null && ready.kind != pageKind) null else json.string("why")?.takeIf { it in UNREADABLE_REASONS }?.let { BridgeMessage.BenefitsUnreadable(it, ready) }
        }
    }

    private val CHASE_FIELDS = mapOf(
        "chaseCards" to setOf("type", "nonce", "cards", "complete"),
        "chaseKinds" to setOf("type", "nonce", "kinds"),
        "chaseBenefits" to setOf("type", "nonce", "control", "groups", "trackers", "ready"),
        "chaseUnreadable" to setOf("type", "nonce", "why", "step"),
    )

    /** Fields a Chase message may add to its exact set. */
    private val CHASE_OPTIONAL_FIELDS = mapOf("chaseUnreadable" to setOf("counts"))

    /** Navigation counts only: up to eight comma-separated numbers below 1000, never page text. */
    /** At most this many credit pages per card (`CHASE_MAX_VISITS` in extract.js). */
    private const val MAX_CREDIT_VISITS = 8
    private val VISIT_FACTS = listOf("skipTag", "noAmount", "noPage", "noGauge", "unsteady")
    private val CHASE_COUNTS = Regex("""^\d{1,3}(,\d{1,3}){0,7}$""")
    private val CHASE_WHY = setOf("navigation", "noControl", "timeout", "switch", "noSuchCard", "structure", "overflow")
    private val CHASE_STEPS = setOf("card", "more", "benefits", "page")

    private fun parseChase(type: String, json: JsonObject): BridgeMessage? = when (type) {
        "chaseKinds" -> {
            // At most one entry per card the read may list, each exactly {digits, business}; anything else is dropped.
            val entries = (json["kinds"] as? kotlinx.serialization.json.JsonArray)?.takeIf { it.size <= ChaseBenefitsReader.MAX_CARDS }
            val parsed = entries?.map { entry ->
                val item = entry as? JsonObject
                val digits = item?.string("digits")?.takeIf { com.bendourthe.milestone.domain.CardKey.isValidLastDigits(it) }
                val business = (item?.get("business") as? JsonPrimitive)?.booleanOrNull
                if (item?.keys != setOf("digits", "business") || digits == null || business == null) null else digits to business
            }
            if (parsed == null || parsed.any { it == null }) null else BridgeMessage.ChaseKinds(parsed.filterNotNull().toMap())
        }
        "chaseCards" -> {
            val complete = (json["complete"] as? JsonPrimitive)?.booleanOrNull
            val cards = ChaseBenefitsReader.cards(json["cards"])
            if (complete == null || cards == null) null else BridgeMessage.ChaseCards(cards, complete && cards.isNotEmpty() && cards.count { it.selected } == 1)
        }
        "chaseBenefits" -> {
            val control = json.string("control")?.takeIf(ChaseBenefitsReader::isControl)
            val drafts = ChaseBenefitsReader.benefits(json["groups"], json["trackers"])
            val ready = json["ready"] as? JsonObject
            val rows = (ready?.get("rows") as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..ChaseBenefitsReader.MAX_ROWS }
            val trackers = (ready?.get("trackers") as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..ChaseBenefitsReader.MAX_TRACKERS }
            // Optional visit counts for the log; a value out of range is dropped to 0 rather than failing the read.
            fun visitCount(key: String, max: Int = MAX_CREDIT_VISITS): Int =
                (ready?.get(key) as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..max } ?: 0
            if (control == null || drafts == null || rows == null || trackers == null) {
                null
            } else {
                BridgeMessage.ChaseBenefits(
                    control, drafts, rows, trackers, visitCount("credits"), visitCount("used"),
                    visitCount("opened"), visitCount("missed"), visitCount("expanded", PageDiagnostics.MAX_EXPANDED.toInt()),
                    VISIT_FACTS.joinToString(" ") { "$it=${visitCount(it, ChaseBenefitsReader.MAX_ROWS)}" },
                    visitCount("termsPanels", MAX_TERMS_HEADINGS),
                )
            }
        }
        else -> {
            val why = json.string("why")?.takeIf { it in CHASE_WHY }
            val stepField = json["step"]
            val step = (stepField as? JsonPrimitive)?.takeIf { it.isString }?.content
            val countsField = json["counts"]
            val counts = json.string("counts")?.takeIf(CHASE_COUNTS::matches)
            when {
                why == null -> null
                countsField != null && counts == null -> null
                stepField is kotlinx.serialization.json.JsonNull -> BridgeMessage.ChaseUnreadable(why, null, counts)
                step != null && step in CHASE_STEPS -> BridgeMessage.ChaseUnreadable(why, step, counts)
                else -> null
            }
        }
    }

    /** At most this many controls per method; a larger count is not a page MileStone understands. */
    private const val MAX_METHOD_COUNT = 9
    private const val MAX_INVENTORY_ID = 1_000_000
    private val CODE_CHANNELS = setOf(VerificationMethod.SMS_CODE, VerificationMethod.EMAIL_CODE)

    /** Exact fields, known method names only, counts 1..9 and a bounded inventory id; anything else drops the message. */
    private fun parseMethods(json: JsonObject): BridgeMessage? {
        if (json.keys != setOf("type", "nonce", "inventoryId", "counts", "anotherWay")) return null
        val id = (json["inventoryId"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..MAX_INVENTORY_ID } ?: return null
        val another = (json["anotherWay"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return null
        val raw = json["counts"] as? JsonObject ?: return null
        val counts = raw.entries.associate { (name, value) ->
            val method = VerificationMethod.fromName(name) ?: return null
            val count = (value as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..MAX_METHOD_COUNT } ?: return null
            method to count
        }
        return BridgeMessage.MethodsOffered(id, counts, another)
    }

    private fun parseCodeSent(json: JsonObject): BridgeMessage? {
        if (json.keys != setOf("type", "nonce", "channels")) return null
        val raw = json["channels"] as? JsonArray ?: return null
        if (raw.isEmpty() || raw.size > CODE_CHANNELS.size) return null
        val channels = raw.map { item ->
            (item as? JsonPrimitive)?.takeIf { it.isString }?.let { VerificationMethod.fromName(it.content) }?.takeIf { it in CODE_CHANNELS }
                ?: return null
        }.toSet()
        return if (channels.size == raw.size) BridgeMessage.CodeSent(channels) else null
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content
}
