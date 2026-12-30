package com.example

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.NoteEntity
import com.example.data.local.PrayerConfigEntity
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.TasbeehEntity
import com.example.data.local.TaskEntity
import com.example.platform.FloatingDhikrService
import com.example.platform.MawaqeetNotesWidget
import com.example.platform.MawaqeetTasbihWidget
import com.example.platform.MawaqeetTasksWidget
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.NotificationChannels
import com.example.platform.NotificationIconHelper
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.ReminderReceiver
import com.example.platform.ReminderScheduler
import com.example.platform.SakinahDeviceAdminReceiver
import com.example.platform.SakinahSessionAuthority
import com.example.platform.SystemIntentGuard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Targeted Robolectric regression tests for the 5 critical fixes:
 * 1. Device Admin activation intent flags & App Lock return guard
 * 2. All application notifications (channels, IDs, snooze preservation, Sakinah expiry, defaults)
 * 3. All 6 home-screen widgets (inflation on API 26, interactivity, multi-instance & debounce)
 * 4. Official rounded notification icon helper (geometry, alpha mask, color preservation)
 * 5. Android 8.0 (API 26) compatibility checks
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CriticalFixesRegressionTest {

    private lateinit var context: Context
    private lateinit var db: MawaqeetDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SystemIntentGuard.clear()
        NotificationIconHelper.clearCache()
        MawaqeetTasbihWidget.resetDebounceForTests()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        SystemIntentGuard.clear()
        NotificationIconHelper.clearCache()
        db.close()
    }

    @Test
    fun `device admin activation omits NEW_TASK for Activity and forActivityResult`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

        val activityIntent = SakinahDeviceAdminReceiver.buildActivationIntent(activity, forActivityResult = false)
        assertEquals(0, activityIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

        val resultIntentFromApp = SakinahDeviceAdminReceiver.buildActivationIntent(context, forActivityResult = true)
        assertEquals(0, resultIntentFromApp.flags and Intent.FLAG_ACTIVITY_NEW_TASK)

        val nonActivityFallback = SakinahDeviceAdminReceiver.buildActivationIntent(context, forActivityResult = false)
        assertNotEquals(0, nonActivityFallback.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun `system intent guard suppresses relock exactly once`() {
        assertFalse(SystemIntentGuard.consumeIfSuppressed(nowMillis = 1_000L))
        SystemIntentGuard.suppressNextRelock(nowMillis = 1_000L, windowMs = 60_000L)
        assertTrue(SystemIntentGuard.isSuppressed(nowMillis = 2_000L))
        assertTrue(SystemIntentGuard.consumeIfSuppressed(nowMillis = 2_000L))
        assertFalse(SystemIntentGuard.consumeIfSuppressed(nowMillis = 2_500L))
    }

    @Test
    fun `notification channels IDs and default icons are properly separated`() {
        assertEquals(NotificationChannels.ADHKAR, NotificationChannels.baseChannelForSection("ADHKAR"))
        assertNotEquals(NotificationChannels.ADHKAR, NotificationChannels.ADHKAR_SERVICE)
        assertNotEquals(FloatingDhikrService.NOTIFICATION_ID, PrayerCountdownNotifier.NOTIFICATION_ID)

        val scheduler = ReminderScheduler(context)
        scheduler.ensureNotificationChannels()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)
        val channelIds = shadowNm.notificationChannels.mapNotNull { it.id }.toSet()
        assertTrue(NotificationChannels.ADHKAR in channelIds)
        assertTrue(NotificationChannels.ADHKAR_SERVICE in channelIds)
        assertTrue(NotificationChannels.NOTES in channelIds)
        assertTrue(NotificationChannels.TASKS in channelIds)
        assertTrue(NotificationChannels.SAKINAH in channelIds)

        val sections = listOf(
            "PRAYER", "ADHKAR", "SAKINAH", "APPOINTMENT", "OCCASION",
            "MEDICATION", "FINANCIAL", "STUDY", "TRAVEL", "TASK", "NOTE"
        )
        sections.forEach { section ->
            val iconRes = ReminderReceiver.smallIconForSection(section)
            assertNotEquals("Section $section must use vector smallIcon, not launcher mipmap", R.mipmap.ic_launcher, iconRes)
        }
    }

    @Test
    fun `past reminders are rejected and future reminders are actually registered`() {
        val scheduler = ReminderScheduler(context)
        val code = 70_000_123
        scheduler.cancelAlarmAndNotification(code)
        val now = System.currentTimeMillis()
        assertFalse(scheduler.scheduleSingleReminder(
            requestCode = code, triggerMillis = now - 60_000L,
            section = "TASK", title = "مهمة", subtitle = "اختبار"
        ))
        assertFalse(code in scheduler.getRegisteredRequestCodes())
        assertTrue(scheduler.scheduleSingleReminder(
            requestCode = code, triggerMillis = now + 300_000L,
            section = "TASK", title = "مهمة", subtitle = "اختبار"
        ))
        assertTrue(code in scheduler.getRegisteredRequestCodes())
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val pending = android.app.PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, ReminderReceiver::class.java).apply {
                action = ReminderScheduler.ACTION_TRIGGER_ALARM
                data = android.net.Uri.parse("mawaqeet://alarm/$code")
            },
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_NO_CREATE
        )
        assertNotNull(pending)
        assertTrue(Shadows.shadowOf(alarm).scheduledAlarms.isNotEmpty())
        scheduler.cancelAlarmAndNotification(code)
        assertFalse(code in scheduler.getRegisteredRequestCodes())
    }

    @Test
    fun `pruneOrphanedAlarms preserves active snooze request codes`() {
        val scheduler = ReminderScheduler(context)
        val triggerAt = System.currentTimeMillis() + 3_600_000L
        val normalCode = 10_000_042
        val snoozeCode = ReminderScheduler.SNOOZE_REQ_BASE + 42

        assertTrue(
            scheduler.scheduleSingleReminder(
                requestCode = normalCode,
                triggerMillis = triggerAt,
                section = "TASK",
                title = "مهمة",
                subtitle = "اختبار"
            )
        )
        assertTrue(
            scheduler.scheduleSingleReminder(
                requestCode = snoozeCode,
                triggerMillis = triggerAt,
                section = "TASK",
                title = "مهمة مؤجلة",
                subtitle = "غفوة"
            )
        )

        scheduler.pruneOrphanedAlarms(emptySet())
        val remaining = scheduler.getRegisteredRequestCodes()
        assertFalse(normalCode in remaining)
        assertTrue(snoozeCode in remaining)
    }

    @Test
    fun `sakinah expired session posts completion notification on API 26`() = runBlocking {
        db.settingsDao().upsertSettings(AppSettingsEntity(globalNotifsEnabled = true, quietHoursEnabled = false))
        val start = 1_700_000_000_000L
        val end = start + 60_000L
        db.sakinahDao().upsertSession(
            SakinahActiveSessionEntity(
                title = "جلسة قراءة",
                mode = "NORMAL",
                startEpochMillis = start,
                endEpochMillis = end,
                scheduledDurationMs = 60_000L,
                isActive = true
            )
        )

        val state = SakinahSessionAuthority.reconcileWithDatabase(
            context = context,
            db = db,
            reason = "TEST_EXPIRE",
            isAfterReboot = false,
            nowWallMs = end + 10_000L,
            nowElapsedMs = 100_000L,
            currentBootCount = 1
        )
        assertFalse(state.hasActiveSession)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = Shadows.shadowOf(nm).allNotifications
        assertTrue("Expected Sakinah completion notification to be posted", posted.isNotEmpty())
        assertEquals(NotificationChannels.SAKINAH, posted.first().channelId)
    }

    @Test
    @Config(sdk = [36])
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun `rounded notification icon preserves dimensions colors and transparent corners`() {
        val brandColor = Color.rgb(0xC6, 0x91, 0x36)
        val source = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply {
            eraseColor(brandColor)
        }
        val rounded = NotificationIconHelper.createRoundedSquareBitmap(
            source = source,
            targetSizePx = 96,
            cornerRadiusRatio = 0.24f
        )

        assertEquals(96, rounded.width)
        assertEquals(96, rounded.height)
        assertEquals(0, Color.alpha(rounded.getPixel(0, 0)))
        assertEquals(0, Color.alpha(rounded.getPixel(95, 0)))
        assertEquals(0, Color.alpha(rounded.getPixel(0, 95)))
        assertEquals(0, Color.alpha(rounded.getPixel(95, 95)))

        val center = rounded.getPixel(48, 48)
        assertEquals(255, Color.alpha(center))
        assertEquals(Color.red(brandColor), Color.red(center))
        assertEquals(Color.green(brandColor), Color.green(center))
        assertEquals(Color.blue(brandColor), Color.blue(center))

        assertNotNull(NotificationIconHelper.roundedLargeIcon(context))
        assertNotNull(NotificationIconHelper.roundedExpandedLogo(context))
    }

    @Test
    fun `all six widgets inflate cleanly on API 26 with expected content`() {
        val settings = AppSettingsEntity(cityNameAr = "مكة المكرمة", locationSelected = true)
        val configs = listOf("FAJR", "SUNRISE", "DHUHR", "ASR", "MAGHRIB", "ISHA").map {
            PrayerConfigEntity(prayerKey = it)
        }
        val parent = FrameLayout(context)

        MawaqeetWidgetRenderer.Style.values().forEach { style ->
            val rv = MawaqeetWidgetRenderer.buildRemoteViews(context, settings, configs, style)
            val inflated = rv.apply(context, parent)
            assertNotNull("Prayer widget style=$style must inflate", inflated)
        }

        val todayIso = com.example.data.local.MawaqeetRepository.todayIso(settings.timeZoneId)
        val tasksRv = MawaqeetTasksWidget.buildRemoteViews(
            context,
            settings,
            listOf(TaskEntity(id = 11L, title = "مراجعة الدرس", dueDateIso = todayIso, isCompleted = false)),
            todayIso
        )
        val tasksView = tasksRv.apply(context, parent)
        assertEquals("1/1", tasksView.findViewById<TextView>(R.id.widget_tasks_count).text.toString())

        val lockedNote = NoteEntity(
            id = 7L,
            title = "سري",
            content = "محتوى خاص لا يظهر",
            isLocked = true,
            lockVisibilityMode = "HIDDEN"
        )
        val notesRvA = MawaqeetNotesWidget.buildRemoteViews(context, 101, settings, lockedNote)
        val notesRvB = MawaqeetNotesWidget.buildRemoteViews(context, 202, settings, null)
        val notesViewA = notesRvA.apply(context, parent)
        val notesViewB = notesRvB.apply(context, parent)
        assertFalse(notesViewA.findViewById<TextView>(R.id.widget_note_body).text.toString().contains("محتوى خاص"))
        assertEquals("تثبيت ملاحظة", notesViewB.findViewById<TextView>(R.id.widget_note_title).text.toString())

        val tasbihRv = MawaqeetTasbihWidget.buildRemoteViews(
            context,
            settings,
            TasbeehEntity(id = 5L, name = "التسبيح", dhikrText = "سبحان الله", currentCount = 12, targetCount = 33)
        )
        val tasbihView = tasbihRv.apply(context, parent)
        assertEquals("12", tasbihView.findViewById<TextView>(R.id.widget_tasbih_count).text.toString())
    }

    @Test
    fun `tasbih widget debounce blocks duplicate rapid increments and tolerates clock reset`() = runBlocking {
        val singletonDb = MawaqeetDatabase.getInstance(context)
        val id = singletonDb.tasbeehDao().upsert(
            TasbeehEntity(name = "ذكر", dhikrText = "الحمد لله", currentCount = 0, targetCount = 33)
        )
        MawaqeetTasbihWidget.resetDebounceForTests()

        assertTrue(MawaqeetTasbihWidget.incrementAndRefresh(context, id, nowElapsedMs = 5_000L))
        // Rapid duplicate inside 220ms must be rejected
        assertFalse(MawaqeetTasbihWidget.incrementAndRefresh(context, id, nowElapsedMs = 5_100L))
        // Monotonic wrap/reset (now < prev) must NOT permanently deadlock
        assertTrue(MawaqeetTasbihWidget.incrementAndRefresh(context, id, nowElapsedMs = 1_000L))

        val updated = singletonDb.tasbeehDao().observeAll().first().first { it.id == id }
        assertEquals(2, updated.currentCount)
        singletonDb.tasbeehDao().delete(updated)
    }
    @Test
    fun `prayer countdown collapsed small icon resource is transparent while expanded logo remains available`() {
        val icon = context.getDrawable(R.drawable.ic_notif_transparent)
        assertNotNull("Android notification must retain a valid small-icon resource", icon)
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        icon!!.setBounds(0, 0, 24, 24)
        icon.draw(canvas)
        assertEquals("Collapsed prayer icon must not render the old crescent artwork", 0, Color.alpha(bitmap.getPixel(12, 12)))
        assertNotNull("Expanded prayer logo must retain its rounded bitmap", NotificationIconHelper.roundedExpandedLogo(context))
    }

}
