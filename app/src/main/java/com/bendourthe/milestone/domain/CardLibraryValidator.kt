package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.net.URI

/**
 * Checks a [CardLibrary] before it may replace the current one. Every problem is reported, so a rejected catalog
 * names all of its faults at once. Messages carry record ids only, never owner data.
 */
object CardLibraryValidator {
    /** Stable ids: lowercase words joined by single hyphens or dots ("us.amex.platinum"). */
    private val ID = Regex("^[a-z0-9]+(?:[.-][a-z0-9]+)*$")
    private val COUNTRY = Regex("^[A-Z]{2}$")
    private val CURRENCY = Regex("^[A-Z]{3}$")
    const val MAX_LABEL = 256
    const val MAX_TERMS = 4_096
    private val MAX_RATE = BigDecimal(1_000)
    private val MAX_AMOUNT = BigDecimal("1000000000")

    fun validate(library: CardLibrary, legacyProducts: List<CardProducts.Product> = CardProducts.all): List<String> {
        val issues = mutableListOf<String>()
        if (library.revision < 1) issues += "revision must be at least 1"
        checkIds("institution", library.institutions.map { it.id }, issues)
        checkIds("program", library.programs.map { it.id }, issues)
        checkIds("category", library.categories.map { it.id }, issues)
        checkIds("product", library.products.map { it.id }, issues)
        if (library.category(SpendCategory.BASE) == null) issues += "category ${SpendCategory.BASE} is missing"

        library.institutions.forEach { inst ->
            label("institution ${inst.id} name", inst.name, issues)
            if (!COUNTRY.matches(inst.country)) issues += "institution ${inst.id}: country must be ISO 3166 alpha-2"
            inst.aliases.forEach { label("institution ${inst.id} alias", it, issues) }
            inst.brandOf?.let { if (library.institution(it) == null || it == inst.id) issues += "institution ${inst.id}: brandOf $it is unknown" }
            inst.legalIssuer?.let { label("institution ${inst.id} legalIssuer", it, issues) }
        }
        library.programs.forEach { program ->
            label("program ${program.id} name", program.name, issues)
            program.institutionId?.let { if (library.institution(it) == null) issues += "program ${program.id}: institution $it is unknown" }
            when (program.unit) {
                RewardUnit.CASH -> if (program.currency == null || !CURRENCY.matches(program.currency)) issues += "program ${program.id}: cash back needs an ISO 4217 currency"
                else -> if (program.currency != null) issues += "program ${program.id}: points and miles have no currency"
            }
        }
        library.categories.forEach { label("category ${it.id} name", it.name, issues) }

        val legacyKeys = legacyProducts.map { it.programId to it.name }.toSet()
        library.products.groupBy { it.legacy?.let { l -> l.programId to l.name } }
            .filterKeys { it != null }
            .filterValues { it.size > 1 }
            .forEach { (key, products) -> issues += "legacy product ${key!!.second} is mapped by ${products.joinToString { it.id }}" }
        library.products.forEach { product -> checkProduct(library, product, legacyKeys, issues) }
        return issues
    }

    private fun checkProduct(library: CardLibrary, product: CardProductRecord, legacyKeys: Set<Pair<String, String>>, issues: MutableList<String>) {
        val p = "product ${product.id}"
        label("$p name", product.name, issues)
        product.aliases.forEach { label("$p alias", it, issues) }
        if (library.institution(product.institutionId) == null) issues += "$p: institution ${product.institutionId} is unknown"
        if (!COUNTRY.matches(product.country)) issues += "$p: country must be ISO 3166 alpha-2"
        if (!CURRENCY.matches(product.currency)) issues += "$p: currency must be ISO 4217"
        product.rewardProgramId?.let { if (library.program(it) == null) issues += "$p: reward program $it is unknown" }
        product.annualFee?.let { if (it.signum() < 0 || it > MAX_AMOUNT) issues += "$p: annual fee out of range" }
        product.legacy?.let { if ((it.programId to it.name) !in legacyKeys) issues += "$p: legacy product ${it.name} does not exist" }
        product.sources.forEach { source ->
            if (!isHttpsUrl(source.url)) issues += "$p: source must be an https URL without credentials"
        }
        product.review?.let { label("$p reviewer", it.reviewer, issues) }

        val hasRules = product.rules.isNotEmpty()
        when (product.coverage) {
            RuleCoverage.UNKNOWN -> if (hasRules) issues += "$p: unknown coverage cannot carry rules"
            RuleCoverage.REVIEWED, RuleCoverage.PARTIAL -> {
                if (!hasRules) issues += "$p: reviewed coverage needs rules"
                if (product.sources.isEmpty()) issues += "$p: reviewed rules need a source"
                if (product.review == null) issues += "$p: reviewed rules need a review date"
                if (product.rewardProgramId == null) issues += "$p: reviewed rules need a reward program"
            }
        }
        if (product.coverage == RuleCoverage.REVIEWED && product.rules.none { it.category == SpendCategory.BASE }) {
            issues += "$p: reviewed coverage needs a base rule"
        }
        product.rules.groupBy { Triple(it.category, it.channel, it.effectiveFrom) }
            .filterValues { it.size > 1 }
            .keys.forEach { issues += "$p: duplicate rule for ${it.first} ${it.second}" }
        product.rules.forEach { rule -> checkRule(library, p, rule, issues) }
    }

    private fun checkRule(library: CardLibrary, p: String, rule: EarnRule, issues: MutableList<String>) {
        val r = "$p rule ${rule.category}"
        if (library.category(rule.category) == null) issues += "$r: category is unknown"
        if (!rate(rule.rate)) issues += "$r: rate must be from 0 to 1000"
        rule.cap?.let { cap ->
            if (cap.amount.signum() <= 0 || cap.amount > MAX_AMOUNT) issues += "$r: cap amount out of range"
            if (!rate(cap.rateAfter)) issues += "$r: rate after cap must be from 0 to 1000"
            if (cap.rateAfter > rule.rate) issues += "$r: rate after cap exceeds the capped rate"
            if (rule.category == SpendCategory.BASE) issues += "$r: the base rate cannot be capped"
        }
        if (rule.effectiveFrom != null && rule.effectiveTo != null && rule.effectiveTo.isBefore(rule.effectiveFrom)) {
            issues += "$r: ends before it starts"
        }
        rule.exclusions.forEach { if (it.isBlank() || it.length > MAX_TERMS) issues += "$r: exclusion text out of range" }
    }

    private fun rate(value: BigDecimal) = value.signum() >= 0 && value <= MAX_RATE

    private fun checkIds(kind: String, ids: List<String>, issues: MutableList<String>) {
        ids.filterNot { ID.matches(it) && it.length <= MAX_LABEL }.forEach { issues += "$kind id '$it' is not a stable id" }
        ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { issues += "$kind id $it is duplicated" }
    }

    private fun label(what: String, value: String, issues: MutableList<String>) {
        if (value.isBlank() || value.length > MAX_LABEL) issues += "$what must be 1 to $MAX_LABEL characters"
    }

    private fun isHttpsUrl(url: String): Boolean = runCatching {
        val uri = URI(url)
        uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && url.length <= 2_048
    }.getOrDefault(false)
}
