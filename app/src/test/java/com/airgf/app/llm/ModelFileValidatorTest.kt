package com.airgf.app.llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ModelFileValidatorTest {
    private fun tempModel(bytes: Int): File {
        val dir = Files.createTempDirectory("model-test").toFile()
        return File(dir, "gemma.litertlm").apply { writeBytes(ByteArray(bytes)) }
    }

    @Test fun `truncated model is invalid`() {
        assertFalse(ModelFileValidator.isValid(tempModel(500), expectedSizeBytes = 1000))
    }

    @Test fun `exact size model is valid`() {
        assertTrue(ModelFileValidator.isValid(tempModel(1000), expectedSizeBytes = 1000))
    }

    @Test fun `recorded verified size wins over build-time size`() {
        val file = tempModel(1200)
        ModelFileValidator.recordVerifiedSize(file)
        assertTrue(ModelFileValidator.isValid(file, expectedSizeBytes = 1000))
        file.writeBytes(ByteArray(1100))
        assertFalse(ModelFileValidator.isValid(file, expectedSizeBytes = 1000))
    }

    @Test fun `download must match content length exactly`() {
        assertFalse(ModelFileValidator.isCompleteDownload(999, contentLength = 1000, expectedSizeBytes = 1000))
        assertTrue(ModelFileValidator.isCompleteDownload(1000, contentLength = 1000, expectedSizeBytes = 900))
        assertFalse(ModelFileValidator.isCompleteDownload(999, contentLength = -1, expectedSizeBytes = 1000))
    }
}
