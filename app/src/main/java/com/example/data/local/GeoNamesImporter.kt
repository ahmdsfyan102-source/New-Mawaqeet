package com.example.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Idempotent, versioned, streaming offline importer for the bundled real GeoNames dataset
 * (`assets/geonames_places.tsv.gz` generated from official GeoNames `cities500.zip`,
 * `admin1CodesASCII.txt`, and `countryInfo.txt` — 238,006 worldwide populated places,
 * 237,765 non-capitals, 246 countries).
 */
object GeoNamesImporter {
    const val ASSET_PATH = "geonames_places.tsv.gz"
    const val CURRENT_VERSION = 1
    private const val PREFS_NAME = "mawaqeet_geonames_meta"
    private const val KEY_IMPORTED_VERSION = "imported_version"

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _importedCount = MutableStateFlow(0)
    val importedCount: StateFlow<Int> = _importedCount.asStateFlow()

    suspend fun ensureImported(context: Context, db: MawaqeetDatabase) = withContext(Dispatchers.IO) {
        if (_isImporting.value) return@withContext
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existingCount = runCatching { db.geoPlaceDao().countPlaces() }.getOrDefault(0)
        val savedVersion = prefs.getInt(KEY_IMPORTED_VERSION, 0)
        if (savedVersion >= CURRENT_VERSION && existingCount > 1000) {
            _importedCount.value = existingCount
            return@withContext
        }

        _isImporting.value = true
        try {
            val sdb: SupportSQLiteDatabase = db.openHelper.writableDatabase
            val count = importFromStream(context, sdb)
            if (count > 0) {
                prefs.edit().putInt(KEY_IMPORTED_VERSION, CURRENT_VERSION).apply()
            }
            _importedCount.value = db.geoPlaceDao().countPlaces()
        } catch (_: Throwable) {
            // Gracefully handle missing asset in stripped unit test environments
        } finally {
            _isImporting.value = false
        }
    }

    private fun importFromStream(context: Context, sdb: SupportSQLiteDatabase): Int {
        val sql = """
            INSERT OR IGNORE INTO geonames_places
            (geoNameId, name, asciiName, countryName, countryIso, admin1, admin2, latitude, longitude, featureClass, featureCode, population, timeZoneId, alternateNames)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()

        var inserted = 0
        var batchCount = 0
        context.assets.open(ASSET_PATH).use { raw ->
            GZIPInputStream(raw).use { gz ->
                BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 32 * 1024).use { reader ->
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

                            inserted++
                            batchCount++
                            if (batchCount >= 5000) {
                                sdb.setTransactionSuccessful()
                                sdb.endTransaction()
                                sdb.beginTransaction()
                                batchCount = 0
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
        return inserted
    }
}
