package com.pocketrag.core.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Streams a `.task` model file from an HTTPS URL into the app-private models directory.
 *
 * Output goes to `getExternalFilesDir("models")` so users can also see and manage
 * the file from any file manager (Android/data/com.pocketrag.app/files/models).
 */
object ModelDownloader {

    private const val TAG = "ModelDownloader"
    private const val BUFFER_SIZE = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000

    sealed interface Progress {
        data class Running(val downloadedBytes: Long, val totalBytes: Long) : Progress
        data class Done(val path: String) : Progress
        data class Failed(val message: String) : Progress
    }

    /**
     * Downloads [url] to a file in the models directory. The file name is derived from
     * [preferredFileName] (sanitized) or the URL's last path segment, and must end with
     * `.task`. Streams Progress.Running events, then a final Progress.Done or Failed.
     */
    fun download(
        context: Context,
        url: String,
        preferredFileName: String?,
    ): Flow<Progress> = flow<Progress> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            emit(Progress.Failed("Use an http(s) URL.")); return@flow
        }

        val modelsDir = ensureModelsDir(context)
        val fileName = resolveFileName(preferredFileName, cleanUrl)
        if (!fileName.endsWith(".task", ignoreCase = true)) {
            emit(Progress.Failed("Only .task files are supported."))
            return@flow
        }
        val outFile = File(modelsDir, fileName)
        if (outFile.exists()) {
            emit(Progress.Failed("A file named $fileName already exists. Delete it first."))
            return@flow
        }

        // Use a .part file so a partial download isn't accidentally loaded as a model.
        val tmpFile = File(modelsDir, "$fileName.part")
        tmpFile.delete()

        var conn: HttpURLConnection? = null
        // Track the failure outside the try/catch — emitting from inside catch violates
        // Flow context preservation. We emit AFTER the catch instead.
        var failureMessage: String? = null
        try {
            conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                failureMessage = "Server returned HTTP $code." +
                    (if (code == 401 || code == 403) " If this is a Gemma model, accept the license on Hugging Face first." else "")
            } else {
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(BUFFER_SIZE)
                        var downloaded = 0L
                        var lastEmit = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 100) {
                                lastEmit = now
                                emit(Progress.Running(downloaded, total))
                            }
                        }
                        output.flush()
                    }
                }
                if (!tmpFile.renameTo(outFile)) {
                    failureMessage = "Could not finalize download (rename failed)."
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Download failed", t)
            failureMessage = t.message ?: "Download failed."
        } finally {
            conn?.disconnect()
        }

        if (failureMessage != null) {
            tmpFile.delete()
            emit(Progress.Failed(failureMessage))
        } else {
            Log.i(TAG, "Downloaded $cleanUrl → ${outFile.absolutePath} (${outFile.length()} bytes)")
            emit(Progress.Done(outFile.absolutePath))
        }
    }.flowOn(Dispatchers.IO)

    private fun ensureModelsDir(context: Context): File {
        val dir = context.getExternalFilesDir("models")
            ?: File(context.filesDir, "models").also { it.mkdirs() }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun resolveFileName(preferred: String?, url: String): String {
        val fromPreferred = preferred?.let(::sanitize)?.takeIf { it.isNotBlank() }
        if (fromPreferred != null) {
            return if (fromPreferred.endsWith(".task", ignoreCase = true)) fromPreferred
            else "$fromPreferred.task"
        }
        // Strip query string and pull the last path segment.
        val noQuery = url.substringBefore('?')
        val last = noQuery.substringAfterLast('/').ifBlank { "model.task" }
        return sanitize(last).ifBlank { "model.task" }
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
}
