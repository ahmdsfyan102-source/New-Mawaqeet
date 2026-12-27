package com.example.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Idempotent, versioned, streaming offline importer for the build-generated allCountries populated-place
 * dataset. Import requests are serialized so first-launch searches wait for complete local data.
 */
object GeoNamesImporter {
    const val ASSET_PATH = "geonames_places.gzbin"
    const val CURRENT_VERSION = 2
    private const val MIN_EXPECTED_DATASET_ROWS = 1_000_000
    private const val EXPECTED_MANIFEST_SCHEMA = 3L
    private const val PREFS_NAME = "mawaqeet_geonames_meta"
    private const val KEY_IMPORTED_VERSION = "imported_version"
    private const val KEY_IMPORTED_DATASET_REVISION = "imported_dataset_revision"
    private const val KEY_IMPORT_STARTED_VERSION = "import_started_version"
    private const val KEY_IMPORT_STARTED_DATASET_REVISION = "import_started_dataset_revision"
    private const val EXPECTED_COUNT_ASSET = "geonames_places.expected_count"

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _importedCount = MutableStateFlow(0)
    val importedCount: StateFlow<Int> = _importedCount.asStateFlow()

    private val _expectedCount = MutableStateFlow(0L)
    val expectedCount: StateFlow<Long> = _expectedCount.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val importMutex = Mutex()

    suspend fun ensureImported(context: Context, db: MawaqeetDatabase) = withContext(Dispatchers.IO) {
        importMutex.withLock {
            _isReady.value = false
            _lastError.value = null
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existingCount = db.geoPlaceDao().countPlaces()
            val savedVersion = prefs.getInt(KEY_IMPORTED_VERSION, 0)
            val manifest = runCatching {
                context.assets.open(EXPECTED_COUNT_ASSET).bufferedReader(Charsets.UTF_8).use {
                    it.readLines()
                }
            }.getOrElse { error ->
                _isReady.value = false
                _lastError.value = error.message ?: "تعذر قراءة ملف تعريف قاعدة المدن."
                throw IllegalStateException("تعذر قراءة ملف تعريف قاعدة المدن المحلية.", error)
            }
            val expectedCount = manifest.getOrNull(0)?.trim()?.toLongOrNull()
                ?: run {
                    val message = "ملف بيانات المدن لا يحتوي على عدد السجلات المتوقع."
                    _lastError.value = message
                    throw IllegalStateException(message)
                }
            val sourceRevision = manifest.getOrNull(1)?.trim().orEmpty()
            val manifestSchema = manifest.getOrNull(2)?.trim()?.toLongOrNull()
            // Include the transformation schema in the persisted revision so any output-mapping
            // change forces a fresh Room import even if GeoNames' ZIP timestamp and row count match.
            val datasetRevision = if (sourceRevision.isNotBlank() && manifestSchema != null) {
                "$sourceRevision:$manifestSchema"
            } else {
                ""
            }
            if (expectedCount < MIN_EXPECTED_DATASET_ROWS.toLong() ||
                datasetRevision.isBlank() ||
                manifestSchema != EXPECTED_MANIFEST_SCHEMA
            ) {
                val message = "ملف تعريف بيانات GeoNames قديم أو غير صالح؛ أعد تجهيز allCountries."
                _lastError.value = message
                throw IllegalStateException(message)
            }
            _expectedCount.value = expectedCount
            val savedDatasetRevision = prefs.getString(KEY_IMPORTED_DATASET_REVISION, null)

            if (savedVersion >= CURRENT_VERSION &&
                savedDatasetRevision == datasetRevision &&
                existingCount.toLong() >= expectedCount
            ) {
                _importedCount.value = existingCount
                _lastError.value = null
                _isReady.value = true
                return@withLock
            }

            _isImporting.value = true
            _isReady.value = false
            _lastError.value = null
            try {
                val sdb: SupportSQLiteDatabase = db.openHelper.writableDatabase

                // Version 2 replaces the former cities500-only cache with every GeoNames
                // populated-place record from allCountries. Clear the old derived cache once,
                // then preserve partial progress on retry if an import is interrupted.
                val startedVersion = prefs.getInt(KEY_IMPORT_STARTED_VERSION, 0)
                val startedDatasetRevision = prefs.getString(KEY_IMPORT_STARTED_DATASET_REVISION, null)
                if (startedVersion < CURRENT_VERSION || startedDatasetRevision != datasetRevision) {
                    // A different official dump means this is a new dataset, even when its
                    // populated-place row count happens to be identical.
                    sdb.execSQL("DELETE FROM geonames_places")
                    check(
                        prefs.edit()
                            .putInt(KEY_IMPORT_STARTED_VERSION, CURRENT_VERSION)
                            .putString(KEY_IMPORT_STARTED_DATASET_REVISION, datasetRevision)
                            .commit()
                    ) { "تعذر حفظ حالة بدء تحديث قاعدة المدن." }
                }

                _importedCount.value = existingCount
                importFromStream(context, sdb, existingCount)
                val totalRows = db.geoPlaceDao().countPlaces()

                check(totalRows.toLong() >= expectedCount) {
                    "قاعدة المدن غير مكتملة: تم استيراد ${totalRows} سجلًا من أصل ${expectedCount}. ستُستكمل المحاولة عند إعادة فتح البحث."
                }
                check(
                    prefs.edit()
                        .putInt(KEY_IMPORTED_VERSION, CURRENT_VERSION)
                        .putString(KEY_IMPORTED_DATASET_REVISION, datasetRevision)
                        .remove(KEY_IMPORT_STARTED_VERSION)
                        .remove(KEY_IMPORT_STARTED_DATASET_REVISION)
                        .commit()
                ) { "تعذر حفظ إصدار قاعدة بيانات المدن." }

                _importedCount.value = totalRows
                _isReady.value = true
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _lastError.value = error.message ?: error.javaClass.simpleName
                _isReady.value = false
                throw IllegalStateException(
                    "فشل تجهيز قاعدة GeoNames المحلية: ${_lastError.value}",
                    error
                )
            } finally {
                _isImporting.value = false
            }
        }
    }

    private fun importFromStream(context: Context, sdb: SupportSQLiteDatabase, startingRows: Int): Int {
        val sql = """
            INSERT OR IGNORE INTO geonames_places
            (geoNameId, name, asciiName, countryName, countryIso, admin1, admin2, latitude, longitude, featureClass, featureCode, population, timeZoneId, alternateNames)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        var parsedRows = 0
        var batchCount = 0
        var lastReported = startingRows
        context.assets.open(ASSET_PATH).use { raw ->
            GZIPInputStream(raw).use { gz ->
                BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 64 * 1024).use { reader ->
                    val stmt = sdb.compileStatement(sql)
                    sdb.beginTransaction()
                    try {
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val row = line!!.split('\t')
                            if (row.size < 13) continue
                            val gid = row[0].toLongOrNull() ?: continue
                            val lat = row[7].toDoubleOrNull() ?: continue
                            val lon = row[8].toDoubleOrNull() ?: continue
                            val pop = row[11].toLongOrNull() ?: 0L
                            if (!lat.isFinite() || lat !in -90.0..90.0 || !lon.isFinite()) continue

                            stmt.clearBindings()
                            stmt.bindLong(1, gid)
                            stmt.bindString(2, row[1])
                            stmt.bindString(3, row[2])
                            stmt.bindString(4, row[3])
                            stmt.bindString(5, row[4])
                            stmt.bindString(6, row[5])
                            stmt.bindString(7, row[6])
                            stmt.bindDouble(8, lat)
                            stmt.bindDouble(9, lon)
                            stmt.bindString(10, row[9])
                            stmt.bindString(11, row[10])
                            stmt.bindLong(12, pop)
                            stmt.bindString(13, row[12])
                            stmt.bindString(14, if (row.size > 13) row[13] else "")
                            stmt.executeInsert()

                            parsedRows++
                            batchCount++
                            if (batchCount >= 5_000) {
                                sdb.setTransactionSuccessful()
                                sdb.endTransaction()
                                sdb.beginTransaction()
                                batchCount = 0
                                if (parsedRows >= lastReported - startingRows + 25_000 || _importedCount.value == 0) {
                                    lastReported = maxOf(startingRows, parsedRows)
                                    _importedCount.value = lastReported
                                }
                            }
                        }
                        sdb.setTransactionSuccessful()
                    } finally {
                        sdb.endTransaction()
                        stmt.close()
                    }
                }
            }
        }
        return parsedRows
    }
}
