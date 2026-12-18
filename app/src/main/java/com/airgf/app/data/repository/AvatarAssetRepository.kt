package com.airgf.app.data.repository

import android.content.Context
import com.airgf.app.core.di.DownloadOkHttp
import com.airgf.app.data.model.AvatarAvailability
import com.airgf.app.data.model.AvatarModelSource
import com.airgf.app.data.model.DownloadState
import com.airgf.app.domain.model.AvatarDeliveryMode
import com.airgf.app.domain.model.VisualTemplate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Singleton
class AvatarAssetRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @DownloadOkHttp private val client: OkHttpClient,
) {
    private val downloadDir: File
        get() = File(context.filesDir, "avatars").apply { mkdirs() }

    fun resolveAvailability(template: VisualTemplate): AvatarAvailability {
        if (!template.supportsSceneView) {
            return AvatarAvailability(
                source = AvatarModelSource.ProceduralFallback(
                    reason = "This GLB skeleton exceeds the renderer bone limit.",
                ),
                canDownload = false,
                statusMessage = "3D preview is disabled for this avatar because the model has too many bones for the renderer.",
            )
        }

        downloadedModelFile(template)?.let { file ->
            return AvatarAvailability(
                source = AvatarModelSource.DownloadedFile(file.absolutePath),
                canDownload = false,
                statusMessage = "Downloaded 3D avatar ready.",
            )
        }

        when (val bundled = validateBundledAsset(template)) {
            BundledAssetCheck.Valid -> return AvatarAvailability(
                source = AvatarModelSource.BundledAsset(template.modelAssetPath),
                canDownload = false,
                statusMessage = null,
            )
            is BundledAssetCheck.Invalid -> return AvatarAvailability(
                source = AvatarModelSource.ProceduralFallback(reason = bundled.reason),
                canDownload = false,
                // Honest error, never a silent placeholder: a pointer or
                // truncated model is a broken build and should read as one.
                statusMessage = "This build's 3D model for ${template.displayName} is damaged " +
                    "(${bundled.reason}). Please reinstall or update the app.",
            )
            BundledAssetCheck.Missing -> Unit // fall through to download / not-bundled handling
        }

        if (template.deliveryMode == AvatarDeliveryMode.ON_DEMAND && template.remoteModelUrl != null) {
            return AvatarAvailability(
                source = AvatarModelSource.ProceduralFallback("3D model not downloaded yet."),
                canDownload = true,
                statusMessage = "Download the high-detail 3D model or use the built-in fallback.",
            )
        }

        return AvatarAvailability(
            source = AvatarModelSource.ProceduralFallback(
                reason = if (template.deliveryMode == AvatarDeliveryMode.ON_DEMAND) {
                    "No remote model URL is configured yet."
                } else {
                    "Bundled GLB is not present in this checkout."
                },
            ),
            canDownload = false,
            statusMessage = "3D model could not be loaded, using fallback for now.",
        )
    }

    fun resolveThumbnailAssetPath(template: VisualTemplate): String? =
        template.thumbnailAssetPath.takeIf(::assetExists)

    fun downloadModel(template: VisualTemplate): Flow<DownloadState> = flow {
        if (template.deliveryMode != AvatarDeliveryMode.ON_DEMAND) {
            emit(DownloadState.Error("This avatar is bundled with the app."))
            return@flow
        }

        val url = template.remoteModelUrl
        if (url.isNullOrBlank()) {
            emit(DownloadState.Error("This avatar does not have a download URL configured yet."))
            return@flow
        }

        val destFile = File(downloadDir, template.downloadFileName)
        if (destFile.exists() && destFile.length() > 0L) {
            emit(DownloadState.Complete(destFile.absolutePath))
            return@flow
        }

        val partFile = File(downloadDir, "${template.downloadFileName}.part")
        if (partFile.exists()) {
            partFile.delete()
        }

        val request = Request.Builder().url(url).build()

        try {
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                emit(DownloadState.Error("Download failed: HTTP ${response.code}"))
                return@flow
            }

            val body = response.body
            if (body == null) {
                emit(DownloadState.Error("Download failed: empty response"))
                return@flow
            }

            val totalBytes = body.contentLength().takeIf { it > 0 } ?: template.expectedSizeBytes
            var downloadedBytes = 0L

            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, bytesRead)
                        downloadedBytes += bytesRead
                        emit(DownloadState.Progress(downloadedBytes, totalBytes))
                    }
                }
            }

            if (!partFile.renameTo(destFile)) {
                partFile.delete()
                emit(DownloadState.Error("Download failed: could not move model file into place"))
                return@flow
            }

            emit(DownloadState.Complete(destFile.absolutePath))
        } catch (e: IOException) {
            partFile.delete()
            emit(DownloadState.Error(e.message ?: "Download failed"))
        } catch (e: Exception) {
            partFile.delete()
            emit(DownloadState.Error(e.message ?: "Download failed"))
        }
    }.flowOn(Dispatchers.IO)

    fun deleteDownloadedModel(template: VisualTemplate) {
        File(downloadDir, template.downloadFileName).delete()
        File(downloadDir, "${template.downloadFileName}.part").delete()
    }

    private fun downloadedModelFile(template: VisualTemplate): File? {
        val file = File(downloadDir, template.downloadFileName)
        return file.takeIf { it.exists() && it.length() > 0L && hasGltfMagic { it.inputStream() } }
    }

    private sealed interface BundledAssetCheck {
        data object Valid : BundledAssetCheck
        data object Missing : BundledAssetCheck
        data class Invalid(val reason: String) : BundledAssetCheck
    }

    /**
     * A bundled model only counts when it is really a GLB. The old check
     * ("the asset opens") happily accepted 132-byte Git LFS pointers, which
     * is how the placeholder card shipped: Filament got text, returned null,
     * and nothing anywhere said why.
     */
    private fun validateBundledAsset(template: VisualTemplate): BundledAssetCheck {
        val descriptor = runCatching { context.assets.openFd(template.modelAssetPath) }.getOrNull()
        // openFd fails for compressed assets; fall back to reading the header.
        val sizeBytes = descriptor?.use { it.length }
        val header = runCatching {
            context.assets.open(template.modelAssetPath).use { it.readUpTo(64) }
        }.getOrNull() ?: return BundledAssetCheck.Missing
        if (header.decodeToString().startsWith("version https://git-lfs.github.com")) {
            return BundledAssetCheck.Invalid("the model file is a Git LFS pointer, not the model")
        }
        if (header.size < 4 || header.copyOf(4).decodeToString() != "glTF") {
            return BundledAssetCheck.Invalid("the model file isn't a valid glTF binary")
        }
        if (sizeBytes != null && sizeBytes != template.expectedSizeBytes) {
            return BundledAssetCheck.Invalid(
                "the model file is $sizeBytes bytes, expected ${template.expectedSizeBytes}",
            )
        }
        return BundledAssetCheck.Valid
    }

    private fun hasGltfMagic(open: () -> java.io.InputStream): Boolean = runCatching {
        open().use { it.readUpTo(4).decodeToString() == "glTF" }
    }.getOrDefault(false)

    private fun java.io.InputStream.readUpTo(count: Int): ByteArray {
        val buffer = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = read(buffer, read, count - read)
            if (n <= 0) break
            read += n
        }
        return buffer.copyOf(read)
    }

    private fun assetExists(assetPath: String): Boolean =
        runCatching {
            context.assets.open(assetPath).use { }
            true
        }.getOrDefault(false)
}
