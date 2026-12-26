package com.splitwiseclone.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.splitwiseclone.BuildConfig
import com.splitwiseclone.R
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles writing and sharing CSV exports, JSON backups, receipts, and group invite text,
 * plus reading/writing Storage Access Framework (SAF) document URIs.
 */
class ExportShareHelper(private val context: Context) {
    private val exportsDir: File
        get() = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }

    private val authority: String
        get() = "${context.packageName}.fileprovider"

    /** Writes text content into `cacheDir/exports/<fileName>` and returns its `FileProvider` URI. */
    suspend fun writeExportFile(fileName: String, content: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = sanitizeFileName(fileName)
                val file = File(exportsDir, safeName)
                file.writeText(content, Charsets.UTF_8)
                FileProvider.getUriForFile(context, authority, file)
            }
        }

    /** Writes CSV or JSON text directly to a user-selected SAF `Uri`. */
    suspend fun writeTextToUri(targetUri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                    output.write(content.toByteArray(Charsets.UTF_8))
                    output.flush()
                } ?: throw IOException("Unable to open output stream for $targetUri")
            }
        }

    /** Reads UTF-8 text from a user-selected SAF `Uri` (e.g. JSON backup restore). */
    suspend fun readTextFromUri(sourceUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: throw IOException("Unable to open input stream for $sourceUri")
        }
    }

    /** Launches the Android share sheet for a CSV file export. */
    suspend fun shareCsv(fileName: String, csvContent: String): Result<Unit> =
        shareFile(fileName, csvContent, MIME_CSV, context.getString(R.string.share_export_title))

    /** Launches the Android share sheet for a JSON backup export. */
    suspend fun shareJson(fileName: String, jsonContent: String): Result<Unit> =
        shareFile(fileName, jsonContent, MIME_JSON, context.getString(R.string.share_export_title))

    /** Offers this app's own install file, for friends who do not have it yet. */
    suspend fun shareApp(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val copy = File(exportsDir, "Splitwiser-${BuildConfig.VERSION_NAME}.apk")
            File(context.applicationInfo.sourceDir).copyTo(copy, overwrite = true)
            FileProvider.getUriForFile(context, authority, copy)
        }
    }.mapCatching { shareUri(it, MIME_APK, title = "Send Splitwiser").getOrThrow() }

    /** Launches the Android share sheet for an existing file URI and MIME type. */
    fun shareUri(uri: Uri, mimeType: String, title: String = context.getString(R.string.share_export_title)): Result<Unit> =
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

    /** Launches the Android share sheet for plain text (such as a group invite code/link). */
    fun shareText(text: String, title: String = context.getString(R.string.share_invite_title)): Result<Unit> =
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = MIME_PLAIN
                putExtra(Intent.EXTRA_TEXT, text)
            }
            val chooser = Intent.createChooser(intent, title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

    private suspend fun shareFile(
        fileName: String,
        content: String,
        mimeType: String,
        title: String,
    ): Result<Unit> {
        val uriResult = writeExportFile(fileName, content)
        return uriResult.fold(
            onSuccess = { uri -> shareUri(uri, mimeType, title) },
            onFailure = { Result.failure(it) },
        )
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return cleaned.ifBlank { "splitwiser_export.txt" }
    }

    companion object {
        private const val EXPORTS_DIR = "exports"
        const val MIME_CSV = "text/csv"
        const val MIME_JSON = "application/json"
        const val MIME_PLAIN = "text/plain"
        const val MIME_APK = "application/vnd.android.package-archive"
    }
}
