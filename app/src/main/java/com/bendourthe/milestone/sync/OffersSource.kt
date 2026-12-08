package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.OfferRead
import com.bendourthe.milestone.domain.CardKey

/** Reads and stores admitted display snapshots only; never signs in or enrolls an offer. */
fun interface OffersSource {
    fun supports(programId: String): Boolean = programId == "chase"
    suspend fun read(program: Program, host: WebViewHost, budgetMs: Long)
    /** Reports the exact source reads stored during this pass, for downstream candidate selection. */
    suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long, onStored: (OfferRead) -> Unit) =
        read(program, host, budgetMs)

    suspend fun finishManualCleanup(reads: Collection<OfferRead>, progress: (Int, Int) -> Unit): Map<CardKey, Int> = emptyMap()

    /** Unsupported exact-card reads do nothing instead of reading another card. */
    suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) = Unit
}
