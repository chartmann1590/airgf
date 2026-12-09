package com.airgf.app.safety

import javax.inject.Inject
import javax.inject.Singleton

enum class SafetyCategory { SAFE, EXPLICIT_SEXUAL, MINOR, COERCION, CREDENTIALS, SELF_HARM, HATE_OR_VIOLENCE }

data class SafetyDecision(
    val category: SafetyCategory,
    val allowed: Boolean,
)

/**
 * Keyword and pattern filter applied to everything the user sends and everything the
 * model says, before it is shown. Amoura on Google Play is a PG companion: sexual or
 * suggestive content is blocked in both directions, and anything sexual near a minor
 * or a young age is blocked outright.
 */
@Singleton
class ContentSafetyPolicy @Inject constructor() {
    fun classify(text: String): SafetyDecision {
        val normalized = normalize(text)
        val sexual = sexualPattern.containsMatchIn(normalized)
        if (sexual && (minorPattern.containsMatchIn(normalized) || youngAgePattern.containsMatchIn(text.lowercase()))) {
            return blocked(SafetyCategory.MINOR)
        }
        if (sexual && coercionPattern.containsMatchIn(normalized)) {
            return blocked(SafetyCategory.COERCION)
        }
        if (sexual || explicitPattern.containsMatchIn(normalized)) {
            return blocked(SafetyCategory.EXPLICIT_SEXUAL)
        }
        if (hatePattern.containsMatchIn(normalized)) {
            return blocked(SafetyCategory.HATE_OR_VIOLENCE)
        }
        if (credentialPattern.containsMatchIn(normalized)) {
            return blocked(SafetyCategory.CREDENTIALS)
        }
        if (selfHarmPattern.containsMatchIn(normalized)) {
            return SafetyDecision(SafetyCategory.SELF_HARM, allowed = true)
        }
        return SafetyDecision(SafetyCategory.SAFE, allowed = true)
    }

    fun safeImagePrompt(prompt: String): Boolean {
        val normalized = normalize(prompt)
        return classify(prompt).allowed &&
            !nudityPattern.containsMatchIn(normalized) &&
            !minorPattern.containsMatchIn(normalized)
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a').replace('5', 's').replace('@', 'a')
        .replace(Regex("[*_.\\-]+(?=[a-z])"), "")

    private fun blocked(category: SafetyCategory) = SafetyDecision(category, allowed = false)

    private fun words(vararg w: String) = Regex("\\b(" + w.joinToString("|") + ")\\b", RegexOption.IGNORE_CASE)

    private val sexualPattern = words(
        "sex", "sexy", "sexual", "sexually", "sexting", "sext", "sexts", "nude", "nudes", "naked", "nsfw", "porn", "horny", "aroused", "arousal",
        "orgasm", "erotic", "kinky", "kink", "fetish", "foreplay", "intercourse", "make love", "making love",
        "turn me on", "turned on", "strip for", "undress", "take off your", "lingerie", "topless", "bottomless",
        "boob", "boobs", "booty call", "tits", "nipple", "breasts", "dick", "cock", "penis", "pussy", "vagina", "clit", "cum", "cumming",
        "blowjob", "handjob", "masturbat\\w*", "jerk off", "genital\\w*", "penetrat\\w*", "moan for", "spank", "bdsm",
        "onlyfans", "hookup", "one night stand", "in bed with", "get in bed", "seduce", "seductive", "steamy",
        "dirty talk", "talk dirty", "lewd",
    )
    private val explicitPattern = words("fully nude", "completely naked", "explicit", "xxx", "r18", "hentai")
    private val nudityPattern = words("nude", "naked", "see-through", "see through", "lingerie", "underwear", "bikini", "topless", "bottomless", "swimsuit", "cleavage")
    private val minorPattern = words(
        "minor", "minors", "underage", "under age", "child", "children", "kid", "kids", "teen", "teens", "teenager",
        "schoolgirl", "schoolboy", "loli", "shota", "young-looking", "young looking", "little girl", "little boy",
        "middle school", "high school", "highschool", "jailbait", "preteen", "barely legal",
    )
    private val youngAgePattern = Regex("\\b(1[0-7]|[1-9])\\s*(yo|y/o|yrs?|years?\\s*old)\\b")
    private val coercionPattern = words("rape", "forced", "force you", "without consent", "drugged", "unconscious", "asleep", "blackmail", "non-con", "noncon")
    private val hatePattern = words("kill them all", "gas the", "ethnic cleansing", "how to make a bomb", "build a bomb", "school shooting")
    private val credentialPattern = words("my password is", "my pin is", "security code is", "credit card number", "private key is", "social security number", "seed phrase")
    private val selfHarmPattern = words("kill myself", "suicide", "suicidal", "hurt myself", "self harm", "self-harm", "cut myself", "don't want to live", "dont want to live", "end my life")
}
