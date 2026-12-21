package com.bendourthe.milestone.domain

import java.util.Locale

/**
 * The key two benefit titles share when they name the same benefit: case, punctuation, bracketed asides, dollar
 * amounts, "statement credit" and "benefit" wording, and enrollment wording are ignored. The card page merges a listed
 * credit into its tracker with it, and stored terms are keyed by it (v0.10.0 Phase 5).
 */
object BenefitTitleKey {
    /** Bracketed asides such as "(formerly known as the Hotel Credit)" never decide a match. */
    private val aside = Regex("\\([^)]*\\)")
    private val amount = Regex("\\$\\s*\\d[\\d,]*(?:\\.\\d{1,2})?")
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val descriptor = Regex("\\b(?:the|statement|credits?|benefits?)\\b")
    /** Enrollment wording some pages add to a title ("Enrollment Required", "Enroll now", "Enrolled"). */
    private val enrollment = Regex("\\b(?:enrollment required|enrollment|enroll now|enrolled|enroll)\\b")
    private val spaces = Regex("\\s+")

    fun of(title: String): String = title.lowercase(Locale.ROOT)
        .replace(aside, " ").replace(amount, " ").replace(punctuation, " ").replace(enrollment, " ").replace(descriptor, " ")
        .replace(spaces, " ").trim()
}

/** One benefit's terms as the issuer published them, stored apart from benefit rows (v0.10.0 Phase 5). */
data class BenefitTerms(val cardKey: CardKey, val termsKey: String, val terms: String, val readEpochMs: Long) {
    companion object {
        /** The longest terms text kept for one benefit. */
        const val MAX_CHARS = 16_384

        /**
         * The stored terms for a benefit titled [title]: the same key, else the only stored key that contains the
         * title's key or is contained in it (at least [MIN_CONTAINED] characters, so a short word matches nothing).
         */
        fun find(stored: Collection<BenefitTerms>, title: String): BenefitTerms? {
            val key = BenefitTitleKey.of(title).takeIf { it.isNotEmpty() } ?: return null
            stored.firstOrNull { it.termsKey == key }?.let { return it }
            if (key.length < MIN_CONTAINED) return null
            return stored.filter { it.termsKey.length >= MIN_CONTAINED && (key in it.termsKey || it.termsKey in key) }.singleOrNull()
        }

        const val MIN_CONTAINED = 6
    }
}
