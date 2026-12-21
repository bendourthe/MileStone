package com.bendourthe.milestone.ui.components

/**
 * Issuer terms as the details screens show them: each line trimmed and blank-line runs dropped, so paragraphs sit
 * one line break apart instead of behind the issuer's empty lines.
 */
internal fun compactTerms(text: String): String =
    text.lineSequence().map { it.trim { c -> c.isWhitespace() || c == '\u00A0' } }.filter { it.isNotEmpty() }.joinToString("\n")
