package com.example

import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CalendarEventEntity
import com.example.data.local.NotificationGroupEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.prayer.PrayerKey
import com.example.platform.BuiltInSounds
import com.example.platform.LocationAcquisitionResult
import com.example.platform.LocationFixPolicy
import com.example.platform.LocationProcessResult
import com.example.platform.LocationUpdateProcessor
import com.example.platform.MawaqeetMinimalWidget
import com.example.platform.MawaqeetPrayerWidget
import com.example.platform.MawaqeetScheduleWidget
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.NotificationChannels
import com.example.platform.ReminderReconciler
import com.example.platform.ReminderScheduler
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.ApprovedAccentColors
import com.example.ui.theme.ContrastUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RegressionRepairRobolectricTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun defaultPrayerConfigs(): List<PrayerConfigEntity> =
        PrayerKey.entries.map { PrayerConfigEntity(prayerKey = it.name, adhanEnabled = true) }

    // -------------------------------------------------------------------------
    // 1. All 3 Home-Screen Widgets x All 6 Arabic Fonts (18 combinations)
    // -------------------------------------------------------------------------

    @Test
    fun allWidgetsInflateAllSixFontsWithoutSetTextAppearanceReflection() {
        val ctx = context()
        val fontKeys = listOf("THMANYAH", "CAIRO", "TAJAWAL", "IBM_PLEX", "ALMARAI", "AMIRI")
        val styles = MawaqeetWidgetRenderer.Style.entries
        val configs = defaultPrayerConfigs()
        val settingsBase = AppSettingsEntity(
            locationSelected = true,
            cityNameAr = "الرياض",
            latitude = 24.7136,
            longitude = 46.6753,
            timeZoneId = "Asia/Riyadh"
        )
        val container = FrameLayout(ctx)
        val now = Instant.parse("2026-06-15T10:00:00Z").toEpochMilli()

        val seenLayouts = mutableSetOf<Int>()
        for (style in styles) {
            for (fontKey in fontKeys) {
                val layoutRes = MawaqeetWidgetRenderer.resolveLayoutRes(style, fontKey)
                assertTrue("Each (style=$style, font=$fontKey) must map to a unique layout XML", seenLayouts.add(layoutRes))

                val rv: RemoteViews = MawaqeetWidgetRenderer.buildRemoteViews(
                    context = ctx,
                    settings = settingsBase.copy(fontKey = fontKey, themeMode = "DARK", isDarkMode = true),
                    configs = configs,
                    style = style,
                    nowMillis = now
                )
                assertEquals(layoutRes, rv.layoutId)

                // Verify zero forbidden "setTextAppearance" reflection actions exist
                val actionsField = RemoteViews::class.java.getDeclaredField("mActions").apply { isAccessible = true }
                val actions = actionsField.get(rv) as? List<*> ?: emptyList<Any>()
                val hasSetTextAppearance = actions.any { act ->
                    act?.toString()?.contains("setTextAppearance") == true ||
                        runCatching {
                            val m = act!!.javaClass.getDeclaredField("methodName").apply { isAccessible = true }
                            m.get(act) == "setTextAppearance"
                        }.getOrDefault(false)
                }
                assertFalse("Widget $style/$fontKey must NOT use setTextAppearance reflection", hasSetTextAppearance)

                // Actually inflate & apply the RemoteViews onto a real FrameLayout (throws on bad resource/remotable op)
                val inflated = rv.apply(ctx, container)
                assertNotNull("Inflated view for $style/$fontKey should not be null", inflated)
            }
        }
        assertEquals("Expected 18 unique widget layouts (3 styles x 6 fonts)", 18, seenLayouts.size)
    }

    @Test
    fun widgetCustomBackgroundsAndAccentsMaintainReadableContrast() {
        val ctx = context()
        val configs = defaultPrayerConfigs()
        val container = FrameLayout(ctx)
        val bgs = AppBackgroundPresets.lightPresets + AppBackgroundPresets.darkPresets
        for (preset in bgs) {
            val rv = MawaqeetWidgetRenderer.buildRemoteViews(
                context = ctx,
                settings = AppSettingsEntity(
                    locationSelected = true,
                    latitude = 24.7136,
                    longitude = 46.6753,
                    timeZoneId = "Asia/Riyadh",
                    appBgMode = "SOLID",
                    appBgColorHex = preset.hex,
                    widgetAccentKey = ApprovedAccentColors.first().key
                ),
                configs = configs,
                style = MawaqeetWidgetRenderer.Style.CLASSIC
            )
            assertNotNull(rv.apply(ctx, container))

            val surface = preset.color
            val isDark = ContrastUtils.relativeLuminance(surface) < 0.35
            val text = ContrastUtils.onColor(
                surface,
                darkText = androidx.compose.ui.graphics.Color(0xFF2B130C),
                lightText = androidx.compose.ui.graphics.Color(0xFFF5EEE5)
            )
            assertTrue(
                "Primary text on widget bg ${preset.key} must have >=4.5:1 contrast",
                ContrastUtils.contrastRatio(text, surface) >= 4.5
            )
            val accent = ContrastUtils.ensureReadableText(
                ApprovedAccentColors.first().resolve(isDark),
                surface,
                isDark,
                4.5
            )
            assertTrue(
                "Accent text on widget bg ${preset.key} must have >=4.5:1 contrast",
                ContrastUtils.contrastRatio(accent, surface) >= 4.5
            )
        }
    }

    @Test
    fun widgetReceiversHandleActionUpdateWidgetAndIsolateBadInstance() {
        val ctx = context()
        val classic = MawaqeetPrayerWidget()
        val minimal = MawaqeetMinimalWidget()
        val schedule = MawaqeetScheduleWidget()
        val intent = Intent(MawaqeetWidgetRenderer.ACTION_UPDATE_WIDGET)

        // Receivers must handle custom refresh action cleanly without throwing
        classic.onReceive(ctx, intent)
        minimal.onReceive(ctx, intent)
        schedule.onReceive(ctx, intent)

        // Calling onUpdate with empty or dummy widget IDs must not crash
        val mgr = AppWidgetManager.getInstance(ctx)
        runBlocking {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                ctx,
                mgr,
                intArrayOf(9991, 9992),
                MawaqeetWidgetRenderer.Style.CLASSIC
            )
        }
    }

    // -------------------------------------------------------------------------
    // 2. Location Policy & GeoNames-Null Fallback
    // -------------------------------------------------------------------------

    private fun makeLocation(provider: String, lat: Double, lon: Double, accuracy: Float, timeMs: Long): Location =
        Location(provider).apply {
            latitude = lat
            longitude = lon
            this.accuracy = accuracy
            time = timeMs
        }

    @Test
    fun locationPolicyAcceptsTrustedNetworkFixWhenGpsUnavailable() {
        val now = 1_750_000_000_000L
        val netFix = makeLocation(LocationManager.NETWORK_PROVIDER, 24.7136, 46.6753, 85f, now - 5_000L)
        assertTrue(LocationFixPolicy.isTrustedForCitySelection(netFix, now))
        assertEquals(netFix, LocationFixPolicy.selectConsistentFix(listOf(netFix), now))
    }

    @Test
    fun locationPolicyRejectsStaleInaccurateAndConflictingFixes() {
        val now = 1_750_000_000_000L
        val stale = makeLocation(LocationManager.GPS_PROVIDER, 24.7136, 46.6753, 15f, now - 60L * 60L * 1000L)
        val inaccurate = makeLocation(LocationManager.NETWORK_PROVIDER, 24.7136, 46.6753, 15_000f, now)
        assertFalse(LocationFixPolicy.isTrustedForCitySelection(stale, now))
        assertFalse(LocationFixPolicy.isTrustedForCitySelection(inaccurate, now))

        val riyadh = makeLocation(LocationManager.GPS_PROVIDER, 24.7136, 46.6753, 20f, now)
        val cairo = makeLocation(LocationManager.NETWORK_PROVIDER, 30.0444, 31.2357, 25f, now)
        assertNull(
            "Conflicting GPS/network fixes far apart must be rejected",
            LocationFixPolicy.selectConsistentFix(listOf(riyadh, cairo), now)
        )
    }

    @Test
    fun locationProcessorAcceptsValidCoordinatesWhenGeoNamesEmptyAndRespectsPins() {
        val app = context() as MawaqeetApp
        runBlocking {
            val repo = app.container.repository
            repo.ensureInitialized()
            repo.updateSettings {
                it.copy(
                    gpsEnabled = true,
                    autoCityUpdateEnabled = false, // foreground refresh must work WITHOUT autoCityUpdateEnabled!
                    locationPinned = false,
                    manualTimeZoneEnabled = true,
                    timeZoneId = "Asia/Riyadh",
                    locationSelected = false
                )
            }
            val now = System.currentTimeMillis()
            // Remote ocean coordinate guaranteed to have no nearby GeoNames city match in test DB
            val oceanFix = makeLocation(LocationManager.NETWORK_PROVIDER, 0.01, -30.01, 40f, now)
            val result = LocationUpdateProcessor.process(app, oceanFix, foregroundRefresh = true)
            assertTrue(
                "Valid fix should update coordinates even without GeoNames city (got $result)",
                result is LocationProcessResult.UpdatedCoordinatesOnly || result is LocationProcessResult.UpdatedCity
            )
            val updated = repo.getSettingsOnce()
            assertEquals("Manual timezone must be preserved", "Asia/Riyadh", updated.timeZoneId)
            assertTrue(updated.locationSelected)
            if (result is LocationProcessResult.UpdatedCoordinatesOnly) {
                assertEquals(0L, updated.geoNameId)
                assertEquals("موقع محدد بالإحداثيات", updated.cityNameAr)
            }

            // Now pin location: updates must be ignored
            repo.updateSettings { it.copy(locationPinned = true) }
            val pinnedFix = makeLocation(LocationManager.GPS_PROVIDER, 21.4225, 39.8262, 10f, now)
            val pinnedRes = LocationUpdateProcessor.process(app, pinnedFix, foregroundRefresh = true)
            assertEquals(LocationProcessResult.IgnoredDisabledOrPinned, pinnedRes)
        }
    }

    @Test
    fun locationAcquisitionResultSealedHierarchyCarriesLocationOnlyOnSuccess() {
        val fix = makeLocation(LocationManager.GPS_PROVIDER, 24.7, 46.6, 12f, 1_000L)
        val ok: LocationAcquisitionResult = LocationAcquisitionResult.Success(fix)
        assertEquals(fix, ok.locationOrNull)
        assertNull(LocationAcquisitionResult.PermissionDenied.locationOrNull)
        assertNull(LocationAcquisitionResult.ServicesDisabled.locationOrNull)
        assertNull(LocationAcquisitionResult.Timeout.locationOrNull)
        assertNull(LocationAcquisitionResult.ConflictingProviders.locationOrNull)
        assertNull(LocationAcquisitionResult.Unavailable.locationOrNull)
    }

    // -------------------------------------------------------------------------
    // 3. Alarm Registry Pruning, Orphan Cancellation & Permission Checks
    // -------------------------------------------------------------------------

    @Test
    fun reminderSchedulerPrunesOrphanedAlarmsAndCancelsNotifications() {
        val ctx = context()
        val scheduler = ReminderScheduler(ctx)
        val alarmMgr = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarms = Shadows.shadowOf(alarmMgr)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(nm)

        val futureMs = System.currentTimeMillis() + 3_600_000L
        val keepCode = ReminderReconciler.eventRequestCode(101L)
        val dropCode = ReminderReconciler.eventRequestCode(202L)

        assertTrue(
            scheduler.scheduleSingleReminder(
                requestCode = keepCode,
                triggerMillis = futureMs,
                section = "APPOINTMENT",
                title = "Keep",
                subtitle = "Keep",
                alertMode = "NOTIFICATION",
                entityId = 101L
            )
        )
        assertTrue(
            scheduler.scheduleSingleReminder(
                requestCode = dropCode,
                triggerMillis = futureMs + 60_000L,
                section = "APPOINTMENT",
                title = "Drop",
                subtitle = "Drop",
                alertMode = "NOTIFICATION",
                entityId = 202L
            )
        )

        // Simulate a delivered notification for the dropped event
        val ch = scheduler.ensureSoundChannel("APPOINTMENT", BuiltInSounds.KEY_DEFAULT, null)
        nm.notify(dropCode, androidx.core.app.NotificationCompat.Builder(ctx, ch).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Old").build())
        assertEquals(2, shadowAlarms.scheduledAlarms.size)
        assertTrue(shadowNm.allNotifications.isNotEmpty())

        // Prune keeping only keepCode
        scheduler.pruneOrphanedAlarms(setOf(keepCode))

        val registered = scheduler.getRegisteredRequestCodes()
        assertTrue(keepCode in registered)
        assertFalse(dropCode in registered)
        assertEquals("Dropped alarm must be canceled from AlarmManager", 1, shadowAlarms.scheduledAlarms.size)
        assertTrue("Delivered notification for dropped event must be canceled", shadowNm.allNotifications.isEmpty())
    }

    @Test
    fun deliveredReminderIsNotPrunedAsOrphanOnColdStart() {
        val ctx = context()
        val scheduler = ReminderScheduler(ctx)
        val code = ReminderReconciler.noteRequestCode(432L)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = scheduler.ensureSoundChannel("NOTE", BuiltInSounds.KEY_DEFAULT, null)
        assertTrue(scheduler.scheduleSingleReminder(code, System.currentTimeMillis() + 60_000L, "NOTE", "Note", ""))
        scheduler.markDelivered(code)
        nm.notify(code, androidx.core.app.NotificationCompat.Builder(ctx, ch).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Note").build())
        scheduler.pruneOrphanedAlarms(emptySet())
        assertTrue(Shadows.shadowOf(nm).allNotifications.any { it.extras.getCharSequence(android.app.Notification.EXTRA_TITLE) == "Note" })
        nm.cancel(code)
    }

    @Test
    fun reminderSchedulerCreatesDistinctDynamicSoundChannelsAndSilentForActivity() {
        val ctx = context()
        val scheduler = ReminderScheduler(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val bellId = scheduler.ensureSoundChannel("APPOINTMENT", "SOFT_BELL", null, silentForActivity = false)
        val chimeId = scheduler.ensureSoundChannel("APPOINTMENT", "SOFT_CHIME", null, silentForActivity = false)
        val silentId = scheduler.ensureSoundChannel("APPOINTMENT", BuiltInSounds.KEY_SILENT, null, silentForActivity = false)
        val activitySilentId = scheduler.ensureSoundChannel("PRAYER", BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS, null, silentForActivity = true)

        assertNotEquals("Different sounds must use distinct channel IDs", bellId, chimeId)
        assertNotEquals(bellId, silentId)

        val silentCh = nm.getNotificationChannel(silentId)
        assertNotNull(silentCh)
        assertNull("SILENT channel must have null sound", silentCh.sound)

        val visualOnlyCh = nm.getNotificationChannel(activitySilentId)
        assertNotNull(visualOnlyCh)
        assertNull("AlertActivity-backed channel must be silent to avoid double playback", visualOnlyCh.sound)
        assertNotNull(scheduler.checkPermissions())
    }

    @Test
    fun builtInAdhanMohammedAlQassasRemainsIntact() {
        val ctx = context()
        val adhan = BuiltInSounds.findByKey(BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS)
        assertNotNull("Bundled Adhan Mohammed Al-Qassas must exist", adhan)
        assertEquals("أذان محمد القصاص", adhan!!.labelAr)
        assertEquals(R.raw.adhan_mohammed_alqassas, adhan.rawResId)
        val (uri, fellBack) = BuiltInSounds.resolveAudioUri(ctx, BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS, null, isAdhan = true)
        assertNotNull(uri)
        assertFalse("Bundled Adhan should resolve directly without fallback", fellBack)
    }

    // -------------------------------------------------------------------------
    // 4. Quiet Hours & Suppression Behavior
    // -------------------------------------------------------------------------

    @Test
    fun quietHoursChecksOvernightSameDayAndExemptGroups() {
        val zone = ZoneId.of("Asia/Riyadh")
        val lateNight = Instant.parse("2026-06-15T20:30:00Z") // 23:30 Asia/Riyadh
        val midDay = Instant.parse("2026-06-15T09:00:00Z") // 12:00 Asia/Riyadh

        assertTrue(com.example.platform.ReminderReceiver.isInQuietHours("22:00", "06:00", zone.id, lateNight))
        assertFalse(com.example.platform.ReminderReceiver.isInQuietHours("22:00", "06:00", zone.id, midDay))
        assertTrue(com.example.platform.ReminderReceiver.isInQuietHours("09:00", "17:00", zone.id, midDay))
        assertFalse(com.example.platform.ReminderReceiver.isInQuietHours("09:00", "17:00", zone.id, lateNight))

        val settings = AppSettingsEntity(
            globalNotifsEnabled = true,
            quietHoursEnabled = true,
            quietHoursStart = "22:00",
            quietHoursEnd = "06:00",
            quietHoursExemptCsv = "PRAYER,MEDICATION",
            timeZoneId = zone.id
        )
        assertTrue(com.example.platform.ReminderReceiver.shouldSuppressDisplay(settings, null, "APPOINTMENT", lateNight))
        assertFalse(com.example.platform.ReminderReceiver.shouldSuppressDisplay(settings, null, "PRAYER", lateNight))
        val disabledGroup = NotificationGroupEntity(groupKey = "APPOINTMENT", labelAr = "المواعيد", inheritGlobal = false, enabledOverride = false)
        assertTrue(com.example.platform.ReminderReceiver.shouldSuppressDisplay(settings, disabledGroup, "APPOINTMENT", midDay))
    }

    // -------------------------------------------------------------------------
    // 5. Dynamic Channel ID Purity Test
    // -------------------------------------------------------------------------

    @Test
    fun dynamicChannelIdsIsolateCustomUrisAndRespectSilentKey() {
        val id1 = NotificationChannels.buildDynamicChannelId("APPOINTMENT", "CUSTOM", "content://media/1", false)
        val id2 = NotificationChannels.buildDynamicChannelId("APPOINTMENT", "CUSTOM", "content://media/2", false)
        val silent = NotificationChannels.buildDynamicChannelId("APPOINTMENT", "CUSTOM", "content://media/1", true)
        assertNotEquals(id1, id2)
        assertTrue(silent.endsWith("_silent"))
    }

    // -------------------------------------------------------------------------
    // 6. Exception Overrides Are Single Non-Recurring Alerts
    // -------------------------------------------------------------------------

    @Test
    fun reminderReconcilerTreatsOverrideAsSingleAlertAndSkipsDeletedOccurrence() {
        val zone = ZoneId.of("Asia/Riyadh")
        val day1Start = Instant.parse("2026-06-15T06:00:00Z").toEpochMilli() // 09:00 Riyadh
        val day2OverrideStart = Instant.parse("2026-06-16T08:00:00Z").toEpochMilli() // 11:00 Riyadh

        val master = CalendarEventEntity(
            id = 1L,
            title = "Daily Standup",
            startEpochMillis = day1Start,
            endEpochMillis = day1Start + 3_600_000L,
            recurrenceType = "DAILY",
            recurrenceSeriesId = "series_1",
            recurrenceStartDateIso = "2026-06-15",
            reminderEnabled = true,
            reminderMinutesBefore = 0,
            alertSoundKey = "SOFT_BELL"
        )
        val overrideDay2 = master.copy(
            id = 2L,
            title = "Moved Standup",
            startEpochMillis = day2OverrideStart,
            endEpochMillis = day2OverrideStart + 3_600_000L,
            isExceptionOverride = true,
            exceptionOriginalDateIso = "2026-06-16",
            alertSoundKey = "SOFT_CHIME"
        )
        val tombstoneDay3 = master.copy(
            id = 3L,
            isDeletedOccurrence = true,
            exceptionOriginalDateIso = "2026-06-17"
        )
        val all = listOf(master, overrideDay2, tombstoneDay3)

        // After Day 1 fires, master MUST skip both Day 2 (override exists!) and Day 3 (deleted tombstone!) -> Day 4 (2026-06-18)
        val nextMaster = ReminderReconciler.computeNextEventOccurrence(
            event = master,
            allEvents = all,
            nowMillis = day1Start + 1_000L,
            timeZoneId = zone.id
        )
        assertNotNull(nextMaster)
        assertEquals("2026-06-18", nextMaster!!.first)

        // Override fires once on Day 2 at its own time (11:00 Riyadh), and returns null after passing
        val overrideBefore = ReminderReconciler.computeNextEventOccurrence(
            event = overrideDay2,
            allEvents = all,
            nowMillis = day1Start + 1_000L,
            timeZoneId = zone.id
        )
        assertNotNull(overrideBefore)
        assertEquals(day2OverrideStart, overrideBefore!!.second)
        val overrideAfter = ReminderReconciler.computeNextEventOccurrence(
            event = overrideDay2,
            allEvents = all,
            nowMillis = day2OverrideStart + 1_000L,
            timeZoneId = zone.id
        )
        assertNull("Override must NOT repeat after its single time passes", overrideAfter)
    }
}
