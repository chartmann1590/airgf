package com.airgf.app.speech

/**
 * Dictation appends to whatever the user had already typed instead of
 * wiping it. [voiceInputPrefix] freezes that text when the mic opens;
 * partial and final transcripts are then merged onto it, so a partial that
 * the recognizer later revises never duplicates words in the composer.
 */
fun voiceInputPrefix(existingInput: String): String {
    val trimmed = existingInput.trimEnd()
    return if (trimmed.isEmpty()) "" else "$trimmed "
}

fun mergeVoiceTranscript(prefix: String, transcript: String): String =
    prefix + transcript.trim()
