package com.airgf.app.llm

import java.io.File

/**
 * A model file is only trustworthy when its size is exactly what a verified
 * download produced. The old check accepted any non-empty .litertlm, so a
 * truncated download passed validation forever and the engine could never
 * start (Google Play removal, 2026-12-18: "unresponsive app").
 *
 * The expected size comes from a sidecar written after a download whose byte
 * count matched the server's Content-Length, falling back to the exact size
 * known at build time for installs that predate the sidecar.
 */
object ModelFileValidator {
    fun sidecarFile(modelFile: File): File = File(modelFile.parentFile, "${modelFile.name}.size")

    fun recordedSize(modelFile: File): Long? =
        sidecarFile(modelFile).takeIf { it.exists() }
            ?.let { runCatching { it.readText().trim().toLong() }.getOrNull() }
            ?.takeIf { it > 0 }

    fun isValid(modelFile: File, expectedSizeBytes: Long): Boolean {
        if (!modelFile.exists() || !modelFile.name.endsWith(".litertlm", ignoreCase = true)) return false
        val expected = recordedSize(modelFile) ?: expectedSizeBytes
        return modelFile.length() == expected
    }

    /** True when a finished download received every byte the server promised. */
    fun isCompleteDownload(downloadedBytes: Long, contentLength: Long, expectedSizeBytes: Long): Boolean =
        if (contentLength > 0) downloadedBytes == contentLength else downloadedBytes == expectedSizeBytes

    fun recordVerifiedSize(modelFile: File) {
        runCatching { sidecarFile(modelFile).writeText(modelFile.length().toString()) }
    }

    fun deleteModelAndSidecar(modelFile: File) {
        modelFile.delete()
        sidecarFile(modelFile).delete()
    }
}
