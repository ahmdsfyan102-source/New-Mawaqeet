package com.example

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MawaqeetDatabase
import com.example.platform.NotificationChannels
import com.example.platform.ShakePolicy
import com.example.ui.screens.settings.SettingsDestination
import com.example.ui.screens.settings.channelIdForNotificationGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class SettingsArchitectureRegressionTest {

    @Test
    fun topLevelCategories_matchExactArabicHierarchyAndOrder() {
        val titles = SettingsDestination.topLevelCategories.map { it.titleAr }
        assertEquals(8, titles.size)
        assertEquals(
            listOf(
                "المظهر والتخصيص",
                "البيانات والنسخ الاحتياطي",
                "الخصوصية والأمان والأذونات",
                "الوقت والتاريخ والتقويم",
                "إعدادات سكينة",
                "الإشعارات والتنبيهات",
                "إعدادات التنبيه",
                "الدعم الفني"
            ),
            titles
        )
    }

    @Test
    fun categoryChildren_matchExpectedSubsectionsAndParentBackLinks() {
        assertEquals(
            listOf("المظهر والثيمات", "الخطوط", "إمكانية الوصول", "الرئيسية والتنقل", "الويدجات"),
            SettingsDestination.childrenOf(SettingsDestination.APPEARANCE_CAT).map { it.titleAr }
        )
        assertEquals(
            listOf("حول مواقيت", "النسخ الاحتياطي والاستعادة", "إعادة الضبط", "سلة المهملات والبيانات المحذوفة"),
            SettingsDestination.childrenOf(SettingsDestination.DATA_BACKUP_CAT).map { it.titleAr }
        )
        assertEquals(
            listOf("قفل التطبيق والخصوصية", "الأذونات والصلاحيات"),
            SettingsDestination.childrenOf(SettingsDestination.PRIVACY_SECURITY_CAT).map { it.titleAr }
        )
        assertEquals(
            listOf("إدارة الإشعارات والفئات"),
            SettingsDestination.childrenOf(SettingsDestination.NOTIFICATIONS_CAT).map { it.titleAr }
        )
        assertEquals(
            listOf("إعدادات الوقت", "إعدادات التاريخ", "التقويم الهجري", "تفضيلات التقويم"),
            SettingsDestination.childrenOf(SettingsDestination.TIME_CALENDAR_CAT).map { it.titleAr }
        )
        assertEquals(
            listOf(
                "الإعدادات العامة",
                "سلوك القفل",
                "التطبيقات والمواقع المحظورة",
                "أصوات وإشعارات سكينة",
                "أذونات وحماية سكينة"
            ),
            SettingsDestination.childrenOf(SettingsDestination.SAKINAH_CAT).map { it.titleAr }
        )
        assertEquals(emptyList<String>(), SettingsDestination.childrenOf(SettingsDestination.ALERT_SETTINGS_CAT).map { it.titleAr })
        assertEquals(emptyList<String>(), SettingsDestination.childrenOf(SettingsDestination.SUPPORT_CAT).map { it.titleAr })

        SettingsDestination.entries
            .filter { it != SettingsDestination.HOME }
            .forEach { dest ->
                assertNotNull("Missing parent category for ${dest.routeKey}", dest.parentCategory)
            }
    }

    @Test
    fun technicalSupportAndFooter_matchExactSpecifications() {
        assertEquals("https://t.me/Sofian8888_Bot", SettingsDestination.SUPPORT_TELEGRAM_URL)
        assertEquals(
            "صممه الفقير إلى عفو ربه سفيان بن أحمد بن شمس الدين",
            SettingsDestination.REQUIRED_SETTINGS_FOOTER
        )
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
        assertTrue(BuildConfig.VERSION_CODE >= 1)
    }

    @Test
    fun contextualRouteMapping_coversAllApplicableModulesAndExcludesSettings() {
        assertNull(SettingsDestination.contextualDestinationForRoute("home"))
        assertEquals(SettingsDestination.TIME_SETTINGS, SettingsDestination.contextualDestinationForRoute("prayer_hub"))
        assertEquals(SettingsDestination.NOTIFICATIONS, SettingsDestination.contextualDestinationForRoute("adhkar_hub"))
        assertEquals(SettingsDestination.CALENDAR_PREFS, SettingsDestination.contextualDestinationForRoute("calendar"))
        assertEquals(SettingsDestination.NOTIFICATIONS, SettingsDestination.contextualDestinationForRoute("tasks"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.contextualDestinationForRoute("appointments_hub"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.contextualDestinationForRoute("normal_appointments"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.contextualDestinationForRoute("occasions"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.contextualDestinationForRoute("medication"))
        assertEquals(SettingsDestination.NOTIFICATIONS, SettingsDestination.contextualDestinationForRoute("financial"))
        assertEquals(SettingsDestination.NOTIFICATIONS, SettingsDestination.contextualDestinationForRoute("study"))
        assertEquals(SettingsDestination.NOTIFICATIONS, SettingsDestination.contextualDestinationForRoute("travel"))
        assertEquals(SettingsDestination.SAKINAH_CAT, SettingsDestination.contextualDestinationForRoute("sakinah"))
        assertNull(SettingsDestination.contextualDestinationForRoute("settings"))
        assertNull(SettingsDestination.contextualDestinationForRoute("settings?dest=WIDGETS"))
    }

    @Test
    fun routeHelpersAndLegacyAliases_resolveSafely() {
        assertEquals("settings", SettingsDestination.routeFor(SettingsDestination.HOME))
        assertEquals("settings?dest=WIDGETS", SettingsDestination.routeFor(SettingsDestination.WIDGETS))
        assertEquals(SettingsDestination.WIDGETS, SettingsDestination.fromRouteKey("WIDGETS"))
        assertEquals(SettingsDestination.SAKINAH_CAT, SettingsDestination.fromRouteKey("SAKINAH"))
        assertEquals(SettingsDestination.TIME_CALENDAR_CAT, SettingsDestination.fromRouteKey("TIME_DATE"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.fromRouteKey("SOUND"))
        assertEquals(SettingsDestination.ALERT_SETTINGS_CAT, SettingsDestination.fromRouteKey("SAKINAH_SHAKE"))
        assertEquals(SettingsDestination.APPEARANCE_CAT, SettingsDestination.fromRouteKey("FLOATING_BALL"))
        assertEquals(SettingsDestination.HOME, SettingsDestination.fromRouteKey("UNKNOWN_KEY"))
    }

    @Test
    fun notificationGroupChannelMapping_andShakeMinimum_areValid() {
        assertEquals(NotificationChannels.PRAYER, channelIdForNotificationGroup("PRAYER"))
        assertEquals(NotificationChannels.SAKINAH, channelIdForNotificationGroup("SAKINAH"))
        assertEquals(NotificationChannels.MEDICATION, channelIdForNotificationGroup("MEDICATION"))
        assertEquals(NotificationChannels.TASKS, channelIdForNotificationGroup("TASKS"))
        assertEquals(NotificationChannels.TRAVEL, channelIdForNotificationGroup("TRAVEL"))

        assertEquals(10, ShakePolicy.MIN_REQUIRED_SHAKES)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("9").isFailure)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("10").isSuccess)
        assertTrue(ShakePolicy.parseAndValidateShakeCount("42").isSuccess)
    }

    @Test
    fun migration13To14_addsWidgetBgColorHexWithoutDataLoss() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "test_migration_13_14.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE app_settings (" +
                                "id INTEGER PRIMARY KEY NOT NULL, " +
                                "widgetDesignKey TEXT NOT NULL, " +
                                "widgetTransparency REAL NOT NULL, " +
                                "widgetAccentKey TEXT NOT NULL)"
                        )
                        db.execSQL(
                            "INSERT INTO app_settings (id, widgetDesignKey, widgetTransparency, widgetAccentKey) " +
                                "VALUES (1, 'DETAILED', 0.80, 'EMERALD')"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val db = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_13_14.migrate(db)

        db.query("SELECT widgetDesignKey, widgetTransparency, widgetAccentKey, widgetBgColorHex FROM app_settings WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("DETAILED", c.getString(0))
            assertEquals(0.80f, c.getFloat(1), 0.001f)
            assertEquals("EMERALD", c.getString(2))
            assertEquals("", c.getString(3))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
