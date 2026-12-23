package com.bendourthe.milestone.ui

import androidx.lifecycle.ViewModel
import com.bendourthe.milestone.domain.CardKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The card page a tapped reminder asked for, kept until it opens: a rotation or an open sign-in window never loses it. */
class CardLinkViewModel : ViewModel() {
    private val _pending = MutableStateFlow<CardKey?>(null)
    val pending: StateFlow<CardKey?> = _pending.asStateFlow()

    fun open(card: CardKey) {
        _pending.value = card
    }

    /** Clears [card] once shown; a newer request stays. */
    fun opened(card: CardKey) {
        _pending.compareAndSet(card, null)
    }
}
