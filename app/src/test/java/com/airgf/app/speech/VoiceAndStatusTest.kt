package com.airgf.app.speech

import com.airgf.app.llm.LlmEngine
import com.airgf.app.presentation.components.CompanionStatus
import com.airgf.app.presentation.components.companionStatus
import com.airgf.app.tts.chunkForSpeech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAndStatusTest {

    @Test fun `dictation into an empty composer is just the transcript`() {
        assertEquals("hello there", mergeVoiceTranscript(voiceInputPrefix(""), " hello there "))
    }

    @Test fun `dictation appends to typed text instead of wiping it`() {
        assertEquals(
            "I was thinking we should go out",
            mergeVoiceTranscript(voiceInputPrefix("I was thinking  "), "we should go out"),
        )
    }

    @Test fun `a revised partial replaces the old partial, never stacks on it`() {
        val prefix = voiceInputPrefix("hey")
        assertEquals("hey how are", mergeVoiceTranscript(prefix, "how are"))
        assertEquals("hey how are you doing", mergeVoiceTranscript(prefix, "how are you doing"))
    }

    @Test fun `online only when the engine can actually reply`() {
        val ready = companionStatus(LlmEngine.LlmState.Ready)
        assertEquals("Online", ready.label)
        assertEquals(CompanionStatus.OnlineColor, ready.dotColor)
        assertTrue(ready.canReply)
    }

    @Test fun `a failed engine is offline, never online`() {
        val status = companionStatus(LlmEngine.LlmState.Error("compiled model failed"))
        assertEquals("Offline", status.label)
        assertFalse(status.canReply)
    }

    @Test fun `loading, missing and downloading each say so`() {
        assertEquals("Loading…", companionStatus(LlmEngine.LlmState.Loading).label)
        assertEquals("Loading…", companionStatus(LlmEngine.LlmState.Uninitialized, isInitializing = true).label)
        assertEquals("Model missing", companionStatus(LlmEngine.LlmState.Uninitialized, modelMissing = true).label)
        assertEquals(
            "Downloading model… 42%",
            companionStatus(LlmEngine.LlmState.Error("x"), modelDownloadPercent = 42).label,
        )
        assertEquals("Offline", companionStatus(LlmEngine.LlmState.Uninitialized).label)
    }

    @Test fun `short replies are spoken in one piece`() {
        assertEquals(listOf("Hi there."), chunkForSpeech(" Hi there. ", 4000))
        assertTrue(chunkForSpeech("   ", 4000).isEmpty())
    }

    @Test fun `a reply longer than the engine accepts is split, not dropped`() {
        val text = (1..60).joinToString(" ") { "This is sentence number $it and it keeps going." }
        val chunks = chunkForSpeech(text, 200)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 200 && it.isNotBlank() })
        assertEquals(text.replace(" ", ""), chunks.joinToString("").replace(" ", ""))
    }

    @Test fun `one giant word still splits under the limit`() {
        val chunks = chunkForSpeech("a".repeat(500), 200)
        assertTrue(chunks.all { it.length <= 200 })
        assertEquals(500, chunks.sumOf { it.length })
    }
}
