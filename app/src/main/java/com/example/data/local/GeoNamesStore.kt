package com.example.data.local

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Read-only access to the build-generated GeoNames SQLite catalogue.
 *
 * The reference catalogue is intentionally kept outside the user's Room database. It is copied
 * atomically from assets on first use (and when its dataset revision changes), then opened
 * read-only. A failed copy or validation never replaces a previously valid catalogue.
 */
class GeoNamesStore(context: Context) {
    private val appContext = context.applicationContext
    private val initializationMutex = Mutex()

    @Volatile
    private var database: SQLiteDatabase? = null

    @Volatile
    private var openedRevision: String? = null

    private data class DatasetManifest(
        val rowCount: Long,
        val sourceRevision: String,
        val datasetSchema: Long
    ) {
        val revision: String = "$sourceRevision:$datasetSchema"
    }

    suspend fun ensureReady() = withContext(Dispatchers.IO) {
        initializationMutex.withLock {
            val manifest = readManifest()
            val current = database
            _expectedCount.value = manifest.rowCount
            if (current != null && current.isOpen && openedRevision == manifest.revision) {
                _availableCount.value = manifest.rowCount.toInt()
                _isReady.value = true
                return@withLock
            }

            _isPreparing.value = true
            _isReady.value = false
            try {
                val target = appContext.getDatabasePath(DB_NAME)
                target.parentFile?.let { parent ->
                    check(parent.exists() || parent.mkdirs()) {
                        "تعذر إنشاء مجلد قاعدة بيانات GeoNames المحلية."
                    }
                }

                openValidated(target, manifest)?.let { existing ->
                    database?.close()
                    database = existing
                    openedRevision = manifest.revision
                    _availableCount.value = manifest.rowCount.toInt()
                    _isReady.value = true
                    return@withLock
                }

                val staged = File(target.parentFile, "$DB_NAME.installing")
                if (staged.exists()) check(staged.delete()) {
                    "تعذر إزالة نسخة GeoNames المؤقتة غير المكتملة."
                }

                appContext.assets.open(ASSET_PATH).use { input ->
                    FileOutputStream(staged).use { output ->
                        input.copyTo(output, 1024 * 1024)
                        output.fd.sync()
                    }
                }

                val stagedDatabase = openValidated(staged, manifest)
                    ?: throw IllegalStateException("ملف GeoNames المرفق غير مكتمل أو لا يطابق ملف تعريف البيانات.")
                stagedDatabase.close()

                // Keep the previous file until the replacement has been validated and opened.
                val previous = File(target.parentFile, "$DB_NAME.previous")
                if (previous.exists()) check(previous.delete()) {
                    "تعذر إزالة نسخة GeoNames الاحتياطية القديمة."
                }

                database?.close()
                database = null
                openedRevision = null

                val hadPrevious = target.exists()
                if (hadPrevious && !target.renameTo(previous)) {
                    throw IllegalStateException("تعذر حفظ نسخة قاعدة GeoNames الحالية قبل التحديث.")
                }

                if (!staged.renameTo(target)) {
                    if (hadPrevious) previous.renameTo(target)
                    throw IllegalStateException("تعذر تثبيت قاعدة GeoNames الجديدة.")
                }

                val installed = openValidated(target, manifest)
                if (installed == null) {
                    target.delete()
                    if (hadPrevious) previous.renameTo(target)
                    throw IllegalStateException("فشل التحقق النهائي من قاعدة GeoNames بعد تثبيتها.")
                }

                database = installed
                openedRevision = manifest.revision
                _availableCount.value = manifest.rowCount.toInt()
                _isReady.value = true
                if (previous.exists()) previous.delete()
            } finally {
                _isPreparing.value = false
            }
        }
    }

    private fun readManifest(): DatasetManifest {
        val lines = appContext.assets.open(EXPECTED_COUNT_ASSET)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readLines() }

        val rowCount = lines.getOrNull(0)?.trim()?.toLongOrNull()
            ?: throw IllegalStateException("ملف تعريف قاعدة GeoNames لا يحتوي على عدد السجلات.")
        val sourceRevision = lines.getOrNull(1)?.trim().orEmpty()
        val datasetSchema = lines.getOrNull(2)?.trim()?.toLongOrNull()
            ?: throw IllegalStateException("إصدار ملف تعريف قاعدة GeoNames غير صالح.")

        check(rowCount >= MIN_EXPECTED_ROWS && sourceRevision.isNotBlank() &&
            datasetSchema == EXPECTED_DATASET_SCHEMA
        ) {
            "ملف تعريف قاعدة GeoNames قديم أو غير صالح؛ أعد بناء قاعدة SQLite المرفقة."
        }

        return DatasetManifest(rowCount, sourceRevision, datasetSchema)
    }

    private fun openValidated(file: File, manifest: DatasetManifest): SQLiteDatabase? {
        if (!file.isFile || file.length() < MIN_DATABASE_BYTES) return null

        var candidate: SQLiteDatabase? = null
        return try {
            candidate = SQLiteDatabase.openDatabase(
                file.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )

            check(candidate.version == DATABASE_SCHEMA_VERSION)
            check(readMeta(candidate, "row_count") == manifest.rowCount.toString())
            check(readMeta(candidate, "dataset_revision") == manifest.revision)
            check(readMeta(candidate, "dataset_schema") == manifest.datasetSchema.toString())

            candidate.rawQuery("SELECT COUNT(*) FROM geonames_places", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getLong(0) == manifest.rowCount)
            }
            candidate
        } catch (_: Exception) {
            candidate?.close()
            null
        }
    }

    private fun readMeta(database: SQLiteDatabase, key: String): String? =
        database.rawQuery(
            "SELECT value FROM geonames_meta WHERE key = ?",
            arrayOf(key)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private suspend fun readyDatabase(): SQLiteDatabase {
        ensureReady()
        return checkNotNull(database) { "قاعدة GeoNames المحلية غير جاهزة." }
    }

    suspend fun countPlaces(): Int = withContext(Dispatchers.IO) {
        scalarInt(readyDatabase(), "SELECT COUNT(*) FROM geonames_places")
    }

    suspend fun countCountries(): Int = withContext(Dispatchers.IO) {
        scalarInt(readyDatabase(), "SELECT COUNT(DISTINCT countryIso) FROM geonames_places")
    }

    suspend fun countNonCapitals(): Int = withContext(Dispatchers.IO) {
        scalarInt(readyDatabase(), "SELECT COUNT(*) FROM geonames_places WHERE featureCode != 'PPLC'")
    }

    suspend fun topPlaces(limit: Int = 40): List<GeoPlaceEntity> = withContext(Dispatchers.IO) {
        readPlaces(
            readyDatabase(),
            "SELECT $PLACE_COLUMNS FROM geonames_places ORDER BY population DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, MAX_LIMIT).toString())
        )
    }

    suspend fun searchByPrefix(prefix: String, limit: Int = 50): List<GeoPlaceEntity> =
        withContext(Dispatchers.IO) {
            val pattern = "$prefix%"
            readPlaces(
                readyDatabase(),
                """
                    SELECT $PLACE_COLUMNS FROM geonames_places
                    WHERE name LIKE ? COLLATE NOCASE OR asciiName LIKE ? COLLATE NOCASE
                    ORDER BY population DESC
                    LIMIT ?
                """.trimIndent(),
                arrayOf(pattern, pattern, limit.coerceIn(1, MAX_LIMIT).toString())
            )
        }

    suspend fun searchBroad(query: String, limit: Int = 50): List<GeoPlaceEntity> =
        withContext(Dispatchers.IO) {
            val pattern = "%$query%"
            readPlaces(
                readyDatabase(),
                """
                    SELECT $PLACE_COLUMNS FROM geonames_places
                    WHERE name LIKE ?
                       OR asciiName LIKE ?
                       OR alternateNames LIKE ?
                       OR countryName LIKE ?
                       OR admin1 LIKE ?
                    ORDER BY population DESC
                    LIMIT ?
                """.trimIndent(),
                arrayOf(
                    pattern, pattern, pattern, pattern, pattern,
                    limit.coerceIn(1, MAX_LIMIT).toString()
                )
            )
        }

    suspend fun findNearestCandidates(
        lat: Double,
        lon: Double,
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        longitudeScale: Double
    ): List<GeoPlaceEntity> = withContext(Dispatchers.IO) {
        val args = arrayOf(
            minLat.toString(), maxLat.toString(),
            minLon.toString(), maxLon.toString(),
            minLon.toString(), maxLon.toString(),
            minLon.toString(), maxLon.toString(),
            minLon.toString(), maxLon.toString(),
            lat.toString(), lat.toString(),
            lon.toString(), lon.toString(), lon.toString(), longitudeScale.toString(),
            lon.toString(), lon.toString(), lon.toString(), longitudeScale.toString()
        )
        readPlaces(
            readyDatabase(),
            """
                SELECT $PLACE_COLUMNS FROM geonames_places
                WHERE latitude BETWEEN ? AND ?
                  AND (
                    (? <= ? AND longitude BETWEEN ? AND ?)
                    OR
                    (? > ? AND (longitude >= ? OR longitude <= ?))
                  )
                ORDER BY (
                    (latitude - ?)*(latitude - ?) +
                    (
                        CASE
                            WHEN ABS(longitude - ?) > 180 THEN 360 - ABS(longitude - ?)
                            ELSE ABS(longitude - ?)
                        END
                    ) * ? *
                    (
                        CASE
                            WHEN ABS(longitude - ?) > 180 THEN 360 - ABS(longitude - ?)
                            ELSE ABS(longitude - ?)
                        END
                    ) * ?
                ) ASC
                LIMIT 200
            """.trimIndent(),
            args
        )
    }

    suspend fun sampleNonCapital(): GeoPlaceEntity? = withContext(Dispatchers.IO) {
        readPlaces(
            readyDatabase(),
            "SELECT $PLACE_COLUMNS FROM geonames_places WHERE featureCode != 'PPLC' LIMIT 1",
            emptyArray()
        ).firstOrNull()
    }

    private fun scalarInt(database: SQLiteDatabase, sql: String): Int =
        database.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    private fun readPlaces(
        database: SQLiteDatabase,
        sql: String,
        args: Array<String>
    ): List<GeoPlaceEntity> = database.rawQuery(sql, args).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.toGeoPlace())
        }
    }

    private fun Cursor.toGeoPlace(): GeoPlaceEntity = GeoPlaceEntity(
        geoNameId = getLong(0),
        name = getString(1),
        asciiName = getString(2),
        countryName = getString(3),
        countryIso = getString(4),
        admin1 = getString(5),
        admin2 = getString(6),
        latitude = getDouble(7),
        longitude = getDouble(8),
        featureClass = getString(9),
        featureCode = getString(10),
        population = getLong(11),
        timeZoneId = getString(12),
        alternateNames = getString(13)
    )

    companion object {
        private val _isPreparing = MutableStateFlow(false)
        val isPreparing: StateFlow<Boolean> = _isPreparing.asStateFlow()

        private val _availableCount = MutableStateFlow(0)
        val availableCount: StateFlow<Int> = _availableCount.asStateFlow()

        private val _expectedCount = MutableStateFlow(0L)
        val expectedCount: StateFlow<Long> = _expectedCount.asStateFlow()

        private val _isReady = MutableStateFlow(false)
        val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

        const val ASSET_PATH = "geonames_places.db"
        const val EXPECTED_COUNT_ASSET = "geonames_places.expected_count"
        const val DB_NAME = "geonames_reference.db"

        private const val MIN_EXPECTED_ROWS = 1_000_000L
        private const val MIN_DATABASE_BYTES = 1_000_000L
        private const val EXPECTED_DATASET_SCHEMA = 4L
        private const val DATABASE_SCHEMA_VERSION = 1
        private const val MAX_LIMIT = 200

        private const val PLACE_COLUMNS =
            "geoNameId, name, asciiName, countryName, countryIso, admin1, admin2, " +
                "latitude, longitude, featureClass, featureCode, population, timeZoneId, alternateNames"
    }
}
