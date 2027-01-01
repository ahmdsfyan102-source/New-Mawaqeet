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
 * Keeps the SQLite bind order for the nearest-place query in one testable place.
 * The WHERE clause has ten bounds (latitude + two longitude branches), followed
 * by ten ordering values. A missing longitude pair silently corrupts the distance
 * ordering and can return a distant place from the 200-row candidate window.
 */
internal object GeoNamesNearestQueryArgs {
    fun build(
        lat: Double, lon: Double, minLat: Double, maxLat: Double,
        minLon: Double, maxLon: Double, longitudeScale: Double
    ): Array<String> = arrayOf(
        minLat.toString(), maxLat.toString(),
        minLon.toString(), maxLon.toString(),
        minLon.toString(), maxLon.toString(),
        minLon.toString(), maxLon.toString(),
        minLon.toString(), maxLon.toString(),
        lat.toString(), lat.toString(),
        lon.toString(), lon.toString(), lon.toString(), longitudeScale.toString(),
        lon.toString(), lon.toString(), lon.toString(), longitudeScale.toString()
    )
}

/** Read-only access to the prebuilt Arab-region GeoNames database. */
class GeoNamesStore(context: Context) {
    private val appContext = context.applicationContext
    private val initializationMutex = Mutex()
    @Volatile private var database: SQLiteDatabase? = null
    @Volatile private var openedRevision: String? = null

    @Volatile private var lastValidationFailure: String = "لم يبدأ التحقق بعد."

    private data class DatasetManifest(
        val rowCount: Long,
        val sourceRevision: String,
        val datasetSchema: Long,
        val countryCodes: Set<String>
    ) {
        val revision: String = "$sourceRevision:$datasetSchema"
    }

    /**
     * Releases the long-lived read-only handle when the application process is explicitly
     * terminated by test/emulator runtimes. Normal Android process death closes it at OS level.
     */
    fun close() {
        val opened = database
        database = null
        openedRevision = null
        _isReady.value = false
        runCatching { opened?.close() }
    }

    suspend fun ensureReady() = withContext(Dispatchers.IO) {
        initializationMutex.withLock {
            val manifest = readManifest()
            _expectedCount.value = manifest.rowCount
            val current = database
            if (current != null && current.isOpen && openedRevision == manifest.revision) {
                _availableCount.value = manifest.rowCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                _isReady.value = true
                return@withLock
            }

            _isPreparing.value = true
            _isReady.value = false
            try {
                val target = appContext.getDatabasePath(DB_NAME)
                target.parentFile?.let { parent ->
                    check(parent.exists() || parent.mkdirs()) { "تعذر إنشاء مجلد قاعدة بيانات المدن المحلية." }
                }
                openValidated(target, manifest)?.let { existing ->
                    database?.close()
                    database = existing
                    openedRevision = manifest.revision
                    _availableCount.value = manifest.rowCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    _isReady.value = true
                    return@withLock
                }

                val staged = File(target.parentFile, "$DB_NAME.installing")
                if (staged.exists()) check(staged.delete()) { "تعذر إزالة ملف المدن المؤقت غير المكتمل." }
                appContext.assets.open(ASSET_PATH).use { input ->
                    FileOutputStream(staged).use { output ->
                        input.copyTo(output, 1024 * 1024)
                        output.fd.sync()
                    }
                }
                val stagedDatabase = openValidated(staged, manifest)
                    ?: throw IllegalStateException("تعذر قبول ملف GeoNames الإقليمي المرفق. السبب المحدد: $lastValidationFailure (الحجم: ${staged.length()} بايت).")
                stagedDatabase.close()

                val previous = File(target.parentFile, "$DB_NAME.previous")
                if (previous.exists()) check(previous.delete()) { "تعذر إزالة نسخة المدن الاحتياطية القديمة." }
                database?.close()
                database = null
                openedRevision = null

                val hadPrevious = target.exists()
                if (hadPrevious && !target.renameTo(previous)) {
                    throw IllegalStateException("تعذر حفظ نسخة قاعدة المدن الحالية قبل التحديث.")
                }
                if (!staged.renameTo(target)) {
                    if (hadPrevious) previous.renameTo(target)
                    throw IllegalStateException("تعذر تثبيت قاعدة المدن الجديدة.")
                }
                val installed = openValidated(target, manifest)
                if (installed == null) {
                    target.delete()
                    if (hadPrevious) previous.renameTo(target)
                    throw IllegalStateException("فشل التحقق النهائي من قاعدة المدن بعد تثبيتها.")
                }
                database = installed
                openedRevision = manifest.revision
                _availableCount.value = manifest.rowCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                _isReady.value = true
                if (previous.exists()) previous.delete()
            } finally {
                _isPreparing.value = false
            }
        }
    }

    private fun readManifest(): DatasetManifest {
        val lines = appContext.assets.open(EXPECTED_COUNT_ASSET)
            .bufferedReader(Charsets.UTF_8).use { it.readLines() }
        val rowCount = lines.getOrNull(0)?.trim()?.toLongOrNull()
            ?: throw IllegalStateException("ملف تعريف قاعدة GeoNames لا يحتوي على عدد السجلات.")
        val sourceRevision = lines.getOrNull(1)?.trim().orEmpty()
        val datasetSchema = lines.getOrNull(2)?.trim()?.toLongOrNull()
            ?: throw IllegalStateException("إصدار ملف تعريف قاعدة GeoNames غير صالح.")
        val countryCodes = lines.getOrNull(3)?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.toSet()
            ?: emptySet()
        check(rowCount >= MIN_EXPECTED_ROWS && sourceRevision.isNotBlank() &&
            datasetSchema == EXPECTED_DATASET_SCHEMA && countryCodes.size == 22
        ) { "ملف تعريف قاعدة GeoNames الإقليمية قديم أو غير صالح؛ أعد إنشاء قاعدة SQLite." }
        return DatasetManifest(rowCount, sourceRevision, datasetSchema, countryCodes)
    }

    /**
     * Runtime validation intentionally avoids COUNT(*) and PRAGMA quick_check full scans.
     * The build pipeline performs the full integrity, row-count and coverage validation.
     */
    private fun openValidated(file: File, manifest: DatasetManifest): SQLiteDatabase? {
        if (!file.isFile || file.length() < MIN_DATABASE_BYTES) return null
        var candidate: SQLiteDatabase? = null
        return try {
            candidate = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            check(candidate.version == DATABASE_SCHEMA_VERSION)
            check(readMeta(candidate, "row_count") == manifest.rowCount.toString())
            check(readMeta(candidate, "dataset_revision") == manifest.revision)
            check(readMeta(candidate, "dataset_schema") == manifest.datasetSchema.toString())
            check(readMeta(candidate, "country_count") == "22")
            check(tableExists(candidate, "geonames_search_names"))
            check(indexExists(candidate, "idx_geo_latitude_longitude"))
            check(indexExists(candidate, "idx_geo_search_normalized"))
            candidate.rawQuery(
                "SELECT normalizedName FROM geonames_search_names WHERE normalizedName = ? LIMIT 1",
                arrayOf("cairo")
            ).use { check(it.moveToFirst()) }
            candidate.rawQuery(
                "SELECT normalizedName FROM geonames_search_names WHERE normalizedName = ? LIMIT 1",
                arrayOf(ArabicSearchNormalizer.normalize("القاهرة"))
            ).use { check(it.moveToFirst()) }
            candidate
        } catch (error: Exception) {
            lastValidationFailure = error.message ?: error.javaClass.simpleName
            candidate?.close()
            null
        }
    }

    private fun tableExists(database: SQLiteDatabase, table: String): Boolean =
        database.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(table)
        ).use { it.moveToFirst() }

    private fun indexExists(database: SQLiteDatabase, index: String): Boolean =
        database.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='index' AND name=? LIMIT 1",
            arrayOf(index)
        ).use { it.moveToFirst() }

    private fun readMeta(database: SQLiteDatabase, key: String): String? =
        database.rawQuery("SELECT value FROM geonames_meta WHERE key = ?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private suspend fun readyDatabase(): SQLiteDatabase {
        ensureReady()
        return checkNotNull(database) { "قاعدة المدن المحلية غير جاهزة." }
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
            "SELECT $PLACE_COLUMNS FROM geonames_places p ORDER BY p.population DESC LIMIT ?",
            arrayOf(limit.coerceIn(1, MAX_LIMIT).toString())
        )
    }

    /** Prefix lookup over pre-normalized Arabic and Latin aliases; it never scans all places. */
    suspend fun searchByNormalizedPrefix(prefix: String, limit: Int = 50): List<GeoPlaceEntity> =
        withContext(Dispatchers.IO) {
            val escaped = prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            val pattern = "$escaped%"
            readPlaces(
                readyDatabase(),
                """
                    SELECT $PLACE_COLUMNS
                    FROM geonames_places p
                    INNER JOIN (
                        SELECT geoNameId,
                               MIN(CASE WHEN normalizedName = ? THEN 0 ELSE 1 END) AS exactRank
                        FROM geonames_search_names
                        WHERE normalizedName LIKE ? COLLATE NOCASE ESCAPE '\'
                        GROUP BY geoNameId
                    ) matches ON matches.geoNameId = p.geoNameId
                    ORDER BY matches.exactRank ASC, p.population DESC
                    LIMIT ?
                """.trimIndent(),
                arrayOf(prefix, pattern, limit.coerceIn(1, MAX_LIMIT).toString())
            )
        }

    suspend fun findNearestCandidates(
        lat: Double, lon: Double, minLat: Double, maxLat: Double,
        minLon: Double, maxLon: Double, longitudeScale: Double
    ): List<GeoPlaceEntity> = withContext(Dispatchers.IO) {
        val args = GeoNamesNearestQueryArgs.build(
            lat = lat,
            lon = lon,
            minLat = minLat,
            maxLat = maxLat,
            minLon = minLon,
            maxLon = maxLon,
            longitudeScale = longitudeScale
        )
        readPlaces(
            readyDatabase(),
            """
                SELECT $PLACE_COLUMNS
                FROM geonames_places p
                WHERE p.latitude >= ? AND p.latitude <= ?
                  AND (
                    (? <= ? AND p.longitude >= ? AND p.longitude <= ?)
                    OR
                    (? > ? AND (p.longitude >= ? OR p.longitude <= ?))
                  )
                ORDER BY (
                    (p.latitude - ?)*(p.latitude - ?) +
                    (
                        CASE WHEN ABS(p.longitude - ?) > 180 THEN 360 - ABS(p.longitude - ?)
                             ELSE ABS(p.longitude - ?) END
                    ) * ? *
                    (
                        CASE WHEN ABS(p.longitude - ?) > 180 THEN 360 - ABS(p.longitude - ?)
                             ELSE ABS(p.longitude - ?) END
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
            "SELECT $PLACE_COLUMNS FROM geonames_places p WHERE p.featureCode != 'PPLC' LIMIT 1",
            emptyArray()
        ).firstOrNull()
    }

    private fun scalarInt(database: SQLiteDatabase, sql: String): Int =
        database.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    private fun readPlaces(database: SQLiteDatabase, sql: String, args: Array<String>): List<GeoPlaceEntity> =
        database.rawQuery(sql, args).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toGeoPlace()) }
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
        alternateNames = getString(13),
        arabicName = getString(14)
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
        private const val MIN_EXPECTED_ROWS = 10_000L
        private const val MIN_DATABASE_BYTES = 100_000L
        private const val EXPECTED_DATASET_SCHEMA = 6L
        private const val DATABASE_SCHEMA_VERSION = 1
        private const val MAX_LIMIT = 200
        private const val PLACE_COLUMNS =
            "p.geoNameId, p.name, p.asciiName, p.countryName, p.countryIso, p.admin1, p.admin2, " +
                "p.latitude, p.longitude, p.featureClass, p.featureCode, p.population, p.timeZoneId, " +
                "p.alternateNames, p.arabicName"
    }
}