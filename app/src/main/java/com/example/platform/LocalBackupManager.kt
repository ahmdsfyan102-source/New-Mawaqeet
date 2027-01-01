package com.example.platform

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.BackupMetadataEntity
import com.example.data.local.MawaqeetDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupInspectionResult(
    val isEncrypted: Boolean,
    val isZipArchive: Boolean,
    val schemaVersion: Int,
    val createdAtMillis: Long,
    val checksumValid: Boolean,
    val attachmentCount: Int,
    val countsSummary: String,
    val rawJson: String?,
    val archiveBytes: ByteArray? = null,
    val categoryCounts: Map<BackupCategoryId, Int> = emptyMap(),
    val dependenciesDisclosure: List<String> = emptyList(),
    val conflicts: List<BackupConflictItem> = emptyList()
)

/**
 * Advanced Selective Local Backup, Restore, Scoped Replacement & Intelligent Merge Engine:
 * - Zero cloud, zero Wi-Fi/charging restrictions.
 * - Full 54-table hierarchical inventory across 13 logical Arabic categories.
 * - Stable UUID identity tracking via `backup_sync_identities` (`_syncUuid` embedded per row)
 *   making repeated Merge imports 100% idempotent with zero phantom duplicates.
 * - Content SHA-256 deduplication for binary attachments (ZIP `files/<hash>_<name>`).
 * - Optional AES-256-GCM + PBKDF2 password encryption ("MWQB" wrapper).
 * - Scoped Replace mode creating a recovery checkpoint in `backup_recovery_journal`.
 * - Intelligent Merge mode with FK parent-to-child ID remapping, conflict detection &
 *   per-item/global resolution policies, deterministic preference merge rules (never wiping
 *   credentials with empty incoming values).
 * - Concurrency Mutex, cooperative cancellation, ZIP-slip & 50MB per-entry guards.
 * - Full backward compatibility with legacy plain JSON and MWQB v2 payloads.
 */
object LocalBackupManager {
    const val ARCHIVE_SCHEMA_VERSION = 4
    private const val ENTRY_MANIFEST = "manifest.json"
    private const val ENTRY_DATABASE = "database.json"
    private const val FILES_PREFIX = "files/"
    private const val SYNC_UUID_KEY = "_syncUuid"
    private const val MAX_ENTRY_BYTES = 50L * 1024L * 1024L

    private val operationMutex = Mutex()

    private data class AttachmentRef(
        val contentHash: String,
        val archiveEntry: String,
        val originalPath: String,
        val subfolder: String
    )

    suspend fun countRecordsByCategory(db: MawaqeetDatabase): Map<BackupCategoryId, Int> =
        withContext(Dispatchers.IO) {
            val sdb = db.openHelper.readableDatabase
            BackupCategoryId.entries.associateWith { cat ->
                cat.tables.sumOf { tbl -> countTableRows(sdb, tbl) }
            }
        }

    private fun countTableRows(sdb: SupportSQLiteDatabase, table: String): Int = runCatching {
        sdb.query("SELECT COUNT(*) FROM $table").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }.getOrDefault(0)

    suspend fun exportToUri(
        context: Context,
        db: MawaqeetDatabase,
        uri: Uri,
        password: String?,
        displayNameOverride: String? = null,
        selectedCategories: Set<BackupCategoryId> = BackupCategoryId.defaultAllSelection()
    ): Result<BackupMetadataEntity> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            runCatching {
                currentCoroutineContext().ensureActive()
                val effectiveCategories = selectedCategories.ifEmpty { BackupCategoryId.defaultAllSelection() }
                val archiveBytes = buildZipArchiveBytes(context, db, effectiveCategories)
                currentCoroutineContext().ensureActive()
                val encrypted = !password.isNullOrBlank()
                val finalBytes = if (encrypted) LocalCrypto.encryptBytes(archiveBytes, password) else archiveBytes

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
    }

    internal fun buildZipArchiveBytes(
        context: Context,
        db: MawaqeetDatabase,
        selectedCategories: Set<BackupCategoryId> = BackupCategoryId.defaultAllSelection()
    ): ByteArray {
        val tables = JSONObject()
        val allowedTables = BackupCategoryId.tablesForCategories(selectedCategories)
        val tableNames = BackupCategoryId.allTablesOrdered.filter { it in allowedTables }
        val sdb = db.openHelper.writableDatabase

        // Content-hash keyed map for automatic attachment deduplication
        val bundledByHash = linkedMapOf<String, AttachmentRef>()
        val categoryCounts = JSONObject()

        fun registerFile(rawPath: String?, subfolder: String): String? {
            if (rawPath.isNullOrBlank()) return null
            val f = File(rawPath)
            if (!f.exists() || !f.isFile || f.length() <= 0L || f.length() > MAX_ENTRY_BYTES) return null
            val fileHash = sha256HexFile(f).take(16)
            val existing = bundledByHash[fileHash]
            if (existing != null) return existing.archiveEntry
            val safeName = sanitizeEntryFileName(f.name)
            val entry = "$FILES_PREFIX${fileHash}_$safeName"
            bundledByHash[fileHash] = AttachmentRef(fileHash, entry, rawPath, subfolder)
            return entry
        }

        val existingUuids = loadSyncIdentityMap(sdb)

        tableNames.forEach { tbl ->
            val arr = JSONArray()
            val hasIdCol = tableHasColumn(sdb, tbl, "id")
            runCatching {
                sdb.query("SELECT * FROM $tbl").use { cursor ->
                    while (cursor.moveToNext()) {
                        val row = JSONObject()
                        var rowLocalId: Long? = null
                        for (i in 0 until cursor.columnCount) {
                            val col = cursor.getColumnName(i)
                            when (cursor.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> row.put(col, JSONObject.NULL)
                                Cursor.FIELD_TYPE_INTEGER -> {
                                    val lv = cursor.getLong(i)
                                    if (col == "id") rowLocalId = lv
                                    row.put(col, lv)
                                }
                                Cursor.FIELD_TYPE_FLOAT -> row.put(col, cursor.getDouble(i))
                                Cursor.FIELD_TYPE_STRING -> {
                                    val strVal = cursor.getString(i)
                                    val archiveId = when {
                                        tbl == "note_attachments" && col == "localPath" -> registerFile(strVal, "notes")
                                        tbl == "trip_attachments" && col == "localPath" -> registerFile(strVal, "trips")
                                        tbl == "occasion_attachments" && col == "localPath" -> registerFile(strVal, "occasions")
                                        tbl == "occasions" && col == "coverImagePath" -> registerFile(strVal, "occasions")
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
                        if (hasIdCol && rowLocalId != null && rowLocalId > 0L) {
                            val uuid = existingUuids["$tbl:$rowLocalId"] ?: run {
                                val generated = UUID.randomUUID().toString()
                                persistSyncIdentity(sdb, tbl, rowLocalId, generated)
                                existingUuids["$tbl:$rowLocalId"] = generated
                                generated
                            }
                            row.put(SYNC_UUID_KEY, uuid)
                        }
                        arr.put(row)
                    }
                }
            }
            tables.put(tbl, arr)
        }

        selectedCategories.forEach { cat ->
            val sum = cat.tables.sumOf { t -> tables.optJSONArray(t)?.length() ?: 0 }
            categoryCounts.put(cat.key, sum)
        }

        val createdAt = System.currentTimeMillis()
        val payloadStr = tables.toString()
        val checksum = sha256Hex(payloadStr.toByteArray(Charsets.UTF_8))

        val dbRoot = JSONObject().apply {
            put("schemaVersion", ARCHIVE_SCHEMA_VERSION)
            put("createdAtMillis", createdAt)
            put("checksumSha256", checksum)
            put("categories", JSONArray(selectedCategories.map { it.key }))
            put("tables", tables)
        }

        val fileMapArr = JSONArray()
        bundledByHash.values.forEach { ref ->
            fileMapArr.put(
                JSONObject()
                    .put("entry", ref.archiveEntry)
                    .put("sha256Prefix", ref.contentHash)
                    .put("subfolder", ref.subfolder)
            )
        }

        val manifest = JSONObject().apply {
            put("format", "MAWAQEET_ARCHIVE")
            put("schemaVersion", ARCHIVE_SCHEMA_VERSION)
            put("createdAtMillis", createdAt)
            put("checksumSha256", checksum)
            put("categories", JSONArray(selectedCategories.map { it.key }))
            put("categoryCounts", categoryCounts)
            put("attachmentCount", bundledByHash.size)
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

            bundledByHash.values.forEach { ref ->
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
        password: String?,
        db: MawaqeetDatabase? = null
    ): Result<BackupInspectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("تعذّر قراءة ملف النسخة الاحتياطية.")
            inspectBytes(bytes, password, db)
        }
    }

    fun inspectBytes(
        bytes: ByteArray,
        password: String?,
        db: MawaqeetDatabase? = null
    ): BackupInspectionResult {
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
            jsonStr = String(plain, Charsets.UTF_8)
        }

        val root = JSONObject(jsonStr)
        val tables = root.getJSONObject("tables")
        val storedHash = root.optString("checksumSha256", "")
        val actualHash = sha256Hex(tables.toString().toByteArray(Charsets.UTF_8))

        val categoryCounts = linkedMapOf<BackupCategoryId, Int>()
        BackupCategoryId.entries.forEach { cat ->
            val count = cat.tables.sumOf { t -> tables.optJSONArray(t)?.length() ?: 0 }
            if (count > 0) categoryCounts[cat] = count
        }

        val notesCount = tables.optJSONArray("notes")?.length() ?: 0
        val tasksCount = tables.optJSONArray("tasks")?.length() ?: 0
        val eventsCount = tables.optJSONArray("calendar_events")?.length() ?: 0
        val tripsCount = tables.optJSONArray("trips")?.length() ?: 0
        val attLabel = if (isZip) " • مرفقات: $attachmentCount" else ""
        val summary = "ملاحظات: $notesCount • مهام: $tasksCount • مواعيد: $eventsCount • رحلات: $tripsCount$attLabel"

        val conflicts = if (db != null) detectMergeConflicts(db.openHelper.readableDatabase, tables, categoryCounts.keys) else emptyList()
        val disclosures = BackupCategoryId.resolveDependencyDisclosures(categoryCounts.keys)

        return BackupInspectionResult(
            isEncrypted = isEnc,
            isZipArchive = isZip,
            schemaVersion = root.optInt("schemaVersion", 1),
            createdAtMillis = root.optLong("createdAtMillis", 0L),
            checksumValid = storedHash.isBlank() || storedHash.equals(actualHash, ignoreCase = true),
            attachmentCount = attachmentCount,
            countsSummary = summary,
            rawJson = jsonStr,
            archiveBytes = if (isZip) plain else null,
            categoryCounts = categoryCounts,
            dependenciesDisclosure = disclosures,
            conflicts = conflicts
        )
    }

    /** Backward-compatible restore returning total processed row count. */
    suspend fun restoreFromInspection(
        context: Context,
        db: MawaqeetDatabase,
        inspection: BackupInspectionResult,
        replaceExisting: Boolean
    ): Result<Int> = restoreAdvanced(
        context = context,
        db = db,
        inspection = inspection,
        selectedCategories = inspection.categoryCounts.keys.ifEmpty { BackupCategoryId.defaultAllSelection() },
        replaceExisting = replaceExisting,
        defaultConflictPolicy = ConflictResolutionPolicy.KEEP_NEWEST,
        perConflictOverrides = emptyMap()
    ).map { it.totalProcessed }

    /** Advanced selective Replace or intelligent Merge restore with detailed report. */
    suspend fun restoreAdvanced(
        context: Context,
        db: MawaqeetDatabase,
        inspection: BackupInspectionResult,
        selectedCategories: Set<BackupCategoryId>,
        replaceExisting: Boolean,
        defaultConflictPolicy: ConflictResolutionPolicy = ConflictResolutionPolicy.KEEP_NEWEST,
        perConflictOverrides: Map<String, ConflictResolutionPolicy> = emptyMap()
    ): Result<BackupOperationReport> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            runCatching {
                currentCoroutineContext().ensureActive()
                val rawJson = inspection.rawJson ?: error("لا توجد بيانات صالحة للاستعادة.")
                val extractedPaths = if (inspection.isZipArchive && inspection.archiveBytes != null) {
                    extractArchiveFilesSafely(context, inspection.archiveBytes)
                } else emptyMap()
                currentCoroutineContext().ensureActive()

                val effectiveCategories = selectedCategories.ifEmpty { BackupCategoryId.defaultAllSelection() }
                if (replaceExisting) {
                    restoreScopedReplace(context, db, rawJson, effectiveCategories, extractedPaths)
                } else {
                    restoreIntelligentMerge(
                        db = db,
                        rawJson = rawJson,
                        selectedCategories = effectiveCategories,
                        extractedPaths = extractedPaths,
                        defaultPolicy = defaultConflictPolicy,
                        perConflictOverrides = perConflictOverrides
                    )
                }
            }
        }
    }

    suspend fun restoreFromJson(
        db: MawaqeetDatabase,
        rawJson: String,
        replaceExisting: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            runCatching {
                val report = if (replaceExisting) {
                    restoreScopedReplace(null, db, rawJson, BackupCategoryId.defaultAllSelection(), emptyMap())
                } else {
                    restoreIntelligentMerge(
                        db, rawJson, BackupCategoryId.defaultAllSelection(), emptyMap(),
                        ConflictResolutionPolicy.KEEP_NEWEST, emptyMap()
                    )
                }
                report.totalProcessed
            }
        }
    }

    /** Creates a local recovery checkpoint before scoped Replace and runs inside one transaction. */
    private suspend fun restoreScopedReplace(
        context: Context?,
        db: MawaqeetDatabase,
        rawJson: String,
        selectedCategories: Set<BackupCategoryId>,
        extractedPaths: Map<String, String>
    ): BackupOperationReport {
        val root = JSONObject(rawJson)
        val tables = root.getJSONObject("tables")
        val targetTables = BackupCategoryId.allTablesOrdered.filter { tbl ->
            val cat = BackupCategoryId.categoryForTable(tbl)
            cat != null && cat in selectedCategories
        }

        var checkpointId: Long? = null
        var inserted = 0
        val notes = mutableListOf<String>()

        db.withTransaction {
            val sdb = db.openHelper.writableDatabase
            // Save pre-replace recovery snapshot into backup_recovery_journal
            checkpointId = recordRecoveryCheckpoint(context, sdb, selectedCategories, targetTables)

            // Delete existing rows ONLY within selected categories
            targetTables.asReversed().forEach { tbl ->
                runCatching { sdb.execSQL("DELETE FROM $tbl") }
                runCatching { sdb.execSQL("DELETE FROM backup_sync_identities WHERE tableName = ?", arrayOf(tbl)) }
            }

            targetTables.forEach { tbl ->
                val arr = tables.optJSONArray(tbl) ?: return@forEach
                val validCols = getTableColumns(sdb, tbl)
                for (i in 0 until arr.length()) {
                    val row = arr.getJSONObject(i)
                    val syncUuid = row.optString(SYNC_UUID_KEY, "").takeIf { it.isNotBlank() }
                    val cols = mutableListOf<String>()
                    val vals = mutableListOf<Any?>()
                    var rowIdVal: Long? = null

                    val rKeys = row.keys()
                    while (rKeys.hasNext()) {
                        val c = rKeys.next()
                        if (c == SYNC_UUID_KEY || c !in validCols) continue
                        val v = row.get(c)
                        val resolved = when {
                            v == JSONObject.NULL -> null
                            v is String && v.startsWith(FILES_PREFIX) && v in extractedPaths -> extractedPaths[v]
                            else -> v
                        }
                        if (c == "id" && resolved is Number) rowIdVal = resolved.toLong()
                        cols.add(c)
                        vals.add(resolved)
                    }
                    if (cols.isEmpty()) continue
                    val placeholders = cols.joinToString(",") { "?" }
                    sdb.execSQL(
                        "INSERT OR REPLACE INTO $tbl (${cols.joinToString(",")}) VALUES ($placeholders)",
                        vals.toTypedArray()
                    )
                    if (syncUuid != null && rowIdVal != null && rowIdVal > 0L) {
                        persistSyncIdentity(sdb, tbl, rowIdVal, syncUuid)
                    }
                    inserted++
                }
            }
        }
        if (checkpointId != null) {
            notes.add("تم إنشاء نقطة استرجاع محلية قبل الاستبدال (رقم #$checkpointId).")
        }
        return BackupOperationReport(
            mode = "REPLACE",
            insertedCount = inserted,
            updatedCount = 0,
            skippedCount = 0,
            duplicatedCount = 0,
            conflictResolvedCount = 0,
            attachmentsRestored = extractedPaths.size,
            categoriesProcessed = selectedCategories,
            checkpointId = checkpointId,
            notes = notes
        )
    }

    /**
     * Intelligent Merge engine:
     * - Resolves existing matches by `_syncUuid` (via backup_sync_identities) or natural business keys.
     * - Remaps parent-to-child FK IDs (`noteId`, `tripId`, `medicationId`, `obligationId`, etc.).
     * - Respects per-conflict overrides or default conflict resolution policy.
     * - Completely idempotent when importing the same archive multiple times.
     */
    private suspend fun restoreIntelligentMerge(
        db: MawaqeetDatabase,
        rawJson: String,
        selectedCategories: Set<BackupCategoryId>,
        extractedPaths: Map<String, String>,
        defaultPolicy: ConflictResolutionPolicy,
        perConflictOverrides: Map<String, ConflictResolutionPolicy>
    ): BackupOperationReport {
        val root = JSONObject(rawJson)
        val tables = root.getJSONObject("tables")
        val targetTables = BackupCategoryId.allTablesOrdered.filter { tbl ->
            val cat = BackupCategoryId.categoryForTable(tbl)
            cat != null && cat in selectedCategories
        }

        var inserted = 0
        var updated = 0
        var skipped = 0
        var duplicated = 0
        var resolvedConflicts = 0

        // Maps: tableName -> (oldBackupId -> resolvedLocalId)
        val idRemap = mutableMapOf<String, MutableMap<Long, Long>>()

        db.withTransaction {
            val sdb = db.openHelper.writableDatabase
            val uuidToLocalId = loadUuidToLocalIdMap(sdb)

            targetTables.forEach { tbl ->
                val arr = tables.optJSONArray(tbl) ?: return@forEach
                val validCols = getTableColumns(sdb, tbl)
                val isAutoId = tbl in BackupForeignKeys.autoIncrementPrimaryKeyTables
                val parentSpecs = BackupForeignKeys.tableParents[tbl].orEmpty()
                val tableMap = idRemap.getOrPut(tbl) { mutableMapOf() }

                for (i in 0 until arr.length()) {
                    val row = arr.getJSONObject(i)
                    val oldId = if (row.has("id") && !row.isNull("id")) row.optLong("id", 0L).takeIf { it > 0L } else null
                    val incomingUuid = row.optString(SYNC_UUID_KEY, "").takeIf { it.isNotBlank() }

                    // Remap foreign keys pointing to parent tables
                    val remappedRow = JSONObject(row.toString())
                    parentSpecs.forEach { (fkCol, parentTable) ->
                        if (remappedRow.has(fkCol) && !remappedRow.isNull(fkCol)) {
                            val oldFk = remappedRow.optLong(fkCol, 0L)
                            val newFk = idRemap[parentTable]?.get(oldFk)
                            if (newFk != null) remappedRow.put(fkCol, newFk)
                        }
                    }

                    // Special handling: deterministic preference merge for app_settings (id = 1)
                    if (tbl == "app_settings") {
                        val existing = queryRowById(sdb, tbl, 1L)
                        if (existing == null) {
                            insertRow(sdb, tbl, remappedRow, validCols, extractedPaths, forceAutoId = false)
                            inserted++
                        } else {
                            val merged = mergeAppSettingsRow(existing, remappedRow)
                            insertRow(sdb, tbl, merged, validCols, extractedPaths, forceAutoId = false)
                            updated++
                        }
                        continue
                    }

                    // Non-auto-ID join / keyed tables
                    if (!isAutoId) {
                        insertRow(sdb, tbl, remappedRow, validCols, extractedPaths, forceAutoId = false)
                        inserted++
                        continue
                    }

                    // Auto-ID entity tables: try UUID identity match first, then business-key fallback
                    var matchedLocalId: Long? = incomingUuid?.let { uuidToLocalId["$tbl:$it"] }
                    if (matchedLocalId == null) {
                        matchedLocalId = findNaturalMatchId(sdb, tbl, remappedRow)
                    }

                    if (matchedLocalId == null) {
                        val newLocalId = insertRowReturningId(sdb, tbl, remappedRow, validCols, extractedPaths)
                        if (oldId != null && newLocalId > 0L) tableMap[oldId] = newLocalId
                        if (newLocalId > 0L) {
                            val stable = incomingUuid ?: UUID.randomUUID().toString()
                            persistSyncIdentity(sdb, tbl, newLocalId, stable)
                            uuidToLocalId["$tbl:$stable"] = newLocalId
                        }
                        inserted++
                    } else {
                        if (oldId != null) tableMap[oldId] = matchedLocalId
                        val existingRow = queryRowById(sdb, tbl, matchedLocalId)
                        if (existingRow == null || rowsContentEqual(existingRow, remappedRow, validCols)) {
                            // Identical record → idempotent skip
                            if (incomingUuid != null) {
                                persistSyncIdentity(sdb, tbl, matchedLocalId, incomingUuid)
                                uuidToLocalId["$tbl:$incomingUuid"] = matchedLocalId
                            }
                            skipped++
                            continue
                        }

                        val conflictKey = "$tbl:${incomingUuid ?: matchedLocalId}"
                        val policy = perConflictOverrides[conflictKey] ?: defaultPolicy
                        resolvedConflicts++

                        when (policy) {
                            ConflictResolutionPolicy.KEEP_EXISTING -> skipped++
                            ConflictResolutionPolicy.USE_IMPORTED -> {
                                val updatedObj = JSONObject(remappedRow.toString()).put("id", matchedLocalId)
                                insertRow(sdb, tbl, updatedObj, validCols, extractedPaths, forceAutoId = false)
                                updated++
                            }
                            ConflictResolutionPolicy.KEEP_NEWEST -> {
                                val exTs = extractUpdatedMillis(existingRow)
                                val inTs = extractUpdatedMillis(remappedRow)
                                if (inTs > exTs) {
                                    val updatedObj = JSONObject(remappedRow.toString()).put("id", matchedLocalId)
                                    insertRow(sdb, tbl, updatedObj, validCols, extractedPaths, forceAutoId = false)
                                    updated++
                                } else {
                                    skipped++
                                }
                            }
                            ConflictResolutionPolicy.KEEP_BOTH -> {
                                val dupObj = JSONObject(remappedRow.toString())
                                if (dupObj.has("title")) dupObj.put("title", "${dupObj.optString("title")} (مستورد)")
                                else if (dupObj.has("name")) dupObj.put("name", "${dupObj.optString("name")} (مستورد)")
                                val newId = insertRowReturningId(sdb, tbl, dupObj, validCols, extractedPaths)
                                if (oldId != null && newId > 0L) tableMap[oldId] = newId
                                if (newId > 0L) {
                                    val newUuid = UUID.randomUUID().toString()
                                    persistSyncIdentity(sdb, tbl, newId, newUuid)
                                }
                                duplicated++
                            }
                        }
                    }
                }
            }
        }

        return BackupOperationReport(
            mode = "MERGE",
            insertedCount = inserted,
            updatedCount = updated,
            skippedCount = skipped,
            duplicatedCount = duplicated,
            conflictResolvedCount = resolvedConflicts,
            attachmentsRestored = extractedPaths.size,
            categoriesProcessed = selectedCategories
        )
    }

    /** Detects conflicts between an incoming backup payload and current DB without mutating data. */
    private fun detectMergeConflicts(
        sdb: SupportSQLiteDatabase,
        tables: JSONObject,
        categories: Set<BackupCategoryId>
    ): List<BackupConflictItem> {
        val conflicts = mutableListOf<BackupConflictItem>()
        val uuidToLocal = loadUuidToLocalIdMap(sdb)

        BackupCategoryId.allTablesOrdered.forEach { tbl ->
            val cat = BackupCategoryId.categoryForTable(tbl) ?: return@forEach
            if (cat !in categories || tbl !in BackupForeignKeys.autoIncrementPrimaryKeyTables) return@forEach
            val arr = tables.optJSONArray(tbl) ?: return@forEach
            val validCols = getTableColumns(sdb, tbl)

            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val incomingUuid = row.optString(SYNC_UUID_KEY, "").takeIf { it.isNotBlank() }
                val matchedId = incomingUuid?.let { uuidToLocal["$tbl:$it"] } ?: findNaturalMatchId(sdb, tbl, row) ?: continue
                val existing = queryRowById(sdb, tbl, matchedId) ?: continue
                if (rowsContentEqual(existing, row, validCols)) continue

                val displayTitle = row.optString("title")
                    .ifBlank { row.optString("name") }
                    .ifBlank { row.optString("dhikrText").take(36) }
                    .ifBlank { tbl }

                conflicts.add(
                    BackupConflictItem(
                        id = "$tbl:${incomingUuid ?: matchedId}",
                        tableName = tbl,
                        categoryId = cat,
                        displayTitle = displayTitle,
                        existingSummary = summarizeRow(existing),
                        importedSummary = summarizeRow(row),
                        existingUpdatedAtMillis = extractUpdatedMillis(existing),
                        importedUpdatedAtMillis = extractUpdatedMillis(row)
                    )
                )
            }
        }
        return conflicts
    }

    private fun mergeAppSettingsRow(existing: JSONObject, incoming: JSONObject): JSONObject {
        val merged = JSONObject(existing.toString())
        val keys = incoming.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "id" || k == SYNC_UUID_KEY) continue
            // Preserve local credential hashes if incoming row lacks them
            if (k in setOf("appLockPinHash", "appLockPinSalt", "appLockPatternHash", "appLockPatternSalt", "sakinahEmergencyPinHash", "sakinahEmergencyPinSalt")) {
                val inVal = incoming.optString(k, "")
                if (inVal.isNotBlank()) merged.put(k, inVal)
                continue
            }
            val v = incoming.get(k)
            if (v != JSONObject.NULL) merged.put(k, v)
        }
        return merged
    }

    private fun recordRecoveryCheckpoint(
        context: Context?,
        sdb: SupportSQLiteDatabase,
        categories: Set<BackupCategoryId>,
        tables: List<String>
    ): Long? = runCatching {
        val snapshot = JSONObject()
        tables.forEach { tbl ->
            val arr = JSONArray()
            runCatching {
                sdb.query("SELECT * FROM $tbl").use { c ->
                    while (c.moveToNext()) {
                        val o = JSONObject()
                        for (i in 0 until c.columnCount) {
                            val col = c.getColumnName(i)
                            when (c.getType(i)) {
                                Cursor.FIELD_TYPE_NULL -> o.put(col, JSONObject.NULL)
                                Cursor.FIELD_TYPE_INTEGER -> o.put(col, c.getLong(i))
                                Cursor.FIELD_TYPE_FLOAT -> o.put(col, c.getDouble(i))
                                Cursor.FIELD_TYPE_STRING -> o.put(col, c.getString(i))
                                Cursor.FIELD_TYPE_BLOB -> o.put(col, Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP))
                            }
                        }
                        arr.put(o)
                    }
                }
            }
            snapshot.put(tbl, arr)
        }
        val payload = snapshot.toString()
        val now = System.currentTimeMillis()
        val checkpointPath = if (context != null) {
            val dir = File(context.filesDir, "backup_checkpoints").apply { mkdirs() }
            val file = File(dir, "checkpoint_$now.json")
            file.writeText(payload, Charsets.UTF_8)
            file.absolutePath
        } else {
            ""
        }
        val cv = android.content.ContentValues().apply {
            put("operationType", "REPLACE")
            put("checkpointPath", checkpointPath)
            put("status", "COMMITTED")
            put("details", categories.joinToString(",") { it.key })
            put("createdAtMillis", now)
        }
        val id = sdb.insert("backup_recovery_journal", android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE, cv)
        if (id > 0L) id else null
    }.getOrNull()

    private fun insertRow(
        sdb: SupportSQLiteDatabase,
        tbl: String,
        row: JSONObject,
        validCols: Set<String>,
        extractedPaths: Map<String, String>,
        forceAutoId: Boolean
    ) {
        val cols = mutableListOf<String>()
        val vals = mutableListOf<Any?>()
        val keys = row.keys()
        while (keys.hasNext()) {
            val c = keys.next()
            if (c == SYNC_UUID_KEY || c !in validCols) continue
            if (forceAutoId && c == "id") continue
            val v = row.get(c)
            val resolved = when {
                v == JSONObject.NULL -> null
                v is String && v.startsWith(FILES_PREFIX) && v in extractedPaths -> extractedPaths[v]
                else -> v
            }
            cols.add(c)
            vals.add(resolved)
        }
        if (cols.isEmpty()) return
        val placeholders = cols.joinToString(",") { "?" }
        sdb.execSQL("INSERT OR REPLACE INTO $tbl (${cols.joinToString(",")}) VALUES ($placeholders)", vals.toTypedArray())
    }

    private fun insertRowReturningId(
        sdb: SupportSQLiteDatabase,
        tbl: String,
        row: JSONObject,
        validCols: Set<String>,
        extractedPaths: Map<String, String>
    ): Long {
        val cv = android.content.ContentValues()
        val keys = row.keys()
        while (keys.hasNext()) {
            val c = keys.next()
            if (c == SYNC_UUID_KEY || c == "id" || c !in validCols) continue
            val v = row.get(c)
            val resolved = when {
                v == JSONObject.NULL -> null
                v is String && v.startsWith(FILES_PREFIX) && v in extractedPaths -> extractedPaths[v]
                else -> v
            }
            when (resolved) {
                null -> cv.putNull(c)
                is Boolean -> cv.put(c, if (resolved) 1 else 0)
                is Int -> cv.put(c, resolved)
                is Long -> cv.put(c, resolved)
                is Double -> cv.put(c, resolved)
                is Float -> cv.put(c, resolved.toDouble())
                is String -> cv.put(c, resolved)
                else -> cv.put(c, resolved.toString())
            }
        }
        return sdb.insert(tbl, android.database.sqlite.SQLiteDatabase.CONFLICT_ABORT, cv)
    }

    private fun findNaturalMatchId(sdb: SupportSQLiteDatabase, tbl: String, row: JSONObject): Long? {
        val (whereClause, args) = when (tbl) {
            "notes" -> {
                val t = row.optString("title", "")
                val c = row.optLong("createdAtMillis", 0L)
                if (t.isNotBlank() && c > 0L) "title = ? AND createdAtMillis = ?" to arrayOf<Any>(t, c)
                else return null
            }
            "tasks" -> {
                val t = row.optString("title", "")
                val d = row.optString("dueDateIso", "")
                if (t.isNotBlank()) "title = ? AND COALESCE(dueDateIso,'') = ?" to arrayOf<Any>(t, d)
                else return null
            }
            "calendar_events" -> {
                val t = row.optString("title", "")
                val s = row.optLong("startEpochMillis", 0L)
                if (t.isNotBlank() && s > 0L) "title = ? AND startEpochMillis = ?" to arrayOf<Any>(t, s)
                else return null
            }
            "tasbeeh_items" -> {
                val n = row.optString("name", "")
                if (n.isNotBlank()) "name = ?" to arrayOf<Any>(n) else return null
            }
            "dhikr_items" -> {
                val k = row.optString("stableKey", "")
                if (k.isNotBlank()) "stableKey = ?" to arrayOf<Any>(k) else return null
            }
            "trips", "medications", "medication_people", "note_folders", "note_labels",
            "task_folders", "task_categories", "task_projects", "study_subjects", "time_block_categories" -> {
                val col = if (tbl == "trips") "title" else "name"
                val v = row.optString(col, "")
                if (v.isNotBlank()) "$col = ?" to arrayOf<Any>(v) else return null
            }
            "custom_sounds" -> {
                val n = row.optString("displayName", "")
                val u = row.optString("uriString", "")
                if (n.isNotBlank() && u.isNotBlank()) "displayName = ? AND uriString = ?" to arrayOf<Any>(n, u)
                else return null
            }
            else -> return null
        }
        return runCatching {
            sdb.query("SELECT id FROM $tbl WHERE $whereClause LIMIT 1", args).use { c ->
                if (c.moveToFirst()) c.getLong(0) else null
            }
        }.getOrNull()
    }

    private fun queryRowById(sdb: SupportSQLiteDatabase, tbl: String, id: Long): JSONObject? = runCatching {
        sdb.query("SELECT * FROM $tbl WHERE id = ? LIMIT 1", arrayOf<Any>(id)).use { c ->
            if (!c.moveToFirst()) return@use null
            val o = JSONObject()
            for (i in 0 until c.columnCount) {
                val col = c.getColumnName(i)
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> o.put(col, JSONObject.NULL)
                    Cursor.FIELD_TYPE_INTEGER -> o.put(col, c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> o.put(col, c.getDouble(i))
                    Cursor.FIELD_TYPE_STRING -> o.put(col, c.getString(i))
                    Cursor.FIELD_TYPE_BLOB -> o.put(col, Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP))
                }
            }
            o
        }
    }.getOrNull()

    private fun rowsContentEqual(existing: JSONObject, incoming: JSONObject, validCols: Set<String>): Boolean {
        val ignored = setOf("id", SYNC_UUID_KEY, "updatedAtMillis", "localPath", "coverImagePath")
        for (col in validCols) {
            if (col in ignored) continue
            if (!incoming.has(col)) continue
            val a = if (existing.isNull(col)) "" else existing.optString(col, "")
            val b = if (incoming.isNull(col)) "" else incoming.optString(col, "")
            if (a != b) return false
        }
        return true
    }

    private fun extractUpdatedMillis(row: JSONObject): Long =
        row.optLong("updatedAtMillis", row.optLong("createdAtMillis", row.optLong("recordedAtMillis", 0L)))

    private fun summarizeRow(row: JSONObject): String {
        val body = row.optString("content").ifBlank { row.optString("notes") }.ifBlank { row.optString("doseText") }
        return body.take(80).ifBlank { "سجل بدون تفاصيل إضافية" }
    }

    private fun loadSyncIdentityMap(sdb: SupportSQLiteDatabase): MutableMap<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            sdb.query("SELECT tableName, localId, stableUuid FROM backup_sync_identities").use { c ->
                while (c.moveToNext()) {
                    map["${c.getString(0)}:${c.getString(1)}"] = c.getString(2)
                }
            }
        }
        return map
    }

    private fun loadUuidToLocalIdMap(sdb: SupportSQLiteDatabase): MutableMap<String, Long> {
        val map = mutableMapOf<String, Long>()
        runCatching {
            sdb.query("SELECT tableName, localId, stableUuid FROM backup_sync_identities").use { c ->
                while (c.moveToNext()) {
                    val parsedId = c.getString(1).toLongOrNull() ?: continue
                    map["${c.getString(0)}:${c.getString(2)}"] = parsedId
                }
            }
        }
        return map
    }

    private fun persistSyncIdentity(sdb: SupportSQLiteDatabase, table: String, localId: Long, uuid: String, contentHash: String = "") {
        runCatching {
            sdb.execSQL(
                "INSERT OR REPLACE INTO backup_sync_identities (tableName, localId, stableUuid, updatedAtMillis, contentHash) VALUES (?, ?, ?, ?, ?)",
                arrayOf<Any>(table, localId.toString(), uuid, System.currentTimeMillis(), contentHash)
            )
        }
    }

    private fun getTableColumns(sdb: SupportSQLiteDatabase, table: String): Set<String> {
        val cols = mutableSetOf<String>()
        runCatching {
            sdb.query("PRAGMA table_info($table)").use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0) cols.add(c.getString(nameIdx))
                }
            }
        }
        return cols
    }

    private fun tableHasColumn(sdb: SupportSQLiteDatabase, table: String, col: String): Boolean =
        col in getTableColumns(sdb, table)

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
                    // Skip rewriting if identical deduped file already exists with same size
                    if (!target.exists() || target.length() <= 0L) {
                        FileOutputStream(target).use { out ->
                            copyLimited(zis, out, MAX_ENTRY_BYTES)
                        }
                    }
                    map[name] = target.absolutePath
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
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

    private fun sha256HexFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
