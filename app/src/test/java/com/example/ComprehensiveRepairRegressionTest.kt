package com.example

import android.content.Context
import android.os.Build
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.platform.PermissionId
import com.example.platform.PermissionManager
import com.example.ui.screens.settings.SettingsDestination
import com.example.ui.theme.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ComprehensiveRepairRegressionTest {

    private lateinit var context: Context
    private lateinit var db: MawaqeetDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ==================== 1. Global Alarm Settings Persistence ====================

    @Test
    fun globalAlarmSettings_persistCleanlyInRoomWithoutFloatingBallColumns() {
        runBlocking {
            val saved = AppSettingsEntity(
                id = 1,
                alarmRepeatDurationMinutes = 7,
                alarmRepeatCount = 4,
                alarmSnoozeMinutes = 12,
                alarmSnoozeMaxCount = 3,
                alarmVolumeButtonSnoozeEnabled = true,
                alarmVolumeButtonSnoozeMinutes = 6,
                alarmDefaultPresentationMode = "FULLSCREEN",
                alarmDefaultVibrateEnabled = false
            )
            db.settingsDao().upsertSettings(saved)
            val loaded = db.settingsDao().getSettingsOnce()
            assertNotNull(loaded)
            assertEquals(7, loaded!!.alarmRepeatDurationMinutes)
            assertEquals(4, loaded.alarmRepeatCount)
            assertEquals(12, loaded.alarmSnoozeMinutes)
            assertEquals(3, loaded.alarmSnoozeMaxCount)
            assertTrue(loaded.alarmVolumeButtonSnoozeEnabled)
            assertEquals(6, loaded.alarmVolumeButtonSnoozeMinutes)
            assertEquals("FULLSCREEN", loaded.alarmDefaultPresentationMode)
            assertFalse(loaded.alarmDefaultVibrateEnabled)
        }
    }

    // ==================== 3. Version-Aware Android Permissions ====================

    @Test
    fun permissions_hideInapplicableEntriesPerAndroidApiLevel() {
        val api26Ids = PermissionManager.checkApplicable(context, Build.VERSION_CODES.O).map { it.spec.id }.toSet()
        assertFalse("POST_NOTIFICATIONS must be hidden on API 26", PermissionId.POST_NOTIFICATIONS in api26Ids)
        assertFalse("EXACT_ALARM must be hidden on API 26", PermissionId.EXACT_ALARM in api26Ids)
        assertTrue(PermissionId.OVERLAY in api26Ids)

        val api31Ids = PermissionManager.checkApplicable(context, Build.VERSION_CODES.S).map { it.spec.id }.toSet()
        assertTrue("EXACT_ALARM must be shown on API 31", PermissionId.EXACT_ALARM in api31Ids)
        assertFalse("POST_NOTIFICATIONS must be hidden on API 31", PermissionId.POST_NOTIFICATIONS in api31Ids)

        val api33Ids = PermissionManager.checkApplicable(context, Build.VERSION_CODES.TIRAMISU).map { it.spec.id }.toSet()
        assertTrue("EXACT_ALARM must be shown on API 33+", PermissionId.EXACT_ALARM in api33Ids)
        assertTrue("POST_NOTIFICATIONS must be shown on API 33+", PermissionId.POST_NOTIFICATIONS in api33Ids)
    }

    // ==================== 4. Home Settings Icon Removed Only on Home ====================

    @Test
    fun homeRoute_hidesTopBarSettingsIcon_whileOtherTabsKeepIt() {
        assertNull(SettingsDestination.contextualDestinationForRoute("home"))
        assertNull(SettingsDestination.contextualDestinationForRoute("home?foo=bar"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("prayer_hub"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("adhkar_hub"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("calendar"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("tasbeeh"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("tasks"))
        assertNotNull(SettingsDestination.contextualDestinationForRoute("sakinah"))
    }

    // ==================== 5. Night Mode Contrast Compliance ====================

    @Test
    fun nightModePalette_meetsWcagContrastAndClearSurfaceSeparation() {
        val surfaces = listOf(NightBackground, NightCard, NightCardElevated)
        for (surface in surfaces) {
            assertTrue("Primary text contrast on $surface", ContrastUtils.contrastRatio(NightTextPrimary, surface) >= 7.0)
            assertTrue("Secondary text contrast on $surface", ContrastUtils.contrastRatio(NightTextSecondary, surface) >= 6.0)
            assertTrue("Muted text contrast on $surface", ContrastUtils.contrastRatio(NightTextMuted, surface) >= 4.5)
            assertTrue("Gold text contrast on $surface", ContrastUtils.contrastRatio(NightGoldText, surface) >= 6.5)
            assertTrue("Success status contrast on $surface", ContrastUtils.contrastRatio(StatusSuccessNight, surface) >= 4.5)
            assertTrue("Warning status contrast on $surface", ContrastUtils.contrastRatio(StatusWarningNight, surface) >= 4.5)
            assertTrue("Error status contrast on $surface", ContrastUtils.contrastRatio(StatusErrorNight, surface) >= 4.5)
        }
        // Clear card-vs-background & elevated-vs-card luminance step
        assertTrue(ContrastUtils.relativeLuminance(NightCard) > ContrastUtils.relativeLuminance(NightBackground))
        assertTrue(ContrastUtils.relativeLuminance(NightCardElevated) > ContrastUtils.relativeLuminance(NightCard))
        assertTrue("Outline contrast on NightCard", ContrastUtils.contrastRatio(NightOutline, NightCard) >= 3.0)
    }
}
