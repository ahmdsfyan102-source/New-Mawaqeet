package com.example

import android.content.Context
import android.hardware.SensorManager
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.platform.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionsAndEnhancementsTest {

    // ------------------------------------------------------------------
    // 1. Room Migration v10 -> v11
    // ------------------------------------------------------------------
    @Test
    fun `MIGRATION_10_11 preserves user data and custom adhan while normalizing generic labels and shake floor`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_migration_10_11.db")
        if (dbFile.exists()) dbFile.delete()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE app_settings (id INTEGER NOT NULL PRIMARY KEY, cityNameAr TEXT NOT NULL, shakeMinCount INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE prayer_configs (prayerKey TEXT NOT NULL PRIMARY KEY, adhanSoundKey TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE prayer_notifications (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, prayerKey TEXT NOT NULL, triggerType TEXT NOT NULL, label TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE calendar_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL)")

                        db.execSQL("INSERT INTO app_settings (id, cityNameAr, shakeMinCount) VALUES (1, 'المدينة المنورة', 4)")
                        db.execSQL("INSERT INTO prayer_configs (prayerKey, adhanSoundKey) VALUES ('FAJR', 'CUSTOM')")
                        db.execSQL("INSERT INTO prayer_configs (prayerKey, adhanSoundKey) VALUES ('DHUHR', 'SOFT_ADHAN')")
                        db.execSQL("INSERT INTO prayer_notifications (prayerKey, triggerType, label) VALUES ('FAJR', 'AT_TIME', 'الأذان')")
                        db.execSQL("INSERT INTO prayer_notifications (prayerKey, triggerType, label) VALUES ('DHUHR', 'AT_TIME', '   ')")
                        db.execSQL("INSERT INTO prayer_notifications (prayerKey, triggerType, label) VALUES ('ASR', 'AT_TIME', 'الأذان')")
                        db.execSQL("INSERT INTO prayer_notifications (prayerKey, triggerType, label) VALUES ('MAGHRIB', 'AT_TIME', 'الأذان')")
                        db.execSQL("INSERT INTO prayer_notifications (prayerKey, triggerType, label) VALUES ('ISHA', 'AT_TIME', 'عنوان مخصّص')")
                        db.execSQL("INSERT INTO calendar_events (title) VALUES ('موعد مهم')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }).build()
        )
        val rawDb = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_10_11.migrate(rawDb)

        rawDb.query("SELECT cityNameAr, shakeMinCount, alarmShakeCountRequired, alarmShakeOnlyGlobal FROM app_settings WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("المدينة المنورة", c.getString(0))
            assertEquals(10, c.getInt(1)) // floored < 10 to 10
            assertEquals(10, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }

        // Intentional custom Adhan selections are NEVER overwritten
        rawDb.query("SELECT prayerKey, adhanSoundKey, shakeOnlyMode FROM prayer_configs ORDER BY prayerKey").use { c ->
            val map = mutableMapOf<String, Pair<String, String>>()
            while (c.moveToNext()) map[c.getString(0)] = c.getString(1) to c.getString(2)
            assertEquals("CUSTOM" to "INHERIT", map["FAJR"])
            assertEquals("SOFT_ADHAN" to "INHERIT", map["DHUHR"])
        }

        // Generic 'الأذان' & blank AT_TIME labels updated; user custom label preserved
        rawDb.query("SELECT prayerKey, label, shakeOnlyMode FROM prayer_notifications ORDER BY id").use { c ->
            val map = mutableMapOf<String, Pair<String, String>>()
            while (c.moveToNext()) map[c.getString(0)] = c.getString(1) to c.getString(2)
            assertEquals("حان وقت صلاة الفجر" to "INHERIT", map["FAJR"])
            assertEquals("حان وقت صلاة الظهر" to "INHERIT", map["DHUHR"])
            assertEquals("حان وقت صلاة العصر" to "INHERIT", map["ASR"])
            assertEquals("حان وقت صلاة المغرب" to "INHERIT", map["MAGHRIB"])
            assertEquals("عنوان مخصّص" to "INHERIT", map["ISHA"])
        }

        rawDb.query("SELECT title, shakeOnlyMode FROM calendar_events LIMIT 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("موعد مهم", c.getString(0))
            assertEquals("INHERIT", c.getString(1))
        }

        // widget_note_pins table created cleanly
        rawDb.execSQL("INSERT INTO widget_note_pins (appWidgetId, noteId, updatedAtMillis) VALUES (42, 7, 123456)")
        rawDb.query("SELECT noteId FROM widget_note_pins WHERE appWidgetId = 42").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(7L, c.getLong(0))
        }

        rawDb.close()
        helper.close()
        dbFile.delete()
    }

    // ------------------------------------------------------------------
    // 2. Centralized Permissions & API-Level Awareness
    // ------------------------------------------------------------------
    @Test
    fun `permission catalog has 3 sections complete A-F text and accurate API unavailability`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sections = PermissionCatalog.allSpecs.map { it.section }.toSet()
        assertEquals(PermissionSection.entries.toSet(), sections)

        PermissionCatalog.allSpecs.forEach { spec ->
            assertTrue(spec.nameAr.isNotBlank())
            assertTrue(spec.whyNeededAr.isNotBlank())
            assertTrue(spec.howUsedAr.isNotBlank())
            assertTrue(spec.userBenefitAr.isNotBlank())
            assertTrue(spec.denialImpactAr.isNotBlank())
            assertTrue(spec.instructionsAr.isNotEmpty())
            assertTrue(spec.dependentFeaturesAr.isNotEmpty())
        }

        // API 30: POST_NOTIFICATIONS (min 33) and EXACT_ALARM (min 31) report UNAVAILABLE
        val notifApi30 = PermissionManager.check(context, PermissionId.POST_NOTIFICATIONS, apiLevel = 30)
        assertEquals(PermissionState.UNAVAILABLE, notifApi30.state)
        val exactApi30 = PermissionManager.check(context, PermissionId.EXACT_ALARM, apiLevel = 30)
        assertEquals(PermissionState.UNAVAILABLE, exactApi30.state)

        // Sakinah session prep NEVER pulls in Location
        val sessionCheck = PermissionManager.checkForSakinahSession(
            context = context,
            restrictionScope = SakinahUsageMonitor.SCOPE_SELECTED_APPS,
            enableAppBlocking = true,
            enableWebsiteBlocking = false,
            apiLevel = Build.VERSION.SDK_INT
        )
        val allSessionIds = (sessionCheck.requiredEntries + sessionCheck.optionalEntries).map { it.spec.id }
        assertFalse(PermissionId.LOCATION in allSessionIds)
        assertTrue(PermissionId.USAGE_ACCESS in allSessionIds)
    }

    @Test
    fun `revocation detection spots permissions transitioned from granted to denied`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("mawaqeet_permission_state", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("was_granted_${PermissionId.OVERLAY.name}", true).commit()

        val revocations = PermissionManager.detectAndRecordRevocations(context, apiLevel = 36)
        assertTrue(revocations.any { it.id == PermissionId.OVERLAY })
    }

    // ------------------------------------------------------------------
    // 3. Shake Count Validation, Idle Reset, and Inheritance Policy
    // ------------------------------------------------------------------
    @Test
    fun `shake policy enforces minimum 10 with no upper limit and validates manual entry`() {
        assertEquals(10, ShakePolicy.DEFAULT_REQUIRED_SHAKES)
        assertEquals(10, ShakePolicy.normalizeRequiredShakes(-5))
        assertEquals(10, ShakePolicy.normalizeRequiredShakes(0))
        assertEquals(10, ShakePolicy.normalizeRequiredShakes(9))
        assertEquals(10, ShakePolicy.normalizeRequiredShakes(10))
        assertEquals(25, ShakePolicy.normalizeRequiredShakes(25))
        assertEquals(250, ShakePolicy.normalizeRequiredShakes(250))

        assertTrue(ShakePolicy.parseAndValidateShakeCount("9").isFailure)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("0").isFailure)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("").isFailure)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("abc").isFailure)
        assertEquals(10, ShakePolicy.parseAndValidateShakeCount("10").getOrNull())
        assertEquals(120, ShakePolicy.parseAndValidateShakeCount("120").getOrNull())
    }

    @Test
    fun `shake threshold filter supports 15 consecutive shakes with idle reset instead of short sliding drop`() {
        val filter = ShakeThresholdFilter(requiredShakes = 15, minPeakIntervalMs = 220L, idleTimeoutMs = 3_500L)
        val strongAccel = 3.0f * SensorManager.GRAVITY_EARTH
        var t = 1_000L
        for (i in 1..14) {
            assertFalse("Should not trigger on shake $i", filter.onAcceleration(strongAccel, 0f, 0f, t))
            assertEquals(i, filter.currentShakeCount(t))
            t += 400L // total elapsed > 5.6s (would have failed old 2.6s window!)
        }
        assertTrue("Should trigger on 15th shake", filter.onAcceleration(strongAccel, 0f, 0f, t))
        assertEquals(0, filter.currentShakeCount(t)) // auto-reset on confirm

        // Verify idle timeout reset
        assertFalse(filter.onAcceleration(strongAccel, 0f, 0f, t + 500L))
        assertEquals(1, filter.currentShakeCount(t + 500L))
        assertEquals(0, filter.currentShakeCount(t + 5_000L))
    }

    @Test
    fun `shake-only inheritance resolves global, prayer, and item overrides accurately`() {
        assertFalse(ShakePolicy.resolveShakeOnly(globalEnabled = false, "INHERIT", "INHERIT"))
        assertTrue(ShakePolicy.resolveShakeOnly(globalEnabled = true, "INHERIT", "INHERIT"))
        assertTrue(ShakePolicy.resolveShakeOnly(globalEnabled = false, "ON", "INHERIT"))
        assertFalse(ShakePolicy.resolveShakeOnly(globalEnabled = true, "OFF", "INHERIT"))
        assertFalse(ShakePolicy.resolveShakeOnly(globalEnabled = true, "ON", "OFF"))
        assertTrue(ShakePolicy.resolveShakeOnly(globalEnabled = false, "OFF", "ON"))
    }

    // ------------------------------------------------------------------
    // 4. Mohammed Al-Qassas Adhan Default, Prayer Titles & Channel Bump
    // ------------------------------------------------------------------
    @Test
    fun `fresh install seeds Mohammed Al-Qassas adhan and exact Arabic prayer titles with v2 channel`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = MawaqeetRepository(db)
            repo.ensureInitialized()

            assertEquals("ch_prayer_v2", NotificationChannels.PRAYER)
            assertEquals("ADHAN_MOHAMMED_ALQASSAS", PrayerConfigEntity(prayerKey = "FAJR").adhanSoundKey)
            assertEquals("ADHAN_MOHAMMED_ALQASSAS", PrayerNotificationEntity(prayerKey = "FAJR").soundKey)
            assertTrue(context.resources.openRawResource(R.raw.adhan_mohammed_alqassas).use { it.readBytes().isNotEmpty() })

            val configs = db.settingsDao().getAllPrayerConfigsOnce().associateBy { it.prayerKey }
            assertEquals("DEFAULT", configs["SUNRISE"]?.adhanSoundKey)
            listOf("FAJR", "DHUHR", "ASR", "MAGHRIB", "ISHA").forEach { key ->
                assertEquals("ADHAN_MOHAMMED_ALQASSAS", configs[key]?.adhanSoundKey)
            }

            val notifs = db.settingsDao().getAllPrayerNotificationsOnce().associateBy { it.prayerKey }
            assertEquals("حان وقت صلاة الفجر", notifs["FAJR"]?.label)
            assertEquals("حان وقت صلاة الظهر", notifs["DHUHR"]?.label)
            assertEquals("حان وقت صلاة العصر", notifs["ASR"]?.label)
            assertEquals("حان وقت صلاة المغرب", notifs["MAGHRIB"]?.label)
            assertEquals("حان وقت صلاة العشاء", notifs["ISHA"]?.label)
            assertEquals("وقت الشروق", notifs["SUNRISE"]?.label)
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------------
    // 5. Interactive Home-Screen Widgets (Tasks, Privacy-Safe Notes, Tasbih)
    // ------------------------------------------------------------------
    @Test
    fun `tasks widget keeps completed tasks visible and struck through until the day ends`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = AppSettingsEntity()

        // Apply each RemoteViews instance to a fresh parent. Reusing the same parent
        // makes this Robolectric test inspect the previously inflated view instead
        // of the newly rendered widget state.
        val emptyView = MawaqeetTasksWidget.buildRemoteViews(
            context, settings, emptyList()
        ).apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, emptyView.findViewById<TextView>(R.id.widget_tasks_empty).visibility)

        val todayIso = MawaqeetRepository.todayIso(settings.timeZoneId)
        val tasks = listOf(
            TaskEntity(id = 1, title = "مهمة معلقة", dueDateIso = todayIso, isCompleted = false),
            TaskEntity(id = 2, title = "مهمة مكتملة", dueDateIso = todayIso, isCompleted = true)
        )
        val filledView = MawaqeetTasksWidget.buildRemoteViews(
            context, settings, tasks
        ).apply(context, FrameLayout(context))

        assertEquals(View.GONE, filledView.findViewById<TextView>(R.id.widget_tasks_empty).visibility)
        assertEquals("1/2", filledView.findViewById<TextView>(R.id.widget_tasks_count).text.toString())
        assertEquals("مهمة معلقة", filledView.findViewById<TextView>(R.id.task_text_0).text.toString())
        assertEquals(View.VISIBLE, filledView.findViewById<View>(R.id.task_row_1).visibility)
        val completedText = filledView.findViewById<TextView>(R.id.task_text_1).text
        assertEquals("مهمة مكتملة", completedText.toString())
        assertTrue(completedText is android.text.Spanned)
        assertTrue(
            (completedText as android.text.Spanned).getSpans(
                0, completedText.length, android.text.style.StrikethroughSpan::class.java
            ).isNotEmpty()
        )
    }

    @Test
    fun `notes widget keeps unpinned and locked notes strictly private`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = AppSettingsEntity()
        val container = FrameLayout(context)

        val unpinnedView = MawaqeetNotesWidget.buildRemoteViews(context, 101, settings, null).apply(context, container)
        assertEquals("تثبيت ملاحظة", unpinnedView.findViewById<TextView>(R.id.widget_note_title).text.toString())

        val lockedNote = NoteEntity(
            id = 5,
            title = "سرية",
            content = "نص سري لا يجب كشفه أبداً",
            isLocked = true,
            lockVisibilityMode = "HIDDEN"
        )
        val lockedView = MawaqeetNotesWidget.buildRemoteViews(context, 102, settings, lockedNote).apply(context, container)
        val renderedBody = lockedView.findViewById<TextView>(R.id.widget_note_body).text.toString()
        val renderedTitle = lockedView.findViewById<TextView>(R.id.widget_note_title).text.toString()
        assertFalse(renderedBody.contains("نص سري"))
        assertFalse(renderedTitle.contains("سرية"))

        val publicNote = NoteEntity(id = 6, title = "قائمة القراءة", content = "سورة الكهف")
        val publicView = MawaqeetNotesWidget.buildRemoteViews(context, 103, settings, publicNote).apply(context, container)
        assertEquals("قائمة القراءة", publicView.findViewById<TextView>(R.id.widget_note_title).text.toString())
        assertEquals("سورة الكهف", publicView.findViewById<TextView>(R.id.widget_note_body).text.toString())
    }

    @Test
    fun `notes widget supports distinct pins per widgetId and cleans up on delete`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.widgetNotePinDao().upsertPin(WidgetNotePinEntity(appWidgetId = 10, noteId = 1L, updatedAtMillis = 1L))
            db.widgetNotePinDao().upsertPin(WidgetNotePinEntity(appWidgetId = 20, noteId = 2L, updatedAtMillis = 2L))
            assertEquals(1L, db.widgetNotePinDao().getPin(10)?.noteId)
            assertEquals(2L, db.widgetNotePinDao().getPin(20)?.noteId)

            db.widgetNotePinDao().deletePin(10)
            assertNull(db.widgetNotePinDao().getPin(10))
            assertEquals(2L, db.widgetNotePinDao().getPin(20)?.noteId)
        } finally {
            db.close()
        }
    }

    @Test
    fun `tasbih widget renders dhikr and count and debounce prevents duplicate rapid increments`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = AppSettingsEntity()
        val container = FrameLayout(context)

        val item = TasbeehEntity(id = 1, name = "التسبيح", dhikrText = "سبحان الله وبحمده", currentCount = 12, targetCount = 33, completedRounds = 2)
        val rv = MawaqeetTasbihWidget.buildRemoteViews(context, settings, item).apply(context, container)
        assertEquals("سبحان الله وبحمده", rv.findViewById<TextView>(R.id.widget_tasbih_dhikr).text.toString())
        assertEquals("12", rv.findViewById<TextView>(R.id.widget_tasbih_count).text.toString())

        // Verify singleton DB + debounce guard (50ms duplicate blocked, 400ms accepted)
        MawaqeetTasbihWidget.resetDebounceForTests()
        val db = MawaqeetDatabase.getInstance(context)
        val insertedId = db.tasbeehDao().upsert(item.copy(id = 0, currentCount = 32, targetCount = 33, completedRounds = 0))
        assertTrue(MawaqeetTasbihWidget.incrementAndRefresh(context, insertedId, nowElapsedMs = 1_000L))
        assertFalse(MawaqeetTasbihWidget.incrementAndRefresh(context, insertedId, nowElapsedMs = 1_050L))
        val afterRollover = db.tasbeehDao().getById(insertedId)!!
        assertEquals(0, afterRollover.currentCount)
        assertEquals(1, afterRollover.completedRounds)
        assertTrue(MawaqeetTasbihWidget.incrementAndRefresh(context, insertedId, nowElapsedMs = 1_400L))
        assertEquals(1, db.tasbeehDao().getById(insertedId)!!.currentCount)
        db.tasbeehDao().delete(db.tasbeehDao().getById(insertedId)!!)
    }
}
