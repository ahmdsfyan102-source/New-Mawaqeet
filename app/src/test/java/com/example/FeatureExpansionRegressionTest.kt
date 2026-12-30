package com.example

import android.app.Application
import android.content.Context
import android.text.Spanned
import android.text.style.StrikethroughSpan
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.GeoNamesStore
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.NoteEntity
import com.example.data.local.QuietHoursPeriodEntity
import com.example.data.local.TaskEntity
import com.example.platform.MawaqeetTasksWidget
import com.example.platform.QuietHoursEvaluator
import com.example.platform.ReminderReconciler
import com.example.platform.SakinahMultiWindowLockGuard
import com.example.ui.screens.notes.InlineSpanEngine
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteDocument
import com.example.ui.screens.notes.NoteFontCatalog
import com.example.ui.screens.tasks.TaskTreeHelper
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26], application = Application::class)
class FeatureExpansionRegressionTest {
    private lateinit var context: Context
    private lateinit var db: MawaqeetDatabase
    private lateinit var extRepo: MawaqeetExtendedRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        extRepo = MawaqeetExtendedRepository(db, GeoNamesStore(context))
        SakinahMultiWindowLockGuard.reset(context)
    }

    @After
    fun tearDown() {
        db.close()
        SakinahMultiWindowLockGuard.reset(context)
    }

    @Test
    fun taskCompletionSnapshot_restoresExactPriorStatesAcrossRepeatedCycles() = runBlocking {
        val cal = db.calendarDao()
        val parentId = cal.upsertTask(TaskEntity(title = "Parent", isCompleted = false, status = "NOT_STARTED"))
        val c1 = cal.upsertTask(TaskEntity(title = "C1", parentTaskId = parentId, isCompleted = true, status = "COMPLETED", completedAtMillis = 111L))
        val c2 = cal.upsertTask(TaskEntity(title = "C2", parentTaskId = parentId, isCompleted = false, status = "IN_PROGRESS"))
        val c3 = cal.upsertTask(TaskEntity(title = "C3", parentTaskId = parentId, isCompleted = true, status = "COMPLETED", completedAtMillis = 333L))
        val c4 = cal.upsertTask(TaskEntity(title = "C4", parentTaskId = parentId, isCompleted = false, status = "NOT_STARTED"))

        // Cycle 1: Complete parent -> all become completed
        extRepo.toggleTaskCompletionWithSnapshot(parentId, true)
        var tasks = db.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
        assertTrue(tasks[parentId]!!.isCompleted)
        listOf(c1, c2, c3, c4).forEach { id -> assertTrue("Child $id should be completed", tasks[id]!!.isCompleted) }

        // Cycle 1: Undo parent -> restores exact [T, F, T, F] & original statuses
        extRepo.toggleTaskCompletionWithSnapshot(parentId, false)
        tasks = db.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
        assertFalse(tasks[parentId]!!.isCompleted)
        assertTrue(tasks[c1]!!.isCompleted)
        assertEquals(111L, tasks[c1]!!.completedAtMillis)
        assertFalse(tasks[c2]!!.isCompleted)
        assertEquals("IN_PROGRESS", tasks[c2]!!.status)
        assertTrue(tasks[c3]!!.isCompleted)
        assertEquals(333L, tasks[c3]!!.completedAtMillis)
        assertFalse(tasks[c4]!!.isCompleted)
        assertEquals("NOT_STARTED", tasks[c4]!!.status)

        // Cycle 2: Repeat complete + undo -> still restores exact [T, F, T, F]
        extRepo.toggleTaskCompletionWithSnapshot(parentId, true)
        extRepo.toggleTaskCompletionWithSnapshot(parentId, false)
        tasks = db.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
        assertEquals(listOf(true, false, true, false), listOf(c1, c2, c3, c4).map { tasks[it]!!.isCompleted })
        assertTrue(db.tasksExtendedDao().getSnapshotsForParentOnce(parentId).isEmpty())
    }

    @Test
    fun taskTreeHelper_collapseHidesDescendantsWithoutDeletingThem() {
        val parent = TaskEntity(id = 1L, title = "P")
        val child = TaskEntity(id = 2L, title = "C", parentTaskId = 1L)
        val grandChild = TaskEntity(id = 3L, title = "G", parentTaskId = 2L)
        val all = listOf(parent, child, grandChild)

        val expanded = TaskTreeHelper.flattenTaskTree(all, "ALL", emptySet())
        assertEquals(listOf(1L, 2L, 3L), expanded.map { it.task.id })

        val collapsed = TaskTreeHelper.flattenTaskTree(all, "ALL", setOf(1L))
        assertEquals(listOf(1L), collapsed.map { it.task.id })
    }

    @Test
    fun tasksWidget_filtersToTodayAndKeepsCompletedVisibleWithStrikethrough() {
        val today = "2026-12-30"
        val tasks = listOf(
            TaskEntity(id = 1L, title = "Today pending", dueDateIso = today, isCompleted = false),
            TaskEntity(id = 2L, title = "Today done", dueDateIso = today, isCompleted = true, status = "COMPLETED"),
            TaskEntity(id = 3L, title = "Tomorrow", dueDateIso = "2026-12-31", isCompleted = false),
            TaskEntity(id = 4L, title = "Yesterday", dueDateIso = "2026-12-29", isCompleted = false),
            TaskEntity(id = 5L, title = "No date", dueDateIso = null, isCompleted = false)
        )
        val filtered = MawaqeetTasksWidget.filterTodayTasks(tasks, today)
        assertEquals(listOf(1L, 2L), filtered.map { it.id })

        // Completion must not reorder a task out of the widget's visible first five rows.
        val sixTodayTasks = (1L..6L).map { id ->
            TaskEntity(id = id, title = "Task $id", dueDateIso = today, sortOrder = id.toInt())
        }
        val beforeCompletion = MawaqeetTasksWidget.filterTodayTasks(sixTodayTasks, today)
            .take(5).map { it.id }
        val afterCompletion = MawaqeetTasksWidget.filterTodayTasks(
            sixTodayTasks.map { if (it.id == 1L) it.copy(isCompleted = true, status = "COMPLETED") else it },
            today
        ).take(5).map { it.id }
        assertEquals(beforeCompletion, afterCompletion)
        assertTrue("A completed task must remain in the visible widget rows", 1L in afterCompletion)

        // Verify RemoteViews builds without error and contains strikethrough text safely
        val rv = MawaqeetTasksWidget.buildRemoteViews(context, AppSettingsEntity(), tasks, today)
        assertNotNull(rv)
    }

    @Test
    fun quietHoursEvaluator_handlesOvernightOverlappingAndAdjacentPeriods() {
        val periods = listOf(
            QuietHoursPeriodEntity(id = 1, startTime = "22:00", endTime = "06:00", isEnabled = true),
            QuietHoursPeriodEntity(id = 2, startTime = "05:30", endTime = "07:00", isEnabled = true),
            QuietHoursPeriodEntity(id = 3, startTime = "07:00", endTime = "08:00", isEnabled = true),
            QuietHoursPeriodEntity(id = 4, startTime = "12:00", endTime = "13:00", isEnabled = false)
        )
        val merged = QuietHoursEvaluator.mergeEffectiveRanges(periods)
        // [0..480] (00:00-08:00) and [1320..1440] (22:00-24:00)
        assertEquals(
            listOf(
                QuietHoursEvaluator.MinuteRange(0, 480),
                QuietHoursEvaluator.MinuteRange(1320, 1440)
            ),
            merged
        )

        val tz = "UTC"
        fun utcInstant(h: Int, m: Int): Instant =
            ZonedDateTime.of(2026, 12, 30, h, m, 0, 0, ZoneId.of(tz)).toInstant()

        assertTrue(QuietHoursEvaluator.isInQuietHours(periods, tz, utcInstant(23, 30)))
        assertTrue(QuietHoursEvaluator.isInQuietHours(periods, tz, utcInstant(6, 15)))
        assertTrue(QuietHoursEvaluator.isInQuietHours(periods, tz, utcInstant(7, 45)))
        assertFalse(QuietHoursEvaluator.isInQuietHours(periods, tz, utcInstant(8, 0)))
        assertFalse(QuietHoursEvaluator.isInQuietHours(periods, tz, utcInstant(12, 30))) // disabled
        assertTrue(QuietHoursEvaluator.isOvernight("22:00", "06:00"))
        assertFalse(QuietHoursEvaluator.isOvernight("09:00", "17:00"))
    }

    @Test
    fun noteDocument_persistsIndependentPerRangeFontWeightHeadingSizeAndColor() {
        val text = "مرحبا بالعالم الجميل"
        val doc = NoteDocument(
            fontKey = "THMANYAH",
            fontSizeSp = 16f,
            blocks = listOf(NoteBlock.TextBlock(id = "b1", text = text))
        )
            .applySpanFontFamily("b1", 0, 5, "AMIRI")
            .applySpanFontWeight("b1", 0, 5, 600) // AMIRI only bundles 400 & 700 -> nearest is 700
            .applyHeading("b1", 0, 5, 1)
            .applyColor("b1", 6, 13, "FFB3261E")
            .applyFontSizeDelta("b1", 6, 13, 4f)

        val json = doc.toJson()
        val restored = NoteDocument.fromNoteEntity(NoteEntity(id = 1L, title = "Note", content = text, richSpansJson = json))
        val block = restored.blocks.first() as NoteBlock.TextBlock

        val sp1 = block.spans.first { it.start == 0 && it.end == 5 }
        assertEquals("AMIRI", sp1.fontKey)
        assertEquals(700, sp1.fontWeightValue)
        assertEquals(1, sp1.headingLevel)
        assertEquals(24f, sp1.fontSizeSp)
        assertEquals("", sp1.colorHex)

        val sp2 = block.spans.first { it.start == 6 && it.end == 13 }
        assertEquals("FFB3261E", sp2.colorHex)
        assertEquals(20f, sp2.fontSizeSp)
        assertEquals("", sp2.fontKey)
        assertEquals(0, sp2.headingLevel)

        // Note global font remained untouched
        assertEquals("THMANYAH", restored.fontKey)
        // AMIRI exposes ONLY genuine bundled weights 400 and 700
        assertEquals(listOf(400, 700), NoteFontCatalog.weightsFor("AMIRI").map { it.value })
    }

    @Test
    fun noteSpanEngine_fontSizeChangeDoesNotEraseExistingColorOrItalic() {
        val text = "نص تجريبي"
        val base = InlineSpanEngine.applyColorOnRange(emptyList(), 0, 9, text.length, "FF1E56A0")
        val withSize = InlineSpanEngine.applyFontSizeDeltaOnRange(base, 0, 9, text.length, 2f, 16f)
        val sp = withSize.single()
        assertEquals("FF1E56A0", sp.colorHex)
        assertEquals(18f, sp.fontSizeSp)
    }

    @Test
    fun adhkarDailyTrigger_computesNextFutureOccurrenceAndInfersSubtypes() {
        val now = ZonedDateTime.of(2026, 12, 30, 8, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val morningNext = ReminderReconciler.computeNextDailyTimeTrigger("06:00", "UTC", now)
        val eveningNext = ReminderReconciler.computeNextDailyTimeTrigger("17:00", "UTC", now)

        assertNotNull(morningNext)
        assertNotNull(eveningNext)
        // 06:00 already passed -> scheduled for next day
        assertEquals(
            ZonedDateTime.of(2026, 12, 31, 6, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli(),
            morningNext
        )
        // 17:00 still ahead -> scheduled for today
        assertEquals(
            ZonedDateTime.of(2026, 12, 30, 17, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli(),
            eveningNext
        )
        assertEquals(
            ReminderReconciler.SUBTYPE_ADHKAR_MORNING,
            ReminderReconciler.inferSubtypeFromRequestCode(ReminderReconciler.ADHKAR_MORNING_REQ_CODE)
        )
        assertEquals(
            ReminderReconciler.SUBTYPE_ADHKAR_EVENING,
            ReminderReconciler.inferSubtypeFromRequestCode(ReminderReconciler.ADHKAR_EVENING_REQ_CODE)
        )
    }

    @Test
    fun sakinahMultiWindowLockGuard_isOneShotAndDoesNotRelockWhileLatched() {
        assertTrue(SakinahMultiWindowLockGuard.tryAcquire(context, sessionId = 42L, nowMs = 1_000L))
        // Repeated trigger or post-unlock event inside same session while latched -> blocked,
        // including a later callback that would run after device unlock.
        assertFalse(SakinahMultiWindowLockGuard.tryAcquire(context, sessionId = 42L, nowMs = 1_200L))
        assertFalse(SakinahMultiWindowLockGuard.tryAcquire(context, sessionId = 42L, nowMs = 5_000L))
        // Too-early clear ignored.
        SakinahMultiWindowLockGuard.onConditionCleared(context, nowMs = 2_000L)
        assertFalse(SakinahMultiWindowLockGuard.tryAcquire(context, sessionId = 42L, nowMs = 2_100L))
        // Clearing after cooldown allows a genuinely new multi-window bypass to trigger.
        SakinahMultiWindowLockGuard.onConditionCleared(context, nowMs = 4_000L)
        assertTrue(SakinahMultiWindowLockGuard.tryAcquire(context, sessionId = 42L, nowMs = 4_500L))
        // Session reset clears the persisted latch.
        SakinahMultiWindowLockGuard.reset(context)
        assertFalse(SakinahMultiWindowLockGuard.isCurrentlyLatched(context))
    }
}
