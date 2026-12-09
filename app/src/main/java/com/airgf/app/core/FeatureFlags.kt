package com.airgf.app.core

/**
 * Store-safety switches. Romance ("Spicy") mode and on-device image generation are
 * turned off for Google Play: Play's AI-generated content and sexual content rules
 * leave no room for either on this account.
 */
object FeatureFlags {
    const val ROMANCE_MODE_ENABLED = false
    const val IMAGE_GENERATION_ENABLED = false
}
