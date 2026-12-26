package com.splitwiseclone.platform

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Manages receipt images stored privately under `filesDir/receipts/` and temporary camera capture
 * targets under `cacheDir/camera/` exposed via [FileProvider].
 */
class ReceiptStorage(private val context: Context) {
    private val receiptsDir: File
        get() = File(context.filesDir, RECEIPTS_DIR).apply { mkdirs() }

    private val cameraDir: File
        get() = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }

    private val authority: String
        get() = "${context.packageName}.fileprovider"

    /** Creates a temporary destination URI for `ActivityResultContracts.TakePicture`. */
    fun createCameraCaptureTarget(): CameraCaptureTarget {
        val file = File(cameraDir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, authority, file)
        return CameraCaptureTarget(file = file, contentUri = uri)
    }

    /** Copies any readable `content://` or `file://` URI into persistent internal storage. */
    suspend fun persistReceiptFromUri(sourceUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val mime = context.contentResolver.getType(sourceUri)
            val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                ?.takeIf { it.isNotBlank() }
                ?: "jpg"
            val destFile = File(receiptsDir, "receipt_${UUID.randomUUID()}.$ext")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw IOException("Unable to open receipt stream for $sourceUri")
            destFile.absolutePath
        }
    }

    /** Moves or copies a completed camera capture file into persistent internal storage. */
    suspend fun persistCameraCapture(target: CameraCaptureTarget): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!target.file.exists() || target.file.length() == 0L) {
                    throw IOException("Captured receipt image is empty or missing")
                }
                val destFile = File(receiptsDir, "receipt_${UUID.randomUUID()}.jpg")
                target.file.copyTo(destFile, overwrite = true)
                target.file.delete()
                destFile.absolutePath
            }
        }

    /** Resolves a stored receipt path or URI string into a `File` if it exists locally. */
    fun resolveLocalFile(receiptUri: String?): File? {
        if (receiptUri.isNullOrBlank()) return null
        val parsed = Uri.parse(receiptUri)
        val file = when (parsed.scheme) {
            null, "" -> File(receiptUri)
            "file" -> parsed.path?.let(::File)
            else -> null
        }
        return file?.takeIf { it.exists() && it.isFile }
    }

    /** Returns a shareable `FileProvider` URI for a locally stored receipt file. */
    fun getShareableUri(receiptUri: String?): Uri? {
        val file = resolveLocalFile(receiptUri) ?: return null
        return runCatching {
            FileProvider.getUriForFile(context, authority, file)
        }.getOrNull()
    }

    /** Deletes a locally stored receipt inside `filesDir/receipts/` if present. */
    suspend fun deleteReceipt(receiptUri: String?): Boolean = withContext(Dispatchers.IO) {
        val file = resolveLocalFile(receiptUri) ?: return@withContext false
        val canonicalReceipts = runCatching { receiptsDir.canonicalPath }.getOrNull() ?: return@withContext false
        val canonicalFile = runCatching { file.canonicalPath }.getOrNull() ?: return@withContext false
        if (!canonicalFile.startsWith(canonicalReceipts + File.separator)) return@withContext false
        file.delete()
    }

    /** For signing out: photos are not saved online, and belong to whoever was signed in. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) { receiptsDir.deleteRecursively() }

    data class CameraCaptureTarget(
        val file: File,
        val contentUri: Uri,
    )

    companion object {
        private const val RECEIPTS_DIR = "receipts"
        private const val CAMERA_DIR = "camera"
    }
}
