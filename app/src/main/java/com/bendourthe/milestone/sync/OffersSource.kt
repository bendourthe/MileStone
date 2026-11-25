package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.Program

/** Reads and stores admitted display snapshots only; never signs in or enrolls an offer. */
fun interface OffersSource {
    suspend fun read(program: Program, host: WebViewHost, budgetMs: Long)
}
