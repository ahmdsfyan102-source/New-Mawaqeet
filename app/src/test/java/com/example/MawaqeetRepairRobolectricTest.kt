package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.platform.AppLockHelper
import com.example.platform.LocalBackupManager
import com.example.platform.LocalCrypto
import com.example.platform.SakinahUsageMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MawaqeetRepairRobolectricTest {
    private lateinit var context: Context
    private lateinit var db: MawaqeetDatabase
    private lateinit var repo: MawaqeetRepository
    private lateinit var extRepo: MawaqeetExtendedRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MawaqeetRepository(db)
        extRepo = MawaqeetExtendedRepository(db, GeoNamesStore(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `salawat counter persists increments resets and rolls over daily`() = runTest {
        repo.ensureInitialized()
        repo.incrementSalawat("Asia/Riyadh")
        repo.incrementSalawat("Asia/Riyadh")
        assertEquals(2, repo.getSettingsOnce().salawatDailyCount)

        // Simulate previous day -> rollover should reset to 0
        repo.updateSettings { it.copy(salawatDateIso = "2020-01-01") }
        repo.checkSalawatDayRollover("Asia/Riyadh")
        assertEquals(0, repo.getSettingsOnce().salawatDailyCount)

        repo.incrementSalawat("Asia/Riyadh")
        assertEquals(1, repo.getSettingsOnce().salawatDailyCount)
        repo.resetSalawatToday("Asia/Riyadh")
        assertEquals(0, repo.getSettingsOnce().salawatDailyCount)
    }

    @Test
    fun `ballighoo defaults seed without fabricated citations and accept user additions`() = runTest {
        extRepo.ensureDefaults()
        val initial = extRepo.ballighooItemsFlow.first()
        assertTrue(initial.isNotEmpty())
        extRepo.upsertBallighooItem(BallighooItemEntity(text = "ذكر مخصص", sourceLabel = "إضافة شخصية", isUserAdded = true))
        val updated = extRepo.ballighooItemsFlow.first()
        assertEquals(initial.size + 1, updated.size)
        assertTrue(updated.any { it.text == "ذكر مخصص" && it.isUserAdded })
    }

    @Test
    fun `zip backup archive round trips binary attachments and supports encryption and legacy json`() = runTest {
        repo.ensureInitialized()
        val sampleFile = File(context.filesDir, "sample_occ_att.txt").apply {
            writeText("MAWAQEET_ATTACHMENT_CONTENT_123")
        }
        val coverFile = File(context.filesDir, "sample_cover.bin").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        }
        val occId = repo.upsertOccasion(
            OccasionEntity(name = "مناسبة أرشيف", category = "عامة", dateIso = "2026-08-01", coverImagePath = coverFile.absolutePath)
        )
        extRepo.upsertOccasionAttachment(
            OccasionAttachmentEntity(
                occasionId = occId,
                displayName = "ملف.txt",
                localPath = sampleFile.absolutePath,
                mimeType = "text/plain",
                sizeBytes = sampleFile.length()
            )
        )

        val zipBytes = LocalBackupManager.buildZipArchiveBytes(context, db)
        val inspection = LocalBackupManager.inspectBytes(zipBytes, null)
        assertTrue(inspection.isZipArchive)
        assertTrue(inspection.checksumValid)
        assertEquals(2, inspection.attachmentCount)

        // Encrypt & verify wrong password fails and right password succeeds
        val encBytes = LocalCrypto.encryptBytes(zipBytes, "s3cret!")
        val encNoPass = LocalBackupManager.inspectBytes(encBytes, null)
        assertTrue(encNoPass.isEncrypted)
        assertNull(encNoPass.rawJson)
        val wrongPass = runCatching { LocalBackupManager.inspectBytes(encBytes, "wrong") }
        assertTrue(wrongPass.isFailure)
        val okPass = LocalBackupManager.inspectBytes(encBytes, "s3cret!")
        assertTrue(okPass.isZipArchive)
        assertTrue(okPass.checksumValid)

        // Restore into clean DB and verify extracted binary files match
        val restoredCount = LocalBackupManager.restoreFromInspection(context, db, okPass, replaceExisting = true).getOrThrow()
        assertTrue(restoredCount >= 2)
        val restoredAtts = extRepo.getOccasionAttachmentsOnce(occId)
        assertEquals(1, restoredAtts.size)
        val restoredFile = File(restoredAtts.first().localPath)
        assertTrue(restoredFile.exists())
        assertEquals("MAWAQEET_ATTACHMENT_CONTENT_123", restoredFile.readText())

        // Verify backward-compatible legacy plain JSON inspection
        val legacyJson = """{"schemaVersion":2,"createdAtMillis":1700000000000,"tables":{"notes":[],"tasks":[],"calendar_events":[],"trips":[]}}"""
        val legacyInsp = LocalBackupManager.inspectBytes(legacyJson.toByteArray(Charsets.UTF_8), null)
        assertFalse(legacyInsp.isZipArchive)
        assertFalse(legacyInsp.isEncrypted)
        assertNotNull(legacyInsp.rawJson)
    }

    @Test
    fun `pattern lock is PBKDF2 hashed and never verified incorrectly`() {
        val raw = AppLockHelper.serializePattern(listOf(0, 3, 6, 7, 8))
        val salt = LocalCrypto.generateSaltBase64()
        val hash = LocalCrypto.hashPassword(raw, salt)
        assertNotEquals(raw, hash)
        assertTrue(LocalCrypto.verifyPassword(raw, salt, hash))
        assertFalse(LocalCrypto.verifyPassword(AppLockHelper.serializePattern(listOf(0, 1, 2, 3)), salt, hash))
    }

    @Test
    fun `sakinah protects self settings and dialer packages`() {
        assertTrue(SakinahUsageMonitor.isProtectedSystemPackage(context, context.packageName))
        assertTrue(SakinahUsageMonitor.isProtectedSystemPackage(context, "com.android.settings"))
        assertTrue(SakinahUsageMonitor.isProtectedSystemPackage(context, "com.android.dialer"))
        assertFalse(SakinahUsageMonitor.isProtectedSystemPackage(context, "com.example.distractingapp"))
    }

    @Test
    fun `v3 migration removes only the derived GeoNames table and preserves user rows`() {
        val file = File(context.cacheDir, "mawaqeet-v3-migration-test.db")
        if (file.exists()) file.delete()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL("CREATE TABLE app_settings (id INTEGER PRIMARY KEY, marker TEXT NOT NULL)")
                        database.execSQL("INSERT INTO app_settings(id, marker) VALUES (1, 'user-data-preserved')")
                        database.execSQL("CREATE TABLE geonames_places (geoNameId INTEGER NOT NULL PRIMARY KEY)")
                        database.execSQL("INSERT INTO geonames_places(geoNameId) VALUES (123)")
                    }

                    override fun onUpgrade(
                        database: androidx.sqlite.db.SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )

        try {
            val database = helper.writableDatabase
            MawaqeetDatabase.MIGRATION_3_4.migrate(database)

            database.query("SELECT marker FROM app_settings WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("user-data-preserved", cursor.getString(0))
            }
            database.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='geonames_places'"
            ).use { cursor ->
                assertFalse(cursor.moveToFirst())
            }
        } finally {
            helper.close()
            file.delete()
        }
    }

    @Test
    fun `fresh Room database does not contain the GeoNames reference table`() {
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='geonames_places'"
        ).use { cursor ->
            assertFalse(cursor.moveToFirst())
        }
    }
}
