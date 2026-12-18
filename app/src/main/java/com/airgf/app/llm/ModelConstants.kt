package com.airgf.app.llm

object ModelConstants {
    // Pinned Hugging Face revisions (2026-12-18, post Dec-14 re-export).
    // NEVER resolve/main: Google replaced both files in place on 2026-12-14
    // (externalized weights, odml.rope) and the old 0.14 runtime could not
    // compile them. Model revision + LiteRT-LM version (0.21.0) change only
    // together, with a device test. Exact sizes verified via X-Linked-Size
    // / Content-Length at these SHAs.
    const val MODEL_URL =
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm"
    const val MODEL_FILENAME = "gemma-4-e2b.litertlm"
    const val MODEL_DISPLAY_NAME = "Gemma 4 E2B"
    const val EXPECTED_SIZE_BYTES = 2_481_831_936L // exact Content-Length from Hugging Face, verified 2026-12-18
    const val MIN_FREE_SPACE_BYTES = 3_221_225_472L // 3 GB
}

enum class ModelVariant(
    val displayName: String,
    val url: String,
    val filename: String,
    val expectedSizeBytes: Long,
    val minimumFreeSpaceBytes: Long,
    val qualityDescription: String,
) {
    E2B(
        displayName = "Gemma 4 E2B",
        url = ModelConstants.MODEL_URL,
        filename = ModelConstants.MODEL_FILENAME,
        expectedSizeBytes = ModelConstants.EXPECTED_SIZE_BYTES,
        minimumFreeSpaceBytes = ModelConstants.MIN_FREE_SPACE_BYTES,
        qualityDescription = "Best compatibility and speed",
    ),
    E4B(
        displayName = "Gemma 4 E4B",
        url = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/b36a48015f01c40eb6f973fc4dd3b7e67d1f734e/gemma-4-E4B-it.litertlm",
        filename = "gemma-4-e4b.litertlm",
        expectedSizeBytes = 3_486_040_064L, // exact Content-Length from Hugging Face, verified 2026-12-18
        minimumFreeSpaceBytes = 6_000_000_000L,
        qualityDescription = "Higher quality for powerful phones",
    ),
}
