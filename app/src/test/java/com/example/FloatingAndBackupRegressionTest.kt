package com.example

import android.content.Context
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.floating.*
import com.example.platform.*
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteDocument
import com.example.ui.screens.sakinah.DurationDialMath
import kotlinx.coroutines.runBlocking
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
class FloatingAndBackupRegressionTest {

    private lateinit var context: Context
    private lateinit var db: MawaqeetDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        SakinahDeviceLockCoordinator.resetGuardForTests()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ==================== PILLAR 1: Sakinah Auto-Lock & Biometrics ====================

    @Test
    fun sakinahLockCoordinator_prefersBiometricSafeGlobalActionOnApi28Plus() {
        val api28 = SakinahDeviceLockCoordinator.selectPreferredLockMethod(
            sdkInt = Build.VERSION_CODES.P,
            accessibilityConnected = true,
            deviceAdminActive = true,
            allowDeviceAdminFallback = false
        )
        assertEquals(DeviceLockMethod.ACCESSIBILITY_GLOBAL_ACTION, api28)

        val api28NoA11yStrictBio = SakinahDeviceLockCoordinator.selectPreferredLockMethod(
            sdkInt = Build.VERSION_CODES.P,
            accessibilityConnected = false,
            deviceAdminActive = true,
            allowDeviceAdminFallback = false
        )
        assertEquals(DeviceLockMethod.NONE, api28NoA11yStrictBio)

        val api26Fallback = SakinahDeviceLockCoordinator.selectPreferredLockMethod(
            sdkInt = Build.VERSION_CODES.O,
            accessibilityConnected = false,
            deviceAdminActive = true,
            allowDeviceAdminFallback = true
        )
        assertEquals(DeviceLockMethod.DEVICE_ADMIN_FALLBACK, api26Fallback)
    }

    @Test
    fun sakinahLockCoordinator_oneShotSessionGuardPreventsRelockLoop() {
        assertTrue(
            SakinahDeviceLockCoordinator.shouldTriggerSessionStartLock(
                sessionId = 42L,
                autoLockEnabled = true,
                isFullPhoneSession = true,
                lastTriggeredSessionId = -1L
            )
        )
        assertFalse(
            SakinahDeviceLockCoordinator.shouldTriggerSessionStartLock(
                sessionId = 42L,
                autoLockEnabled = true,
                isFullPhoneSession = true,
                lastTriggeredSessionId = 42L
            )
        )
        assertFalse(
            SakinahDeviceLockCoordinator.shouldTriggerSessionStartLock(
                sessionId = 43L,
                autoLockEnabled = false,
                isFullPhoneSession = true,
                lastTriggeredSessionId = -1L
            )
        )
    }

    // ==================== PILLAR 2: Quick-Lock Two-Clock Swipe Direction ====================

    @Test
    fun dualSemicircleDials_strictlyMatchVerticalFingerDirectionEverywhere() {
        val zones = listOf(
            // (prevX, prevY) around top, middle, bottom, rim, and inner edge
            Pair(40f, 30f),
            Pair(120f, 100f),
            Pair(180f, 175f),
            Pair(10f, 160f),
            Pair(160f, 25f)
        )
        listOf(true, false).forEach { faceRight ->
            zones.forEach { (px, py) ->
                val dragDown = DurationDialMath.computeSemicircleStepDelta(
                    cx = 100f, cy = 100f, radius = 90f,
                    prevX = px, prevY = py,
                    currX = px + 18f, currY = py + 24f,
                    faceRight = faceRight
                )
                assertTrue("Drag DOWN must be negative for faceRight=$faceRight at ($px,$py)", dragDown < 0f)

                val dragUp = DurationDialMath.computeSemicircleStepDelta(
                    cx = 100f, cy = 100f, radius = 90f,
                    prevX = px, prevY = py,
                    currX = px - 14f, currY = py - 24f,
                    faceRight = faceRight
                )
                assertTrue("Drag UP must be positive for faceRight=$faceRight at ($px,$py)", dragUp > 0f)
            }
        }
    }

    // ==================== PILLAR 3: High-Fidelity PDF Export ====================

    @Test
    fun pdfExporter_validatesPreservesAspectRatioAndOrdersRtlColumns() {
        val (w, h) = PdfExporter.fitAspectRatio(srcW = 2000, srcH = 1000, maxWidth = 400f, maxHeight = 400f)
        assertEquals(400f, w, 0.01f)
        assertEquals(200f, h, 0.01f)

        val bounds = PdfExporter.computeRtlColumnBounds(leftEdge = 40f, totalWidth = 500f, weights = listOf(1f, 2f, 2f))
        assertEquals(3, bounds.size)
        // Column 0 must be on the far RIGHT
        assertEquals(540f, bounds[0].second, 0.01f)
        assertTrue(bounds[0].first > bounds[1].first)
        assertEquals(40f, bounds[2].first, 0.01f)

        val doc = NoteDocument(
            blocks = listOf(
                NoteBlock.TextBlock(text = "عنوان تجريبي عربي"),
                NoteBlock.TableBlock(rows = listOf(listOf("العمود 1", "العمود 2"), listOf("قيمة 1", "قيمة 2"))),
                NoteBlock.ChecklistBlock(items = listOf(com.example.ui.screens.notes.NoteChecklistItem(text = "مهمة", checked = true)))
            )
        )
        val summary = PdfExporter.validateNoteForPdf("ملاحظة", doc, emptyList())
        assertEquals(1, summary.tableCount)
        assertEquals(1, summary.checklistCount)
        assertTrue(summary.estimatedPages >= 1)
    }

    @Test
    fun pdfExporter_handlesMissingImagesAspectRatiosAndMultiColumnRtlMath() {
        // Portrait image constrained by maxHeight
        val (pw, ph) = PdfExporter.fitAspectRatio(srcW = 1000, srcH = 2000, maxWidth = 400f, maxHeight = 300f)
        assertEquals(150f, pw, 0.01f)
        assertEquals(300f, ph, 0.01f)

        // Zero-dimension defensive fallback returns 0f x 0f safely (never crashes or returns NaN)
        val (zw, zh) = PdfExporter.fitAspectRatio(srcW = 0, srcH = 0, maxWidth = 400f, maxHeight = 300f)
        assertEquals(0f, zw, 0.01f)
        assertEquals(0f, zh, 0.01f)

        // RTL column bounds partition exact width with zero overlap or gap
        val bounds = PdfExporter.computeRtlColumnBounds(leftEdge = 38f, totalWidth = 519f, weights = listOf(0.5f, 1.5f, 2f, 1f))
        assertEquals(4, bounds.size)
        assertEquals(38f + 519f, bounds.first().second, 0.05f)
        assertEquals(38f, bounds.last().first, 0.05f)
        for (i in 0 until bounds.lastIndex) {
            assertEquals(bounds[i].first, bounds[i + 1].second, 0.05f)
        }

        // Missing image file triggers warning in pre-export validation
        val doc = NoteDocument(
            blocks = listOf(
                NoteBlock.TextBlock(text = "تقرير مصور"),
                NoteBlock.TableBlock(rows = listOf(listOf("م", "البيان", "الحالة"), listOf("1", "مراجعة", "مكتمل")))
            )
        )
        val missingAtt = NoteAttachmentEntity(
            noteId = 1L,
            attachmentType = "IMAGE",
            displayName = "gone.jpg",
            localPath = "/nonexistent/path/gone.jpg"
        )
        val summary = PdfExporter.validateNoteForPdf("ملاحظة", doc, listOf(missingAtt))
        assertEquals(0, summary.imageCount)
        assertEquals(1, summary.missingImageCount)
        assertEquals(1, summary.tableCount)
        assertTrue(summary.warnings.isNotEmpty())
    }

    // ==================== PILLAR 4: Floating Ball Geometry & Policy ====================

    @Test
    fun floatingBallGeometry_clampsSnapsPartialHidesAndRespectsSakinah() {
        val clamped = FloatingBallGeometry.clampToBounds(
            x = -50f, y = 5000f,
            itemW = 100f, itemH = 100f,
            boundsW = 1080f, boundsH = 2400f,
            insetTop = 60f, insetBottom = 80f
        )
        assertEquals(0f, clamped.x, 0.01f)
        assertEquals(2220f, clamped.y, 0.01f)

        val (snapLeftX, _) = FloatingBallGeometry.snapToEdgeX(120f, 100f, 1080f, marginPx = 8f)
        assertEquals(8f, snapLeftX, 0.01f)
        val (snapRightX, _) = FloatingBallGeometry.snapToEdgeX(900f, 100f, 1080f, marginPx = 8f)
        assertEquals(972f, snapRightX, 0.01f)

        val hiddenLeft = FloatingBallGeometry.partialHideX(100f, 1080f, snappedToLeftPhysical = true, hiddenFraction = 0.5f)
        assertEquals(-50f, hiddenLeft, 0.01f)

        val radial = FloatingBallGeometry.computeRadialPositions(
            ballCenterX = 50f, ballCenterY = 1200f,
            itemCount = 6, radiusPx = 220f, itemSizePx = 110f,
            boundsW = 1080f, boundsH = 2400f,
            insetTop = 60f, insetBottom = 80f
        )
        assertEquals(6, radial.size)
        radial.forEach { pt ->
            assertTrue(pt.x >= 0f && pt.x + 110f <= 1080f)
            assertTrue(pt.y >= 60f && pt.y + 110f <= 2320f)
        }

        // Sakinah policy
        assertFalse(FloatingBallGeometry.shouldRestrictForSakinah(isSakinahActive = false, isStrictMode = false, module = FloatingModuleId.NOTES))
        assertTrue(FloatingBallGeometry.shouldRestrictForSakinah(isSakinahActive = true, isStrictMode = false, module = FloatingModuleId.NOTES))
        assertFalse(FloatingBallGeometry.shouldRestrictForSakinah(isSakinahActive = true, isStrictMode = false, module = FloatingModuleId.TASBEEH))
        assertTrue(FloatingBallGeometry.shouldRestrictForSakinah(isSakinahActive = true, isStrictMode = true, module = FloatingModuleId.TASBEEH))
        assertFalse(FloatingBallGeometry.shouldRestrictForSakinah(isSakinahActive = true, isStrictMode = true, module = FloatingModuleId.SAKINAH))

        // Order & window config serialization round-trip
        val order = listOf(FloatingModuleId.PRAYER, FloatingModuleId.TASBEEH, FloatingModuleId.NOTES)
        assertEquals(order, FloatingBallGeometry.parseModuleOrder(FloatingBallGeometry.serializeModuleOrder(order)))

        val cfgMap = mapOf(FloatingModuleId.NOTES.key to FloatingWindowConfig(320f, 400f, 0.25f, 0.4f, 0.9f, "DARK"))
        val roundTrip = FloatingBallGeometry.parseWindowConfigs(FloatingBallGeometry.serializeWindowConfigs(cfgMap))
        assertEquals(320f, roundTrip[FloatingModuleId.NOTES.key]?.widthDp ?: 0f, 0.01f)
        assertEquals("DARK", roundTrip[FloatingModuleId.NOTES.key]?.appearanceMode)
    }

    // ==================== PILLAR 5: Selective Backup, Merge & Encryption ====================

    @Test
    fun backupSelection_coversAllCategoriesAndSerializesCleanly() {
        val all = BackupCategoryId.defaultAllSelection()
        assertTrue(BackupCategoryId.allTablesOrdered.contains("prayer_notifications"))
        assertTrue(BackupCategoryId.allTablesOrdered.contains("medication_reminders"))
        assertTrue(BackupCategoryId.allTablesOrdered.contains("trip_prep_tasks"))
        assertTrue(BackupCategoryId.allTablesOrdered.contains("quiet_hours_periods"))
        assertTrue(BackupCategoryId.allTablesOrdered.contains("widget_note_pins"))

        val subset = setOf(BackupCategoryId.NOTES, BackupCategoryId.TRIPS)
        assertEquals(subset, BackupCategoryId.parseSelection(BackupCategoryId.serializeSelection(subset)))

        val disclosures = BackupCategoryId.resolveDependencyDisclosures(setOf(BackupCategoryId.TASKS))
        assertTrue(disclosures.any { it.contains("الأصوات") })
    }

    @Test(expected = SecurityException::class)
    fun backupManager_rejectsZipSlipTraversalPaths() {
        LocalBackupManager.validateZipEntryName("files/../../evil.sh")
    }

    @Test
    fun backupManager_selectiveExportIdempotentMergeAndScopedReplaceCheckpoint() {
        runBlocking {
            // Seed Note + Folder + Task
            val noteId = db.calendarDao().upsertNote(NoteEntity(title = "ملاحظة أصلية", content = "محتوى مهم"))
            db.calendarDao().upsertTask(TaskEntity(title = "مهمة باقية", dueDateIso = "2026-01-01"))

            // Attach a real local file to verify attachment dedup bundling
            val attFile = File(context.cacheDir, "backup_test_img.bin").apply { writeBytes("HELLO_IMG_BYTES".toByteArray()) }
            db.notesExtendedDao().upsertAttachment(
                NoteAttachmentEntity(
                    noteId = noteId,
                    attachmentType = "IMAGE",
                    displayName = "backup_test_img.bin",
                    localPath = attFile.absolutePath
                )
            )

            // Export ONLY NOTES category + encrypt
            val zipBytes = LocalBackupManager.buildZipArchiveBytes(context, db, setOf(BackupCategoryId.NOTES))
            val encrypted = LocalCrypto.encryptBytes(zipBytes, "secret123")
            val inspection = LocalBackupManager.inspectBytes(encrypted, "secret123", db)

            assertTrue(inspection.isEncrypted)
            assertTrue(inspection.isZipArchive)
            assertTrue(inspection.checksumValid)
            assertEquals(1, inspection.attachmentCount)
            assertEquals(2, inspection.categoryCounts[BackupCategoryId.NOTES])
            assertNull(inspection.categoryCounts[BackupCategoryId.TASKS])

            // Merge SAME archive twice -> MUST stay idempotent (still 1 note, NOT 2 or 3!)
            val merge1 = LocalBackupManager.restoreAdvanced(context, db, inspection, setOf(BackupCategoryId.NOTES), replaceExisting = false).getOrThrow()
            assertTrue("Expected at least 1 skipped identical row, got ${merge1.skippedCount}", merge1.skippedCount >= 1)
            val notesCountAfterMerge = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM notes").use { c ->
                c.moveToFirst(); c.getInt(0)
            }
            assertEquals(1, notesCountAfterMerge)

            // Scoped Replace on NOTES must NOT wipe TASKS and MUST create a recovery checkpoint
            val replaceReport = LocalBackupManager.restoreAdvanced(context, db, inspection, setOf(BackupCategoryId.NOTES), replaceExisting = true).getOrThrow()
            assertNotNull(replaceReport.checkpointId)
            val tasksStillThere = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM tasks").use { c ->
                c.moveToFirst(); c.getInt(0)
            }
            assertEquals(1, tasksStillThere)
            val journalRows = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM backup_recovery_journal").use { c ->
                c.moveToFirst(); c.getInt(0)
            }
            assertEquals(1, journalRows)

            attFile.delete()
        }
    }
}
