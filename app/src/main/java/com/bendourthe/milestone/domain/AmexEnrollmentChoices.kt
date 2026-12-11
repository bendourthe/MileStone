package com.bendourthe.milestone.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Decisions belong to the offer and the exact products that were eligible when the user chose. */
class AmexEnrollmentChoices {
    data class CardOption(val key: CardKey, val product: String, val binding: String)
    class Choice(val offerId: String, val title: String, val cards: List<CardOption>)
    private val pending = MutableStateFlow<List<Choice>>(emptyList())
    val waiting = pending.asStateFlow()
    private val selections = mutableMapOf<String, Pair<Set<String>, String>>()

    @Synchronized
    fun publish(choices: List<Choice>) {
        val current = choices.associateBy { it.offerId }
        selections.entries.removeAll { (id, selection) ->
            current[id]?.cards?.mapTo(mutableSetOf()) { it.binding } != selection.first
        }
        pending.value = choices.filterNot { it.offerId in selections }
    }

    @Synchronized
    fun choose(choice: Choice, card: CardOption, useForAll: Boolean): Boolean {
        if (pending.value.firstOrNull() !== choice || card !in choice.cards) return false
        val apply = if (useForAll) pending.value.filter { item -> item.cards.any { it == card } } else listOf(choice)
        for (item in apply) selections[item.offerId] = item.cards.mapTo(mutableSetOf()) { it.binding } to card.binding
        pending.value = pending.value.filterNot { it in apply }
        return true
    }

    @Synchronized
    fun selected(offerId: String, eligible: Set<String>): String? =
        selections[offerId]?.takeIf { it.first == eligible }?.second

    @Synchronized
    fun clear() {
        selections.clear()
        pending.value = emptyList()
    }
}
