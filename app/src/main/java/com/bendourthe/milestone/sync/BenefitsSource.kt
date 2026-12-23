package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.BenefitsAdapter
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.ConnectionInventory
import com.bendourthe.milestone.domain.Program

/** Why a benefits read ended before it had read every card. */
enum class BenefitsStop {
    /** The page showed a sign-in form: the read never signs in, so it stops and keeps what is stored. */
    SIGNED_OUT,

    /** The read used its whole budget; cards not reached keep their stored benefits. */
    BUDGET,

    /** The device's WebView cannot run the page script, or the program has no benefits page. */
    UNSUPPORTED,
}

/**
 * One benefits read: the card list when it was read, each read card's drafts keyed by last digits, the cards whose
 * page failed, and why the read stopped early (null when it read every card it meant to). [sections] names, per card,
 * the sections its pages covered; only those are replaced when stored, so a read that reached only some of a card's
 * pages keeps what the others held. A card missing from [sections] covered every section.
 */
data class BenefitsRead(
    val cards: CardList?,
    val benefits: Map<String, List<BenefitDraft>>,
    val failed: Set<String> = emptySet(),
    val stop: BenefitsStop? = null,
    val sections: Map<String, Set<BenefitSection>> = emptyMap(),
    /** Connection-based programs (ADR-0009): each signed-in connection's card selector read. */
    val inventories: List<ConnectionInventory> = emptyList(),
    /** Connection-based programs: each read card's drafts keyed by binding hash; the whole card page was read. */
    val bindingBenefits: Map<String, List<BenefitDraft>> = emptyMap(),
    /** Benefit terms read, per card's last digits: terms key to text (v0.10.0 Phase 5). Stored terms are only added to. */
    val terms: Map<String, Map<String, String>> = emptyMap(),
    /** Connection-based programs: benefit terms per binding hash. */
    val bindingTerms: Map<String, Map<String, String>> = emptyMap(),
    /** Trackers from a page that did not show them all, per card: kept only for a card with none stored (DF-42). */
    val partialTrackers: Map<String, List<BenefitDraft>> = emptyMap(),
) {
    fun sectionsOf(lastDigits: String): Set<BenefitSection> = sections[lastDigits] ?: ALL_SECTIONS

    companion object {
        /** What a page of trackers covers: everything except the benefits list. */
        val TRACKER_SECTIONS: Set<BenefitSection> = setOf(BenefitSection.SPEND_PROGRESS, BenefitSection.CREDIT_EARNED, BenefitSection.COMPLETED, BenefitSection.OTHER)

        /** What a benefits list covers. */
        val LIST_SECTIONS: Set<BenefitSection> = setOf(BenefitSection.LISTED)
        val ALL_SECTIONS: Set<BenefitSection> = BenefitSection.entries.toSet()
    }
}

/** Reads a program's cards and their benefits in the program's own session, without ever signing in. */
fun interface BenefitsSource {
    suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead
    /**
     * A read that also reads benefit terms for the cards in [termsWanted] (last digits) after every card's progress,
     * while budget remains (v0.10.0 Phase 5). A reader whose terms come with the card page ignores [termsWanted].
     */
    suspend fun read(program: Program, host: WebViewHost, budgetMs: Long, termsWanted: Set<String>): BenefitsRead =
        read(program, host, budgetMs)
    /** One card's read that also reads its terms when [wantTerms], after its progress. */
    suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>, wantTerms: Boolean): BenefitsRead =
        readCard(program, host, budgetMs, card, bindings)
    /** A reader without exact-card support must not broaden this request to every card. */
    suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead =
        BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)
    /** Readers may stop after card discovery when only Offers needs an updated inventory. */
    suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead = read(program, host, budgetMs)
}

/** Routes each program's benefits read to the reader for its page adapter (Amex ADR-0008, Chase ADR-0009). */
class AdapterBenefitsSource(private val amex: BenefitsSource, private val chase: BenefitsSource) : BenefitsSource {
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long, termsWanted: Set<String>): BenefitsRead =
        when (program.benefits?.adapter) {
            BenefitsAdapter.CHASE -> chase.read(program, host, budgetMs, termsWanted)
            else -> amex.read(program, host, budgetMs, termsWanted)
        }
    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>, wantTerms: Boolean): BenefitsRead =
        when (program.benefits?.adapter) {
            BenefitsAdapter.CHASE -> chase.readCard(program, host, budgetMs, card, bindings, wantTerms)
            else -> amex.readCard(program, host, budgetMs, card, bindings, wantTerms)
        }
    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead =
        when (program.benefits?.adapter) {
            BenefitsAdapter.CHASE -> chase.readCard(program, host, budgetMs, card, bindings)
            else -> amex.readCard(program, host, budgetMs, card, bindings)
        }
    override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead =
        when (program.benefits?.adapter) {
            BenefitsAdapter.CHASE -> chase.readInventory(program, host, budgetMs)
            else -> amex.readInventory(program, host, budgetMs)
        }
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead =
        when (program.benefits?.adapter) {
            BenefitsAdapter.CHASE -> chase.read(program, host, budgetMs)
            else -> amex.read(program, host, budgetMs)
        }
}
