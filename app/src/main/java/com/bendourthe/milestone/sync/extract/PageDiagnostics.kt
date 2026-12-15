package com.bendourthe.milestone.sync.extract

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Count-only facts the page script reports about one benefits page, used only for the diagnostics log. Built from
 * fixed values and range-checked integers, so a page script that calls the bridge cannot put text into the log.
 */
data class PageDiagnostics(
    val kind: String,
    val trackers: Int,
    val listed: Int,
    val waitedMs: Long,
    val bottom: Boolean,
    val activityLink: Boolean,
    val viewAllLink: Boolean,
    val switched: Boolean,
    val reason: String,
    /** In-page "Show more" controls pressed before the read (ADR-0008, 2026-12-13 clarification); null when not sent. */
    val expanded: Int? = null,
    /** Progress bars of any kind on the page, so bars outside the tracker selector show in the log. */
    val bars: Int? = null,
) {
    fun logLine(): String =
        "kind=$kind trackers=$trackers listed=$listed waited=$waitedMs bottom=$bottom activity=$activityLink " +
            "viewAll=$viewAllLink switched=$switched reason=$reason" +
            (expanded?.let { " expanded=$it" } ?: "") + (bars?.let { " bars=$it" } ?: "")

    companion object {
        val KINDS = setOf("rewards", "activity", "viewAll")
        val REASONS = setOf("stable", "empty", "cap", "timeout", "switchMismatch")

        /** A ceiling on one page's reported wait; each page is capped far below it (`BenefitsReadBudget.MAX_PAGE_MS`). */
        const val MAX_WAITED_MS = 120_000L

        /** Ceilings on the two optional counts; the page script caps them the same way. */
        const val MAX_EXPANDED = 12L
        const val MAX_BARS = 999L

        private val KEYS = setOf("kind", "trackers", "listed", "waitedMs", "bottom", "activityLink", "viewAllLink", "switched", "reason")
        private val OPTIONAL_KEYS = setOf("expanded", "bars")
        private val WHOLE_NUMBER = Regex("^(0|[1-9][0-9]{0,8})$")

        /** Null for anything but an object with the expected keys, fixed values, and in-range integers. */
        fun parse(value: JsonElement?): PageDiagnostics? {
            val json = value as? JsonObject ?: return null
            if (!json.keys.containsAll(KEYS) || !(KEYS + OPTIONAL_KEYS).containsAll(json.keys)) return null
            val expanded = if ("expanded" in json) json.count("expanded", MAX_EXPANDED)?.toInt() ?: return null else null
            val bars = if ("bars" in json) json.count("bars", MAX_BARS)?.toInt() ?: return null else null
            return PageDiagnostics(
                kind = json.fixed("kind", KINDS) ?: return null,
                trackers = json.count("trackers", BenefitsReader.MAX_TRACKERS.toLong())?.toInt() ?: return null,
                listed = json.count("listed", BenefitsReader.MAX_LISTED.toLong())?.toInt() ?: return null,
                waitedMs = json.count("waitedMs", MAX_WAITED_MS) ?: return null,
                bottom = json.flag("bottom") ?: return null,
                activityLink = json.flag("activityLink") ?: return null,
                viewAllLink = json.flag("viewAllLink") ?: return null,
                switched = json.flag("switched") ?: return null,
                reason = json.fixed("reason", REASONS) ?: return null,
                expanded = expanded,
                bars = bars,
            )
        }

        private fun JsonObject.primitive(key: String): JsonPrimitive? = this[key] as? JsonPrimitive

        private fun JsonObject.fixed(key: String, allowed: Set<String>): String? =
            primitive(key)?.takeIf { it.isString && it.content in allowed }?.content

        /** A JSON integer literal (no fraction, exponent, sign, or quotes) from 0 to [max]. */
        private fun JsonObject.count(key: String, max: Long): Long? =
            primitive(key)?.takeIf { !it.isString && WHOLE_NUMBER.matches(it.content) }?.content?.toLong()?.takeIf { it <= max }

        private fun JsonObject.flag(key: String): Boolean? = primitive(key)?.takeIf { !it.isString }?.content?.let {
            when (it) {
                "true" -> true
                "false" -> false
                else -> null
            }
        }
    }
}
