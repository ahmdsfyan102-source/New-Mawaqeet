package com.example.platform

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class BackupInspectionResult(
    val isEncrypted: Boolean,
    val schemaVersion: Int,
    val createdAtMillis: Long,
    val checksumValid: Boolean,
    val countsSummary: String,
    val rawJson: String?
)

/**
 * Local SAF Backup & Restore engine (zero cloud, no Wi-Fi/charging restrictions):
 * - Exports user-authored Room tables (excluding replaceable GeoNames asset table) to JSON
 * - Computes SHA-256 checksum
 * - Optional AES-256-GCM encryption via LocalCrypto ("MWQB" header, zero password recovery)
 * - Inspect-before-restore + Replace vs Merge modes
 */
object LocalBackupManager {

    suspend fun exportToUri(
        context: Context,
        db: MawaqeetDatabase,
        uri: Uri,
        password: String?
    ): Result<BackupMetadataEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject()
            val tables = JSONObject()
            val tableNames = exportableTables()
            val sdb = db.openHelper.readableDatabase

            tableNames.forEach { tbl ->
                val arr = JSONArray()
                sdb.query("SELECT * FROM $tbl").use { cursor ->
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        for (i in 0 until cursor.columnCount) {
                            val col = cursor.getColumnName(i)
                            when (cursor.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> row.put(col, JSONObject.NULL)
                                android.database.Cursor.FIELD_TYPE_INTEGER -> row.put(col, cursor.getLong(i))
                                android.database.Cursor.FIELD_TYPE_FLOAT -> row.put(col, cursor.getDouble(i))
                                android.database.Cursor.FIELD_TYPE_STRING -> row.put(col, cursor.getString(i))
                                android.database.Cursor.FIELD_TYPE_BLOB -> row.put(col, android.util.Base64.encodeToString(cursor.getBlob(i), android.util.Base64.NO_WRAP))
                            }
                        }
                        arr.put(row)
                    }
                }
                tables.put(tbl, arr)
            }

            val payloadStr = tables.toString()
            root.put("schemaVersion", 2)
            root.put("createdAtMillis", System.currentTimeMillis())
            root.put("checksumSha256", sha256Hex(payloadStr.toByteArray(Charsets.UTF_8)))
            root.put("tables", tables)

            val plainBytes = root.toString().toByteArray(Charsets.UTF_8)
            val encrypted = !password.isNullOrBlank()
            val finalBytes = if (encrypted) LocalCrypto.encryptBytes(plainBytes, password!!) else plainBytes

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(finalBytes)
                out.flush()
            } ?: error("تعذّر فتح ملف الوجهة للكتابة.")

            val name = "mawaqeet_backup_${System.currentTimeMillis()}.${if (encrypted) "mwqb" else "json"}"
            BackupMetadataEntity(
                displayName = name,
                uriString = uri.toString(),
                sizeBytes = finalBytes.size.toLong(),
                isEncrypted = encrypted,
                schemaVersion = 2,
                status = "SUCCESS"
            )
        }
    }

    suspend fun inspectUri(
        context: Context,
        uri: Uri,
        password: String?
    ): Result<BackupInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("تعذّر قراءة ملف النسخة الاحتياطية.")
            val isEnc = LocalCrypto.isEncryptedBackup(bytes)
            if (isEnc && password.isNullOrBlank()) {
                return@runCatching BackupInspectionResult(
                    isEncrypted = true,
                    schemaVersion = 2,
                    createdAtMillis = 0L,
                    checksumValid = false,
                    countsSummary = "نسخة مشفّرة — أدخل كلمة المرور للفحص والاستعادة.",
                    rawJson = null
                )
            }
            val plain = if (isEnc) {
                LocalCrypto.decryptBytes(bytes, password!!) ?: error("كلمة المرور غير صحيحة أو الملف تالف.")
            } else bytes

            val jsonStr = String(plain, Charsets.UTF_8)
            val root = JSONObject(jsonStr)
            val tables = root.getJSONObject("tables")
            val storedHash = root.optString("checksumSha256", "")
            val actualHash = sha256Hex(tables.toString().toByteArray(Charsets.UTF_8))
            val notesCount = tables.optJSONArray("notes")?.length() ?: 0
            val tasksCount = tables.optJSONArray("tasks")?.length() ?: 0
            val eventsCount = tables.optJSONArray("calendar_events")?.length() ?: 0
            val tripsCount = tables.optJSONArray("trips")?.length() ?: 0
            val summary = "ملاحظات: $notesCount • مهام: $tasksCount • مواعيد: $eventsCount • رحلات: $tripsCount"

            BackupInspectionResult(
                isEncrypted = isEnc,
                schemaVersion = root.optInt("schemaVersion", 1),
                createdAtMillis = root.optLong("createdAtMillis", 0L),
                checksumValid = storedHash.isBlank() || storedHash.equals(actualHash, ignoreCase = true),
                countsSummary = summary,
                rawJson = jsonStr
            )
        }
    }

    suspend fun restoreFromJson(
        db: MawaqeetDatabase,
        rawJson: String,
        replaceExisting: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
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
                            vals.add(if (v == JSONObject.NULL) null else v)
                        }
                        if (cols.isEmpty()) continue
                        val placeholders = cols.joinToString(",") { "?" }
                        val sql = "INSERT OR REPLACE INTO $tbl (${cols.joinToString(",")}) VALUES ($placeholders)"
                        sdb.execSQL(sql, vals.toTypedArray())
                        inserted++
                    }
                }
            }
            inserted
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
        "occasions", "medication_people", "medications", "medication_doses",
        "financial_obligations", "financial_installments", "financial_payments",
        "study_subjects", "study_items", "study_subject_cross_ref", "study_stat_history",
        "trips", "trip_stops", "trip_bookings", "trip_travelers", "trip_attachments", "trip_reminders",
        "sakinah_app_lists", "sakinah_presets", "sakinah_schedules", "sakinah_active_sessions",
        "sakinah_geofences", "sakinah_geofence_logs", "sakinah_daily_limits", "notification_groups"
    )
}
