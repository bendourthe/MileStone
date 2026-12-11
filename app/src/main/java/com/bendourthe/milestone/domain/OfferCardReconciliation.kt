package com.bendourthe.milestone.domain

/** Associates current issuer observations with existing cards; never creates or merges canonical cards. */
object OfferCardReconciliation {
    private fun signature(programId: String, name: String?, ending: String?): Pair<String, String>? {
        if (name == null || ending == null || !CardKey.isValidLastDigits(ending)) return null
        val product = CardProducts.match(programId, name) ?: return null
        return product.name to ending
    }

    fun matches(sources: List<PendingOfferCard>, cards: List<Card>, complete: Boolean): Map<OfferSourceKey, CardKey> {
        if (!complete || sources.isEmpty() || sources.map { it.key }.distinct().size != sources.size ||
            sources.map { it.key.connectionId }.distinct().size != 1 || sources.map { it.key.programId }.distinct().size != 1) return emptyMap()
        val programId = sources.first().key.programId
        val observed = sources.mapNotNull { source -> signature(programId, source.label, source.lastDigits)?.let { it to source } }.groupBy({ it.first }, { it.second })
        val stored = cards.filter { it.key.programId == programId && !CardKey.isValidLastDigits(it.key.cardId) }
            .distinctBy { it.key }.mapNotNull { card -> signature(programId, card.name, card.lastDigits)?.let { it to card.key } }.groupBy({ it.first }, { it.second })
        return buildMap {
            observed.forEach { (identity, candidates) ->
                val source = candidates.singleOrNull() ?: return@forEach
                val card = stored[identity]?.singleOrNull() ?: return@forEach
                put(source.key, card)
            }
        }
    }
}
