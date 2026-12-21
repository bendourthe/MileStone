package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BenefitTerms
import com.bendourthe.milestone.domain.BenefitTitleKey

/**
 * Read-only benefit terms (v0.10.0 Phase 5). The page script takes text only from a terms container and clicks
 * nothing; this side validates where a terms page may be opened and what of its text may be stored.
 */
object BenefitTermsReader {
    /** An Amex terms page path: a fixed prefix and one product slug (`/card-benefits/terms/platinum`). */
    private val TERMS_PATH = Regex("^/card-benefits/terms/([a-z0-9-]{1,80})/?$")
    private val SLUG = Regex("^[a-z0-9-]{1,80}$")
    private val BLANK_RUN = Regex("\n{3,}")

    /** The product slug of a terms link's path, or null when the path is anything else. */
    fun productSlug(path: String?): String? = path?.let { TERMS_PATH.matchEntire(it)?.groupValues?.get(1) }

    /** The terms page path for [slug]; null for a slug that fails the rule, so nothing else is ever opened. */
    fun pathOf(slug: String): String? = if (SLUG.matches(slug)) "/card-benefits/terms/$slug" else null

    /**
     * Terms text fit to store: lines holding the card's [lastDigits] are dropped, blank runs shortened, and the text
     * capped at [BenefitTerms.MAX_CHARS]. Null when nothing is left.
     */
    fun clean(text: String, lastDigits: String?): String? {
        val digits = lastDigits?.takeIf { it.length >= 4 }
        val kept = text.replace("\r", "").lines()
            .map { it.replace(Regex("[ \t\u00A0]+"), " ").trim() }
            .filterNot { line -> digits != null && line.contains(digits) }
            .joinToString("\n").replace(BLANK_RUN, "\n\n").trim()
        return kept.take(BenefitTerms.MAX_CHARS).trim().ifEmpty { null }
    }

    /** Title and terms pairs keyed by title key; an empty key or text is dropped, and the first of a key wins. */
    fun keyed(entries: List<Pair<String, String>>, lastDigits: String?): Map<String, String> = buildMap {
        entries.forEach { (title, terms) ->
            val key = BenefitTitleKey.of(title)
            val text = clean(terms, lastDigits)
            if (key.isNotEmpty() && text != null && key !in this) put(key, text)
        }
    }
}
