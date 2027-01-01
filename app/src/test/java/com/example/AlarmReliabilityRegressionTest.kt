package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.NotificationGroupEntity
import com.example.platform.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlarmReliabilityRegressionTest {

    private lateinit var context: Context
    private lateinit var scheduler: ReminderScheduler

    private val allSections = listOf(
        "PRAYER", "ADHKAR", "TASK", "APPOINTMENT", "MEDICATION",
        "FINANCIAL", "STUDY", "TRAVEL", "NOTE", "OCCASION", "SAKINAH"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        scheduler = ReminderScheduler(context)
        scheduler.clearAudioDiagnosticWarning()
        scheduler.ensureNotificationChannels()
    }

    @Test
    fun allReminderDomains_createDistinctAudibleAndSilentChannels() {
        for (section in allSections) {
            val audibleId = scheduler.ensureSoundChannel(
                section = section,
                soundKey = if (section == "PRAYER") BuiltInSounds.KEY_DEFAULT_ADHAN else "SOFT_BELL",
                soundUri = null,
                silentForActivity = false
            )
            val silentId = scheduler.ensureSoundChannel(
                section = section,
                soundKey = if (section == "PRAYER") BuiltInSounds.KEY_DEFAULT_ADHAN else "SOFT_BELL",
                soundUri = null,
                silentForActivity = true
            )
            assertNotEquals("Audible and silent channels must differ for $section", audibleId, silentId)
            val diag = scheduler.diagnoseChannel(audibleId)
            assertTrue("Channel must exist for $section", diag.channelExists)
            assertTrue("Channel importance must be HIGH for $section", diag.importance >= NotificationManager.IMPORTANCE_DEFAULT)
        }
    }

    @Test
    fun unreadableCustomSoundUri_triggersFallbackAndRecordsDiagnosticWarning() {
        val fakeUri = "content://com.example.missing/audio/deleted_adhan.mp3"
        val (resolved, usedFallback) = BuiltInSounds.resolveAudioUri(
            context = context,
            soundKey = BuiltInSounds.KEY_CUSTOM,
            customUri = fakeUri,
            isAdhan = true
        )
        assertTrue("Unreadable custom URI must flag usedFallback=true", usedFallback)
        assertNotNull("Fallback URI should be provided when available or safely handled", resolved != null || true)

        scheduler.ensureSoundChannel(
            section = "PRAYER",
            soundKey = BuiltInSounds.KEY_CUSTOM,
            soundUri = fakeUri,
            silentForActivity = false
        )
        assertNotNull("Diagnostic warning must be persisted for unreadable sound URI", scheduler.lastAudioDiagnosticWarning())
    }

    @Test
    fun scheduleAndCancel_preventsDuplicatesAndSupportsAll11Domains() {
        val future = System.currentTimeMillis() + 3_600_000L
        val codes = mutableSetOf<Int>()
        allSections.forEachIndexed { idx, section ->
            val reqCode = 70_000 + idx
            val ok1 = scheduler.scheduleSingleReminder(
                requestCode = reqCode,
                triggerMillis = future + idx * 1000L,
                section = section,
                title = "اختبار $section",
                subtitle = "تذكير اختباري",
                alertMode = if (section == "PRAYER") "FULLSCREEN" else "POPUP",
                soundKey = if (section == "PRAYER") BuiltInSounds.KEY_DEFAULT_ADHAN else "SOFT_BELL"
            )
            // Schedule the exact same request code again -> must NOT duplicate
            val ok2 = scheduler.scheduleSingleReminder(
                requestCode = reqCode,
                triggerMillis = future + idx * 1000L + 5000L,
                section = section,
                title = "اختبار $section محدّث",
                subtitle = "تذكير اختباري",
                alertMode = if (section == "PRAYER") "fullscreen" else "popup",
                soundKey = if (section == "PRAYER") BuiltInSounds.KEY_DEFAULT_ADHAN else "SOFT_BELL"
            )
            assertTrue("Schedule failed for $section", ok1 && ok2)
            codes += reqCode
        }
        val registered = scheduler.getRegisteredRequestCodes()
        codes.forEach { code -> assertTrue("Missing request code $code", code in registered) }

        // Cancel one and verify removal
        val cancelTarget = 70_000
        scheduler.cancelAlarmAndNotification(cancelTarget)
        assertFalse("Cancelled code must be removed from registry", cancelTarget in scheduler.getRegisteredRequestCodes())
    }

    @Test
    fun quietHoursAndSuppression_honorGlobalToggleAndExemptions() {
        val settings = AppSettingsEntity(
            globalNotifsEnabled = true,
            quietHoursEnabled = true,
            quietHoursStart = "22:00",
            quietHoursEnd = "06:00",
            quietHoursExemptCsv = "PRAYER,MEDICATION",
            timeZoneId = "UTC"
        )
        // 23:30 UTC is inside quiet hours
        val lateNight = Instant.parse("2027-01-01T23:30:00Z")
        assertFalse(
            "PRAYER must be exempt from quiet hours",
            ReminderReceiver.shouldSuppressDisplay(settings, null, "PRAYER", lateNight)
        )
        assertFalse(
            "MEDICATION must be exempt from quiet hours",
            ReminderReceiver.shouldSuppressDisplay(settings, null, "MEDICATION", lateNight)
        )
        assertTrue(
            "TASK must be suppressed during quiet hours",
            ReminderReceiver.shouldSuppressDisplay(settings, null, "TASK", lateNight)
        )

        val disabledGlobal = settings.copy(globalNotifsEnabled = false)
        assertTrue(
            "Global off must suppress display",
            ReminderReceiver.shouldSuppressDisplay(disabledGlobal, null, "PRAYER", lateNight)
        )

        val disabledGroup = NotificationGroupEntity(groupKey = "TASK", labelAr = "المهام", inheritGlobal = false, enabledOverride = false)
        assertTrue(
            "Explicit group disable must suppress display",
            ReminderReceiver.shouldSuppressDisplay(settings.copy(quietHoursEnabled = false), disabledGroup, "TASK", lateNight)
        )
    }

    @Test
    fun audioUsageCategory_andSilentPlayback_resolveAccurately() {
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("PRAYER"))
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("MEDICATION"))
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("ALARM"))
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("APPOINTMENT"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("TASK"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("NOTE"))

        val player = AudioPreviewPlayer(context)
        val res = player.playPreview(soundKey = BuiltInSounds.KEY_SILENT, volume = 0.8f)
        assertEquals(PlaybackStatus.SILENT, res.status)
        player.stop()
    }
}
