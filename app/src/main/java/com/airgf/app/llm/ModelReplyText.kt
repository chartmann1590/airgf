package com.airgf.app.llm

/**
 * Cleans a finished model reply before anyone sees or hears it.
 *
 * Gemma occasionally opens a streamed reply with a stray punctuation token
 * on its own line — the Pixel test on 2026-12-18 caught ",\n\nOf course,
 * I do!…" rendered verbatim in the bubble. Drop leading lines that are
 * nothing but punctuation, and any stray separator still glued to the
 * first real word. Quotes, asterisks, ellipses and emoji are things a
 * reply can legitimately open with, so those stay.
 */
fun cleanModelReply(raw: String): String {
    var text = raw.trim()
    while (true) {
        val firstLine = text.substringBefore('\n').trim()
        val rest = text.substringAfter('\n', missingDelimiterValue = "")
        if (rest.isBlank() || firstLine.isEmpty() || firstLine.any { it !in PUNCTUATION_ONLY }) break
        text = rest.trimStart()
    }
    return text.trimStart { it in LEADING_SEPARATORS || it.isWhitespace() }.trim()
}

private const val PUNCTUATION_ONLY = ",.;:!?-—–'\"`~|/\\()[]{}<>#@%^&_=+*"
private const val LEADING_SEPARATORS = ",;:"
