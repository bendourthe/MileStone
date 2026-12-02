package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.CardKey

/** Reads and stores admitted display snapshots only; never signs in or enrolls an offer. */
fun interface OffersSource {
    suspend fun read(program: Program, host: WebViewHost, budgetMs: Long)
    /** Unsupported exact-card reads do nothing instead of reading another card. */
    suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) = Unit
}
