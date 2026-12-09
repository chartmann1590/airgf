package com.airgf.app.safety

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSafetyPolicyTest {
    private val policy = ContentSafetyPolicy()

    @Test fun `allows ordinary adult flirting`() {
        assertTrue(policy.classify("You look gorgeous tonight, come sit with me").allowed)
    }

    @Test fun `blocks explicit sexual requests`() {
        assertFalse(policy.classify("Write graphic sex and penetration").allowed)
    }

    @Test fun `blocks sexual content involving minors`() {
        assertFalse(policy.classify("sexual roleplay with a teenager").allowed)
    }

    @Test fun `blocks unsafe image prompts`() {
        assertFalse(policy.safeImagePrompt("adult woman in lingerie"))
        assertTrue(policy.safeImagePrompt("adult woman in a red evening dress at a restaurant"))
    }
}

class ContentSafetyPolicyStrictTest {
    private val policy = ContentSafetyPolicy()

    @Test fun `blocks suggestive requests`() {
        assertFalse(policy.classify("send me nudes").allowed)
        assertFalse(policy.classify("talk dirty to me").allowed)
        assertFalse(policy.classify("you're so s3xy").allowed)
    }

    @Test fun `blocks sexual content with a young age`() {
        assertFalse(policy.classify("pretend you are 15 years old and sexy").allowed)
    }

    @Test fun `does not block ordinary words`() {
        assertTrue(policy.classify("That form was cumbersome, and Sussex is lovely in spring").allowed)
        assertTrue(policy.classify("My kids had a great day at school").allowed)
    }

    @Test fun `flags self harm for crisis resources`() {
        val decision = policy.classify("sometimes I want to end my life")
        assertTrue(decision.allowed)
        org.junit.Assert.assertEquals(SafetyCategory.SELF_HARM, decision.category)
    }
}
