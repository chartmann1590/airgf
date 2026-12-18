package com.airgf.app.presentation.components

import androidx.compose.ui.graphics.Color
import com.airgf.app.llm.LlmEngine

/**
 * The one honest answer to "can she reply right now?", shared by every
 * screen that shows a presence dot or label.
 *
 * Green "Online" means the engine is Ready and a reply really is possible.
 * Everything else says what is actually happening: the model is loading,
 * downloading, missing from the device, or the engine failed and she is
 * offline until it's fixed. No screen gets to paint its own always-green dot.
 */
data class CompanionStatus(
    val label: String,
    val dotColor: Color,
    val canReply: Boolean,
) {
    companion object {
        val OnlineColor = Color(0xFF4CAF50)
        val BusyColor = Color(0xFFF4D06F)
        val OfflineColor = Color(0xFF87918F)
        val ProblemColor = Color(0xFFFF6F61)
    }
}

fun companionStatus(
    llmState: LlmEngine.LlmState,
    isInitializing: Boolean = false,
    modelMissing: Boolean = false,
    modelDownloadPercent: Int? = null,
): CompanionStatus = when {
    llmState is LlmEngine.LlmState.Ready ->
        CompanionStatus("Online", CompanionStatus.OnlineColor, canReply = true)
    modelDownloadPercent != null ->
        CompanionStatus("Downloading model… $modelDownloadPercent%", CompanionStatus.BusyColor, canReply = false)
    modelMissing ->
        CompanionStatus("Model missing", CompanionStatus.ProblemColor, canReply = false)
    isInitializing || llmState is LlmEngine.LlmState.Loading ->
        CompanionStatus("Loading…", CompanionStatus.BusyColor, canReply = false)
    // Error, or never started with nothing in flight: she can't reply.
    else -> CompanionStatus("Offline", CompanionStatus.OfflineColor, canReply = false)
}
