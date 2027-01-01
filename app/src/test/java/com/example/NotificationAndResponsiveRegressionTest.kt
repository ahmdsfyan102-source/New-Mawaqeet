package com.example

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CalendarEventEntity
import com.example.data.local.FinancialObligationEntity
import com.example.data.local.MedicationEntity
import com.example.data.local.MedicationReminderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.OccasionEntity
import com.example.data.local.StudyItemEntity
import com.example.data.local.TaskEntity
import com.example.data.local.TripEntity
import com.example.data.local.TripPrepTaskEntity
import com.example.data.local.TripReminderEntity
import com.example.platform.BuiltInSounds
import com.example.platform.NotificationChannels
import com.example.platform.ReminderReceiver
import com.example.platform.ReminderReconciler
import com.example.platform.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Targeted Robolectric regression suite on Android 8.0 (API 26) covering:
 * - Minimum SDK compatibility (API 26)
 * - Notification channels importance, vibration, and silent/visual-only rules
 * - Cross-table entityId isolation via entity_subtype for TRAVEL entities
 * - Medication pause window and disabled custom reminder checks
 * - Scheduling & cancellation uniqueness across Study, Task, Note, Occasion, Financial
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class NotificationAndResponsiveRegressionTest {

    private lateinit var context: Context
    private lateinit var scheduler: ReminderScheduler
    private lateinit var nm: NotificationManager
    private lateinit var alarmManager: AlarmManager
    private val zoneId = ZoneId.of("UTC")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        scheduler = ReminderScheduler(context)
        nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        scheduler.pruneOrphanedAlarms(emptySet())
    }

    private fun pendingIntentFor(requestCode: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderScheduler.ACTION_TRIGGER_ALARM
                data = Uri.parse("mawaqeet://alarm/$requestCode")
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
        )

    @Test
    fun `minSdkVersion remains Android 8 API 26`() {
        assertEquals(26, context.applicationInfo.minSdkVersion)
    }

    @Test
    fun `occasions channel is high importance and dynamic channels configure sound and vibration`() {
        scheduler.ensureNotificationChannels()
        val occasionsChannel = nm.getNotificationChannel(NotificationChannels.OCCASIONS)
        assertNotNull(occasionsChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, occasionsChannel.importance)

        val audibleId = scheduler.ensureSoundChannel(
            section = "TASK",
            soundKey = BuiltInSounds.KEY_DEFAULT,
            soundUri = null,
            silentForActivity = false
        )
        val audibleChannel = nm.getNotificationChannel(audibleId)
        assertNotNull(audibleChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, audibleChannel.importance)
        assertTrue("Audible dynamic channel must enable vibration", audibleChannel.shouldVibrate())

        val silentId = scheduler.ensureSoundChannel(
            section = "TASK",
            soundKey = BuiltInSounds.KEY_SILENT,
            soundUri = null,
            silentForActivity = false
        )
        val silentChannel = nm.getNotificationChannel(silentId)
        assertNotNull(silentChannel)
        assertNull(silentChannel.sound)
        assertFalse("Silent dynamic channel must disable vibration", silentChannel.shouldVibrate())

        val visualId = scheduler.ensureSoundChannel(
            section = "MEDICATION",
            soundKey = BuiltInSounds.KEY_DEFAULT,
            soundUri = null,
            silentForActivity = true
        )
        val visualChannel = nm.getNotificationChannel(visualId)
        assertNotNull(visualChannel)
        assertNull(visualChannel.sound)
        assertFalse("Visual-only channel for AlertActivity must disable vibration", visualChannel.shouldVibrate())
    }

    @Test
    @Suppress("DEPRECATION") // Robolectric ScheduledAlarm exposes this test-only operation field as deprecated.
    fun `travel entities with identical id remain isolated by request code and subtype`() {
        val now = System.currentTimeMillis()
        val future = now + 3_600_000L

        val trip = TripEntity(
            id = 1L,
            title = "رحلة تجريبية",
            startEpochMillis = future + 7_200_000L,
            endEpochMillis = future + 14_400_000L
        )
        val tripReminder = TripReminderEntity(
            id = 1L,
            tripId = 1L,
            minutesBefore = 60,
            triggerEpochMillis = future,
            isEnabled = true
        )
        val tripPrepTask = TripPrepTaskEntity(
            id = 1L,
            tripId = 1L,
            title = "تجهيز الحقيبة",
            dueEpochMillis = future + 120_000L,
            reminderEnabled = true,
            isCompleted = false
        )
        val tripEvent = CalendarEventEntity(
            id = 1L,
            title = "موعد الرحلة",
            startEpochMillis = future + 600_000L,
            endEpochMillis = future + 1_200_000L,
            sourceType = "TRIP",
            reminderEnabled = true,
            reminderMinutesBefore = 5
        )

        val remCode = ReminderReconciler.scheduleTripReminder(scheduler, tripReminder, trip, now)
        val prepCode = ReminderReconciler.scheduleTripPrepTaskReminder(scheduler, tripPrepTask, trip, now)
        val eventCode = ReminderReconciler.scheduleEvent(scheduler, tripEvent, zoneId.id, now)

        assertNotNull(remCode)
        assertNotNull(prepCode)
        assertNotNull(eventCode)
        assertEquals(3, setOf(remCode, prepCode, eventCode).size)

        assertEquals(ReminderReconciler.SUBTYPE_TRIP_REMINDER, ReminderReconciler.inferSubtypeFromRequestCode(remCode!!))
        assertEquals(ReminderReconciler.SUBTYPE_TRIP_PREP, ReminderReconciler.inferSubtypeFromRequestCode(prepCode!!))
        assertEquals(ReminderReconciler.SUBTYPE_EVENT, ReminderReconciler.inferSubtypeFromRequestCode(eventCode!!))

        val scheduledIntents = Shadows.shadowOf(alarmManager).scheduledAlarms
            .mapNotNull { Shadows.shadowOf(it.operation).savedIntent }
        val subtypes = scheduledIntents.mapNotNull { it.getStringExtra("entity_subtype") }.toSet()
        assertTrue(ReminderReconciler.SUBTYPE_TRIP_REMINDER in subtypes)
        assertTrue(ReminderReconciler.SUBTYPE_TRIP_PREP in subtypes)
        assertTrue(ReminderReconciler.SUBTYPE_EVENT in subtypes)

        // Cancelling one travel entity must not cancel the other two
        ReminderReconciler.cancelTripReminder(scheduler, 1L)
        assertNull(pendingIntentFor(remCode))
        assertNotNull(pendingIntentFor(prepCode))
        assertNotNull(pendingIntentFor(eventCode))

        ReminderReconciler.cancelTripPrepTaskReminder(scheduler, 1L)
        assertNull(pendingIntentFor(prepCode))
        assertNotNull(pendingIntentFor(eventCode))

        ReminderReconciler.cancelEvent(scheduler, 1L)
        assertNull(pendingIntentFor(eventCode))
    }

    @Test
    fun `medication pause window and disabled custom reminder prevent scheduling`() {
        val now = System.currentTimeMillis()
        val todayIso = LocalDate.now(zoneId).toString()

        val activeMed = MedicationEntity(
            id = 5L,
            name = "فيتامين د",
            doseText = "قرص واحد",
            startDateIso = todayIso,
            pausedUntilEpochMillis = null
        )
        val pausedMed = activeMed.copy(pausedUntilEpochMillis = now + 86_400_000L)

        val enabledReminder = MedicationReminderEntity(
            id = 17L,
            medicationId = 5L,
            hour24 = 23,
            minute = 59,
            isEnabled = true,
            recurrenceType = "DAILY",
            startDateIso = todayIso
        )
        val disabledReminder = enabledReminder.copy(isEnabled = false)

        assertNull(ReminderReconciler.scheduleMedicationReminder(scheduler, enabledReminder, pausedMed, zoneId.id, now))
        assertNull(ReminderReconciler.scheduleMedicationReminder(scheduler, disabledReminder, activeMed, zoneId.id, now))

        val scheduledCode = ReminderReconciler.scheduleMedicationReminder(scheduler, enabledReminder, activeMed, zoneId.id, now)
        assertNotNull(scheduledCode)
        assertEquals(ReminderReconciler.SUBTYPE_MED_REMINDER, ReminderReconciler.inferSubtypeFromRequestCode(scheduledCode!!))
        assertEquals(17L, ReminderReconciler.medicationReminderIdFromRequestCode(scheduledCode))

        val savedIntent = Shadows.shadowOf(pendingIntentFor(scheduledCode)).savedIntent
        assertEquals(ReminderReconciler.SUBTYPE_MED_REMINDER, savedIntent.getStringExtra("entity_subtype"))

        ReminderReconciler.cancelMedicationReminder(scheduler, 17L)
        assertNull(pendingIntentFor(scheduledCode))
    }

    @Test
    fun `study task note occasion and financial reminders schedule and cancel cleanly`() {
        val now = System.currentTimeMillis()
        val tomorrow = LocalDate.now(zoneId).plusDays(1)
        val tomorrowIso = tomorrow.toString()
        val tomorrowStart = tomorrow.atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli()

        val study = StudyItemEntity(
            id = 11L,
            itemType = "EXAM",
            title = "اختبار رياضيات",
            startEpochMillis = tomorrowStart,
            endEpochMillis = tomorrowStart + 3_600_000L
        )
        val task = TaskEntity(
            id = 12L,
            title = "إنجاز التقرير",
            dueDateIso = tomorrowIso,
            hasTime = true,
            dueTimeHour = 12,
            dueTimeMinute = 0,
            dueEpochMillis = tomorrow.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli(),
            reminderEnabled = true
        )
        val note = NoteEntity(
            id = 13L,
            title = "ملاحظة مهمة",
            content = "تفاصيل الملاحظة",
            reminderEnabled = true,
            reminderEpochMillis = now + 7_200_000L
        )
        val occasion = OccasionEntity(
            id = 14L,
            name = "مناسبة عائلية",
            category = "PERSONAL",
            dateIso = tomorrowIso,
            reminderOffsetsCsv = "60,0"
        )
        val financial = FinancialObligationEntity(
            id = 15L,
            title = "فاتورة الكهرباء",
            totalAmount = 250.0,
            dueDateEpochMillis = tomorrowStart,
            reminderOffsetsCsv = "120,0",
            isEnabled = true,
            isSettled = false
        )

        val studyCode = ReminderReconciler.scheduleStudyItem(scheduler, study, zoneId.id, now)
        val taskCode = ReminderReconciler.scheduleTask(scheduler, task, zoneId.id, now)
        val noteCode = ReminderReconciler.scheduleNote(scheduler, note, now)
        val occasionCodes = ReminderReconciler.scheduleOccasion(scheduler, occasion, zoneId.id, now)
        val financialCodes = ReminderReconciler.scheduleFinancial(scheduler, financial, zoneId.id, now)

        assertNotNull(studyCode)
        assertNotNull(taskCode)
        assertNotNull(noteCode)
        assertTrue(occasionCodes.isNotEmpty())
        assertTrue(financialCodes.isNotEmpty())

        val allCodes = buildSet {
            add(studyCode!!)
            add(taskCode!!)
            add(noteCode!!)
            addAll(occasionCodes)
            addAll(financialCodes)
        }
        assertEquals(3 + occasionCodes.size + financialCodes.size, allCodes.size)
        assertNotEquals(studyCode, taskCode)
        assertNotEquals(taskCode, noteCode)

        ReminderReconciler.cancelStudyItem(scheduler, study.id)
        ReminderReconciler.cancelTask(scheduler, task.id)
        ReminderReconciler.cancelNote(scheduler, note.id)
        ReminderReconciler.cancelOccasion(scheduler, occasion.id)
        ReminderReconciler.cancelFinancial(scheduler, financial.id)

        allCodes.forEach { code ->
            assertNull("Expected alarm $code to be cancelled", pendingIntentFor(code))
        }
        assertTrue(scheduler.getRegisteredRequestCodes().isEmpty())
    }
}
