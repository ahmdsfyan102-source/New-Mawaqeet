package com.example.platform

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import com.example.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupInspectionResult(
    val isEncrypted: Boolean,
    val isZipArchive: Boolean,
    val schemaVersion: Int,
    val createdAtMillis: Long,
    val checksumValid: Boolean,
    val attachmentCount: Int,
    val countsSummary: String,
    val rawJson: String?,
    val archiveBytes: ByteArray? = null
)

/**
 * Local SAF Backup & Restore engine (zero cloud, no Wi-Fi/charging restrictions):
 * - Exports a versioned ZIP archive (manifest.json + database.json + files/<id>_<name>)
 *   bundling actual binary attachments for note_attachments, trip_attachments,
 *   occasions.coverImagePath, and occasion_attachments using stable relative archive IDs.
 * - Optional AES-256-GCM encryption wrapper ("MWQB" header, zero password recovery).
 * - Guards against ZIP path traversal (Zip Slip) on restore.
 * - Backward-compatible inspect & restore for legacy plain JSON / MWQB v2 payloads.
 * - Transactional Replace vs Merge modes preserving trash rows and rewriting local file paths.
 */
object LocalBackupManager {
    const val ARCHIVE_SCHEMA_VERSION = 3
    private const val ENTRY_MANIFEST = "manifest.json"
    private const val ENTRY_DATABASE = "database.json"
    private const val FILES_PREFIX = "files/"
    private const val MAX_ENTRY_BYTES = 50L * 1024L * 1024L // 50 MB guard per attachment entry

    private data class AttachmentRef(
        val table: String,
        val column: String,
        val archiveEntry: String,
        val originalPath: String,
        val subfolder: String
    )

    suspend fun exportToUri(
        context: Context,
        db: MawaqeetDatabase,
        uri: Uri,
        password: String?,
        displayNameOverride: String? = null
    ): Result<BackupMetadataEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val archiveBytes = buildZipArchiveBytes(context, db)
            val encrypted = !password.isNullOrBlank()
            val finalBytes = if (encrypted) LocalCrypto.encryptBytes(archiveBytes, password!!) else archiveBytes

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(finalBytes)
                out.flush()
            } ?: error("تعذّر فتح ملف الوجهة للكتابة.")

            val ext = if (encrypted) "mwqb" else "mwqzip"
            val name = displayNameOverride ?: "mawaqeet_backup_${System.currentTimeMillis()}.$ext"
            BackupMetadataEntity(
                displayName = name,
                uriString = uri.toString(),
                sizeBytes = finalBytes.size.toLong(),
                isEncrypted = encrypted,
                schemaVersion = ARCHIVE_SCHEMA_VERSION,
                status = "SUCCESS"
            )
        }
    }

    internal fun buildZipArchiveBytes(context: Context, db: MawaqeetDatabase): ByteArray {
        val tables = JSONObject()
        val tableNames = exportableTables()
        val sdb = db.openHelper.readableDatabase
        val bundledFiles = mutableListOf<AttachmentRef>()
        var nextFileId = 1

        fun registerFile(table: String, column: String, rawPath: String?, subfolder: String): String? {
            if (rawPath.isNullOrBlank()) return null
            val f = File(rawPath)
            if (!f.exists() || !f.isFile || f.length() <= 0L || f.length() > MAX_ENTRY_BYTES) return null
            val safeName = sanitizeEntryFileName(f.name)
            val entry = "$FILES_PREFIX${nextFileId++}_$safeName"
            bundledFiles.add(AttachmentRef(table, column, entry, rawPath, subfolder))
            return entry
        }

        tableNames.forEach { tbl ->
            val arr = JSONArray()
            sdb.query("SELECT * FROM $tbl").use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    for (i in 0 until cursor.columnCount) {
                        val col = cursor.getColumnName(i)
                        when (cursor.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> row.put(col, JSONObject.NULL)
                            Cursor.FIELD_TYPE_INTEGER -> row.put(col, cursor.getLong(i))
                            Cursor.FIELD_TYPE_FLOAT -> row.put(col, cursor.getDouble(i))
                            Cursor.FIELD_TYPE_STRING -> {
                                val strVal = cursor.getString(i)
                                // Rewrite known local file columns to stable relative archive IDs
                                val archiveId = when {
                                    tbl == "note_attachments" && col == "localPath" -> registerFile(tbl, col, strVal, "notes")
                                    tbl == "trip_attachments" && col == "localPath" -> registerFile(tbl, col, strVal, "trips")
                                    tbl == "occasion_attachments" && col == "localPath" -> registerFile(tbl, col, strVal, "occasions")
                                    tbl == "occasions" && col == "coverImagePath" -> registerFile(tbl, col, strVal, "occasions")
                                    else -> null
                                }
                                row.put(col, archiveId ?: strVal)
                            }
                            Cursor.FIELD_TYPE_BLOB -> row.put(
                                col,
                                Base64.encodeToString(cursor.getBlob(i), Base64.NO_WRAP)
                            )
                        }
                    }
                    arr.put(row)
                }
            }
            tables.put(tbl, arr)
        }

        val createdAt = System.currentTimeMillis()
        val payloadStr = tables.toString()
        val checksum = sha256Hex(payloadStr.toByteArray(Charsets.UTF_8))

        val dbRoot = JSONObject().apply {
            put("schemaVersion", ARCHIVE_SCHEMA_VERSION)
            put("createdAtMillis", createdAt)
            put("checksumSha256", checksum)
            put("tables", tables)
        }

        val fileMapArr = JSONArray()
        bundledFiles.forEach { ref ->
            fileMapArr.put(
                JSONObject().apply {
                    put("entry", ref.archiveEntry)
                    put("subfolder", ref.subfolder)
                    put("table", ref.table)
                    put("column", ref.column)
                }
            )
        }

        val manifest = JSONObject().apply {
            put("format", "MAWAQEET_ARCHIVE")
            put("schemaVersion", ARCHIVE_SCHEMA_VERSION)
            put("createdAtMillis", createdAt)
            put("checksumSha256", checksum)
            put("attachmentCount", bundledFiles.size)
            put("files", fileMapArr)
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry(ENTRY_MANIFEST))
            zos.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ENTRY_DATABASE))
            zos.write(dbRoot.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            bundledFiles.forEach { ref ->
                val f = File(ref.originalPath)
                if (f.exists() && f.isFile) {
                    zos.putNextEntry(ZipEntry(ref.archiveEntry))
                    f.inputStream().use { input -> input.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return baos.toByteArray()
    }

    suspend fun inspectUri(
        context: Context,
        uri: Uri,
        password: String?
    ): Result<BackupInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("تعذّر قراءة ملف النسخة الاحتياطية.")
            inspectBytes(bytes, password)
        }
    }

    fun inspectBytes(bytes: ByteArray, password: String?): BackupInspectionResult {
        val isEnc = LocalCrypto.isEncryptedBackup(bytes)
        if (isEnc && password.isNullOrBlank()) {
            return BackupInspectionResult(
                isEncrypted = true,
                isZipArchive = false,
                schemaVersion = ARCHIVE_SCHEMA_VERSION,
                createdAtMillis = 0L,
                checksumValid = false,
                attachmentCount = 0,
                countsSummary = "نسخة مشفّرة — أدخل كلمة المرور للفحص والاستعادة.",
                rawJson = null,
                archiveBytes = null
            )
        }
        val plain = if (isEnc) {
            LocalCrypto.decryptBytes(bytes, password!!) ?: error("كلمة المرور غير صحيحة أو الملف تالف.")
        } else bytes

        val isZip = isZipMagic(plain)
        var jsonStr: String? = null
        var attachmentCount = 0

        if (isZip) {
            ZipInputStream(ByteArrayInputStream(plain)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    validateZipEntryName(entry.name)
                    when {
                        entry.name == ENTRY_DATABASE -> {
                            jsonStr = readLimitedBytes(zis, MAX_ENTRY_BYTES).toString(Charsets.UTF_8)
                        }
                        entry.name.startsWith(FILES_PREFIX) && !entry.isDirectory -> {
                            attachmentCount++
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            if (jsonStr == null) error("الأرشيف لا يحتوي على قاعدة بيانات صالحة ($ENTRY_DATABASE).")
        } else {
            // Backward-compatible legacy JSON / MWQB v2 payload
            jsonStr = String(plain, Charsets.UTF_8)
        }

        val root = JSONObject(jsonStr!!)
        val tables = root.getJSONObject("tables")
        val storedHash = root.optString("checksumSha256", "")
        val actualHash = sha256Hex(tables.toString().toByteArray(Charsets.UTF_8))
        val notesCount = tables.optJSONArray("notes")?.length() ?: 0
        val tasksCount = tables.optJSONArray("tasks")?.length() ?: 0
        val eventsCount = tables.optJSONArray("calendar_events")?.length() ?: 0
        val tripsCount = tables.optJSONArray("trips")?.length() ?: 0
        val attLabel = if (isZip) " • مرفقات: $attachmentCount" else ""
        val summary = "ملاحظات: $notesCount • مهام: $tasksCount • مواعيد: $eventsCount • رحلات: $tripsCount$attLabel"

        return BackupInspectionResult(
            isEncrypted = isEnc,
            isZipArchive = isZip,
            schemaVersion = root.optInt("schemaVersion", 1),
            createdAtMillis = root.optLong("createdAtMillis", 0L),
            checksumValid = storedHash.isBlank() || storedHash.equals(actualHash, ignoreCase = true),
            attachmentCount = attachmentCount,
            countsSummary = summary,
            rawJson = jsonStr,
            archiveBytes = if (isZip) plain else null
        )
    }

    suspend fun restoreFromInspection(
        context: Context,
        db: MawaqeetDatabase,
        inspection: BackupInspectionResult,
        replaceExisting: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val rawJson = inspection.rawJson ?: error("لا توجد بيانات صالحة للاستعادة.")
            val extractedPaths = if (inspection.isZipArchive && inspection.archiveBytes != null) {
                extractArchiveFilesSafely(context, inspection.archiveBytes)
            } else emptyMap()
            restoreFromJsonInternal(db, rawJson, replaceExisting, extractedPaths)
        }
    }

    suspend fun restoreFromJson(
        db: MawaqeetDatabase,
        rawJson: String,
        replaceExisting: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            restoreFromJsonInternal(db, rawJson, replaceExisting, emptyMap())
        }
    }

    internal fun extractArchiveFilesSafely(context: Context, zipBytes: ByteArray): Map<String, String> {
        val baseDir = File(context.filesDir, "restored_attachments").apply { mkdirs() }
        val baseCanonical = baseDir.canonicalPath + File.separator
        val map = mutableMapOf<String, String>()

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                validateZipEntryName(name)
                if (name.startsWith(FILES_PREFIX) && !entry.isDirectory) {
                    val fileName = name.removePrefix(FILES_PREFIX)
                    val target = File(baseDir, sanitizeEntryFileName(fileName))
                    val targetCanonical = target.canonicalPath
                    if (!targetCanonical.startsWith(baseCanonical)) {
                        throw SecurityException("محاولة اختراق مسار مرفوضة في الأرشيف: $name")
                    }
                    FileOutputStream(target).use { out ->
                        copyLimited(zis, out, MAX_ENTRY_BYTES)
                    }
                    map[name] = target.absolutePath
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private suspend fun restoreFromJsonInternal(
        db: MawaqeetDatabase,
        rawJson: String,
        replaceExisting: Boolean,
        extractedPaths: Map<String, String>
    ): Int {
        val root = JSONObject(rawJson)
        val tables = root.getJSONObject("tables")
        val allowed = exportableTables().toSet()
        var inserted = 0

        db.withTransaction {
            val sdb = db.openHelper.writableDatabase
            if (replaceExisting) {
                allowed.forEach { tbl -> sdb.execSQL("DELETE FROM $tbl") }
            }
            val keys = tables.keys()
            while (keys.hasNext()) {
                val tbl = keys.next()
                if (tbl !in allowed) continue
                val arr = tables.optJSONArray(tbl) ?: continue
                for (i in 0 until arr.length()) {
                    val row = arr.getJSONObject(i)
                    val cols = mutableListOf<String>()
                    val vals = mutableListOf<Any?>()
                    val rKeys = row.keys()
                    while (rKeys.hasNext()) {
                        val c = rKeys.next()
                        cols.add(c)
                        val v = row.get(c)
                        val resolved = when {
                            v == JSONObject.NULL -> null
                            v is String && v.startsWith(FILES_PREFIX) && v in extractedPaths -> extractedPaths[v]
                            else -> v
                        }
                        vals.add(resolved)
                    }
                    if (cols.isEmpty()) continue
                    val placeholders = cols.joinToString(",") { "?" }
                    val sql = "INSERT OR REPLACE INTO $tbl (${cols.joinToString(",")}) VALUES ($placeholders)"
                    sdb.execSQL(sql, vals.toTypedArray())
                    inserted++
                }
            }
        }
        return inserted
    }

    internal fun validateZipEntryName(entryName: String) {
        if (entryName.isBlank() ||
            entryName.contains("..") ||
            entryName.startsWith("/") ||
            entryName.startsWith("\\") ||
            entryName.contains('\u0000')
        ) {
            throw SecurityException("مسار ملف غير آمن داخل الأرشيف: $entryName")
        }
    }

    private fun sanitizeEntryFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.ifBlank { "file.bin" }.take(80)
    }

    private fun isZipMagic(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte()) &&
            (bytes[3] == 0x04.toByte() || bytes[3] == 0x06.toByte())
    }

    private fun readLimitedBytes(zis: ZipInputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        copyLimited(zis, out, maxBytes)
        return out.toByteArray()
    }

    private fun copyLimited(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long) {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) error("حجم أحد الملفات داخل الأرشيف يتجاوز الحد المسموح (50 م.ب).")
            output.write(buf, 0, read)
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun exportableTables() = listOf(
        "app_settings", "prayer_configs", "sunnah_rawatib_progress", "dhikr_items", "tasbeeh_items",
        "time_block_categories", "calendar_events", "tasks", "task_folders", "task_categories",
        "task_category_cross_ref", "task_projects", "task_history", "notes", "note_folders",
        "note_folder_cross_ref", "note_labels", "note_label_cross_ref", "note_attachments",
        "occasions", "occasion_attachments", "ballighoo_items",
        "medication_people", "medications", "medication_doses",
        "financial_obligations", "financial_installments", "financial_payments",
        "study_subjects", "study_items", "study_subject_cross_ref", "study_stat_history",
        "trips", "trip_stops", "trip_bookings", "trip_travelers", "trip_attachments", "trip_reminders",
        "sakinah_app_lists", "sakinah_presets", "sakinah_schedules", "sakinah_active_sessions",
        "sakinah_geofences", "sakinah_geofence_logs", "sakinah_daily_limits", "notification_groups",
        "custom_sounds"
    )
}
