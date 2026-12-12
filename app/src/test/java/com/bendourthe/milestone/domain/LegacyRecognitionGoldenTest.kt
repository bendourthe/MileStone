package com.bendourthe.milestone.domain

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins [CardProducts.match] to the answers it gave before the card library existed (plan v0.8.0 task 1.2). Card
 * retirement (RoomCardRepository.productChanged), Amex offer-source identity and offer reconciliation all read
 * these answers, so any change here would silently move a saved card or its offers. The golden file was recorded
 * from the v0.7.0 recognizer; it is never regenerated to make a change pass.
 */
class LegacyRecognitionGoldenTest {
    private val golden = File("src/test/resources/legacy-recognition-golden.txt")

    private fun probes(): List<String> = buildList {
        CardProducts.all.forEach { product ->
            add(product.name)
            product.keywords.forEach { add(it.joinToString(" ")) }
            product.keywords.forEach { add(it.joinToString(" ") + " business") }
        }
        addAll(listOf("Synthetic Unknown Card", "Pink Rewards", "CHASE SAPPHIRE", "Ink", "Business", "Gold", "Platinum"))
    }.distinct()

    private fun current(): List<String> = probes().flatMap { probe ->
        listOf("amex", "chase", "citi").map { programId ->
            val product = CardProducts.match(programId, probe)
            listOf(programId, probe, product?.name ?: "-", product?.segment?.name ?: "-", product?.art ?: "-").joinToString("|")
        }
    }

    @Test
    fun legacyRecognitionIsUnchanged() {
        check(golden.isFile) { "missing ${golden.path}: it is recorded once from the frozen recognizer, never regenerated" }
        assertEquals(golden.readLines().filter { it.isNotBlank() }, current())
    }

    @Test
    fun theLegacyListItselfIsUnchanged() {
        assertEquals(69, CardProducts.all.size)
        assertEquals(CardProducts.all.size, CardProducts.all.map { it.programId to it.name }.toSet().size)
    }
}
