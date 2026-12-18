package com.airgf.app.llm

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelReplyTextTest {
    @Test
    fun `drops the stray comma line caught on the Pixel`() {
        assertEquals(
            "Of course, I do! You're Alex.",
            cleanModelReply(",\n\nOf course, I do! You're Alex."),
        )
    }

    @Test
    fun `drops a separator glued to the first word`() {
        assertEquals("Hey there!", cleanModelReply(", Hey there!"))
        assertEquals("Hey there!", cleanModelReply(";:\nHey there!"))
    }

    @Test
    fun `keeps legitimate openings`() {
        assertEquals("\"Hi,\" she said.", cleanModelReply("\"Hi,\" she said."))
        assertEquals("*smiles* Hey!", cleanModelReply("*smiles* Hey!"))
        assertEquals("...maybe.", cleanModelReply("...maybe."))
        assertEquals("💚 Hey Alex!", cleanModelReply("💚 Hey Alex!"))
        assertEquals("3 trails come to mind.", cleanModelReply("  3 trails come to mind.  "))
    }

    @Test
    fun `leaves punctuation inside the reply alone`() {
        assertEquals("Hey!\n\n,\n\nStill here.", cleanModelReply("Hey!\n\n,\n\nStill here."))
    }

    @Test
    fun `blank and punctuation-only replies stay empty for the error path`() {
        assertEquals("", cleanModelReply("  \n "))
        assertEquals("", cleanModelReply(","))
    }
}
