package com.example.platform

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Copies user-selected local images/attachments into app-private storage (filesDir/attachments).
 * Zero cloud uploads — Room stores only the returned local path.
 */
object LocalMediaStorage {
    fun saveUriToPrivateStorage(context: Context, uri: Uri, extension: String = "jpg"): String? {
        return try {
            val dir = File(context.filesDir, "attachments").apply { mkdirs() }
            val dest = File(dir, "mwq_${UUID.randomUUID()}.$extension")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (dest.exists() && dest.length() > 0) dest.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    fun copyUriToPrivateDir(context: Context, uri: Uri, subfolder: String = "attachments", prefix: String = "mwq"): String? {
        return try {
            val dir = File(context.filesDir, subfolder).apply { mkdirs() }
            val ext = context.contentResolver.getType(uri)?.substringAfterLast('/')?.takeIf { it.length in 1..6 } ?: "bin"
            val dest = File(dir, "${prefix}_${UUID.randomUUID().toString().take(8)}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            if (dest.exists() && dest.length() > 0) dest.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    fun deleteLocalFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }
}
