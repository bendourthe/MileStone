package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.OfferRead
import com.bendourthe.milestone.domain.Program

internal class ProgramOffersSource(private val readers: Map<String, OffersSource>) : OffersSource {
    override fun supports(programId: String) = readers.containsKey(programId)

    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) {
        readers[program.programId]?.read(program, host, budgetMs)
    }

    override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long, onStored: (OfferRead) -> Unit) {
        readers[program.programId]?.readWithStoredResults(program, host, budgetMs, onStored)
    }

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) {
        if (program.programId == card.programId) readers[program.programId]?.readCard(program, host, budgetMs, card)
    }

    override suspend fun finishManualCleanup(reads: Collection<OfferRead>, progress: (Int, Int) -> Unit): Map<CardKey, Int> =
        buildMap {
            for ((program, group) in reads.groupBy { it.card.programId }) {
                readers[program]?.finishManualCleanup(group, progress)?.let { putAll(it) }
            }
        }
}
