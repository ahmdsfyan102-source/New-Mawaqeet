package com.example.ui.screens.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Typed destination hierarchy for the restructured MAWAQEET Settings hub.
 *
 * Top-level hub displays EXACTLY 8 category destinations rendered with vertical
 * non-collapsed inline subsections (NO accordion collapse, NO separate sub-page per subsection):
 * 1. المظهر والتخصيص
 * 2. البيانات والنسخ الاحتياطي
 * 3. الخصوصية والأمان والأذونات
 * 4. الوقت والتاريخ والتقويم
 * 5. إعدادات سكينة
 * 6. الإشعارات والتنبيهات
 * 7. إعدادات التنبيه
 * 8. الدعم الفني
 */
enum class SettingsDestination(
    val routeKey: String,
    val titleAr: String,
    val subtitleAr: String,
    val parentCategory: SettingsDestination?,
    val searchKeywords: List<String> = emptyList()
) {
    HOME(
        routeKey = "HOME",
        titleAr = "الإعدادات",
        subtitleAr = "",
        parentCategory = null
    ),

    // 1. المظهر والتخصيص
    APPEARANCE_CAT(
        routeKey = "APPEARANCE_CAT",
        titleAr = "المظهر والتخصيص",
        subtitleAr = "المظهر والثيمات، الخطوط، إمكانية الوصول، الرئيسية والتنقل، الويدجات",
        parentCategory = HOME,
        searchKeywords = listOf("مظهر", "تخصيص", "ثيم", "لون", "خط", "ويدجت", "رئيسية", "وصول", "زوايا", "خلفية", "شريط سفلي")
    ),
    APPEARANCE(
        routeKey = "APPEARANCE",
        titleAr = "المظهر والثيمات",
        subtitleAr = "الفاتح والداكن، الخلفية، نمط البطاقات، الزوايا، الظلال والزجاج",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("مظهر", "ثيم", "ليلي", "نهاري", "داكن", "لون", "تغيير لون", "زجاجي", "ظلال", "بطاقات", "زوايا", "خلفية")
    ),
    FONTS(
        routeKey = "FONTS",
        titleAr = "الخطوط",
        subtitleAr = "الخطوط العربية المدمجة مع تطبيق ومعاينة فورية",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("خط", "خطوط", "ثمانية", "كايرو", "تجوّل", "أميري", "المراعي", "font")
    ),
    ACCESSIBILITY(
        routeKey = "ACCESSIBILITY",
        titleAr = "إمكانية الوصول",
        subtitleAr = "حجم النص، التباين العالي، التباعد، الاهتزاز، وحالة صلاحية الوصول",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("وصول", "إمكانية الوصول", "تكبير", "تصغير", "حجم النص", "تكبير الكلام", "تباين", "تباعد", "اهتزاز", "wcag")
    ),
    HOME_NAV(
        routeKey = "HOME_NAV",
        titleAr = "الرئيسية والتنقل",
        subtitleAr = "تخطيط الشبكة، سحب وإفلات الأقسام التسعة، محرر الشريط السفلي",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("رئيسية", "تنقل", "ترتيب", "شبكة", "أقسام", "شريط سفلي", "عمودين", "كاروسيل", "سحب")
    ),
    WIDGETS(
        routeKey = "WIDGETS",
        titleAr = "الويدجات",
        subtitleAr = "النمط، لون الخلفية، الشفافية، لون التمييز، وضبط التباين",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("ويدجت", "widget", "شاشة رئيسية", "شفافية", "خلفية ويدجت", "تمييز", "لون")
    ),

    // 2. البيانات والنسخ الاحتياطي
    DATA_BACKUP_CAT(
        routeKey = "DATA_BACKUP_CAT",
        titleAr = "البيانات والنسخ الاحتياطي",
        subtitleAr = "حول مواقيت، النسخ الاحتياطي والاستعادة، إعادة الضبط، سلة المهملات",
        parentCategory = HOME,
        searchKeywords = listOf("بيانات", "نسخ", "احتياطي", "استعادة", "ضبط", "سلة", "حول", "إصدار", "كاش")
    ),
    ABOUT(
        routeKey = "ABOUT",
        titleAr = "حول مواقيت",
        subtitleAr = "الإصدار الفعلي، حجم قاعدة البيانات، ومسح الذاكرة المؤقتة",
        parentCategory = DATA_BACKUP_CAT,
        searchKeywords = listOf("حول", "إصدار", "معلومات", "بيانات", "كاش", "مساحة", "version")
    ),
    BACKUP(
        routeKey = "BACKUP",
        titleAr = "النسخ الاحتياطي والاستعادة",
        subtitleAr = "تصدير واستعادة محلية (SAF)، تشفير AES-256، نسخ تلقائي",
        parentCategory = DATA_BACKUP_CAT,
        searchKeywords = listOf("نسخ", "احتياطي", "استعادة", "تشفير", "ملف", "backup", "restore", "saf")
    ),
    RESET(
        routeKey = "RESET",
        titleAr = "إعادة الضبط",
        subtitleAr = "خيارات ضبط مصنفة وآمنة بتأكيد صريح تحمي نسخك الخارجية",
        parentCategory = DATA_BACKUP_CAT,
        searchKeywords = listOf("ضبط", "إعادة ضبط", "مصنع", "مسح", "تصفير", "reset")
    ),
    TRASH(
        routeKey = "TRASH",
        titleAr = "سلة المهملات والبيانات المحذوفة",
        subtitleAr = "عرض واستعادة وحذف نهائي للملاحظات والمهام والرحلات المحذوفة",
        parentCategory = DATA_BACKUP_CAT,
        searchKeywords = listOf("سلة", "مهملات", "محذوف", "محذوفة", "استرجاع", "trash")
    ),

    // 3. الخصوصية والأمان والأذونات
    PRIVACY_SECURITY_CAT(
        routeKey = "PRIVACY_SECURITY_CAT",
        titleAr = "الخصوصية والأمان والأذونات",
        subtitleAr = "قفل التطبيق والخصوصية، إدارة الأذونات الموحّدة",
        parentCategory = HOME,
        searchKeywords = listOf("خصوصية", "أمان", "قفل", "صلاحيات", "أذونات", "pin", "بصمة", "نمط")
    ),
    APP_LOCK(
        routeKey = "APP_LOCK",
        titleAr = "قفل التطبيق والخصوصية",
        subtitleAr = "رمز PIN والنمط والبصمة، مهلة القفل، وإخفاء المحتوى في الأخيرة",
        parentCategory = PRIVACY_SECURITY_CAT,
        searchKeywords = listOf("قفل", "خصوصية", "رمز", "pin", "نمط", "بصمة", "تطبيقات حديثة", "حماية", "أمان")
    ),
    PERMISSIONS(
        routeKey = "PERMISSIONS",
        titleAr = "الأذونات والصلاحيات",
        subtitleAr = "فحص مباشر لحالة كل إذن منطبق على إصدار أندرويد في جهازك",
        parentCategory = PRIVACY_SECURITY_CAT,
        searchKeywords = listOf("إذن", "أذونات", "صلاحية", "صلاحيات", "موقع", "ظهور", "بطارية", "وصول", "إشعارات")
    ),

    // 4. الوقت والتاريخ والتقويم
    TIME_CALENDAR_CAT(
        routeKey = "TIME_CALENDAR_CAT",
        titleAr = "الوقت والتاريخ والتقويم",
        subtitleAr = "إعدادات الوقت، التاريخ، التقويم الهجري، تفضيلات التقويم",
        parentCategory = HOME,
        searchKeywords = listOf("وقت", "ساعة", "تاريخ", "تقويم", "هجري", "ميلادي", "مدينة", "موقع", "منطقة زمنية", "حساب")
    ),
    TIME_SETTINGS(
        routeKey = "TIME_SETTINGS",
        titleAr = "إعدادات الوقت",
        subtitleAr = "نظام 12/24 ساعة، المدينة وGPS، المنطقة الزمنية، طريقة الحساب والمذهب",
        parentCategory = TIME_CALENDAR_CAT,
        searchKeywords = listOf("وقت", "ساعة", "الساعة", "مدينة", "موقع", "gps", "منطقة زمنية", "حساب", "مذهب", "geonames")
    ),
    DATE_SETTINGS(
        routeKey = "DATE_SETTINGS",
        titleAr = "إعدادات التاريخ",
        subtitleAr = "التقويم الأساسي ونمط عرض التاريخ داخل التطبيق",
        parentCategory = TIME_CALENDAR_CAT,
        searchKeywords = listOf("تاريخ", "نمط", "تنسيق", "هجري أولاً", "ميلادي أولاً")
    ),
    HIJRI_SETTINGS(
        routeKey = "HIJRI_SETTINGS",
        titleAr = "التقويم الهجري",
        subtitleAr = "تعديل اليوم الهجري (-1 / 0 / +1) ومعاينة تاريخ اليوم",
        parentCategory = TIME_CALENDAR_CAT,
        searchKeywords = listOf("هجري", "تعديل", "تقويم هجري", "هلال", "offset")
    ),
    CALENDAR_PREFS(
        routeKey = "CALENDAR_PREFS",
        titleAr = "تفضيلات التقويم",
        subtitleAr = "بداية الأسبوع، العرض الافتراضي، المناسبات الدينية، الاحتفاظ بالسجل",
        parentCategory = TIME_CALENDAR_CAT,
        searchKeywords = listOf("تفضيلات التقويم", "بداية الأسبوع", "السبت", "الأحد", "الإثنين", "مناسبات دينية", "أوقات", "كتل زمنية")
    ),

    // 5. إعدادات سكينة
    SAKINAH_CAT(
        routeKey = "SAKINAH_CAT",
        titleAr = "إعدادات سكينة",
        subtitleAr = "الإعدادات العامة، سلوك القفل، التطبيقات المحظورة، الأصوات، الأذونات",
        parentCategory = HOME,
        searchKeywords = listOf("سكينة", "تركيز", "قفل", "حظر", "تطبيقات", "مواقع", "صارم", "طوارئ")
    ),
    SAKINAH_GENERAL(
        routeKey = "SAKINAH_GENERAL",
        titleAr = "الإعدادات العامة",
        subtitleAr = "تفعيل سكينة، اسم القفل، الجملة، رسالة الإتمام، وأنماط العرض",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("سكينة", "عامة", "اسم القفل", "رسالة", "إتمام", "نمط عرض")
    ),
    SAKINAH_BEHAVIOR(
        routeKey = "SAKINAH_BEHAVIOR",
        titleAr = "سلوك القفل",
        subtitleAr = "سياسة التطبيق الواحد، قفل النوافذ المتعددة، ورمز الطوارئ",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("سلوك القفل", "تطبيق واحد", "نوافذ", "متعددة", "صارم", "رمز طوارئ")
    ),
    SAKINAH_BLOCKING(
        routeKey = "SAKINAH_BLOCKING",
        titleAr = "التطبيقات والمواقع المحظورة",
        subtitleAr = "إدارة التطبيقات المسموح بها والوصول المباشر لقواعد الحظر والمواقع",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("محظورة", "مسموح", "تطبيقات", "مواقع", "قائمة", "حظر")
    ),
    SAKINAH_SOUNDS(
        routeKey = "SAKINAH_SOUNDS",
        titleAr = "أصوات وإشعارات سكينة",
        subtitleAr = "أصوات بدء وانتهاء القفل المستقلة، المعاينة، الاهتزاز، وإشعار الوقت المتبقي",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("أصوات سكينة", "بدء", "انتهاء", "إتمام", "إشعار سكينة", "عداد", "معاينة", "وقت متبقي")
    ),
    SAKINAH_PERMISSIONS(
        routeKey = "SAKINAH_PERMISSIONS",
        titleAr = "أذونات وحماية سكينة",
        subtitleAr = "حالة إمكانية الوصول، الاستخدام، النوافذ العائمة، مسؤول الجهاز، والبطارية",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("صلاحيات سكينة", "أذونات سكينة", "وصول", "استخدام", "نوافذ", "مسؤول الجهاز", "بطارية", "حماية")
    ),

    // 6. الإشعارات والتنبيهات
    NOTIFICATIONS_CAT(
        routeKey = "NOTIFICATIONS_CAT",
        titleAr = "الإشعارات والتنبيهات",
        subtitleAr = "فئات الإشعارات، أوقات الهدوء المتعددة، عدّاد الصلاة، وقنوات النظام",
        parentCategory = HOME,
        searchKeywords = listOf("إشعار", "إشعارات", "تنبيهات", "هدوء", "قنوات", "عدّاد", "خصوصية شاشة القفل")
    ),
    NOTIFICATIONS(
        routeKey = "NOTIFICATIONS",
        titleAr = "إدارة الإشعارات والفئات",
        subtitleAr = "التحكم في جميع الفئات، أوقات الهدوء المتعددة، وإعدادات قنوات أندرويد",
        parentCategory = NOTIFICATIONS_CAT,
        searchKeywords = listOf("إشعار", "إشعارات", "مجموعات", "هدوء", "عدّاد", "خصوصية شاشة القفل", "قناة")
    ),

    // 7. إعدادات التنبيه (dedicated top-level category)
    ALERT_SETTINGS_CAT(
        routeKey = "ALERT_SETTINGS_CAT",
        titleAr = "إعدادات التنبيه",
        subtitleAr = "الصوت، المعاينة، الاهتزاز، نمط العرض، التكرار، الغفوة، والإيقاف بالهز",
        parentCategory = HOME,
        searchKeywords = listOf("تنبيه", "منبه", "رنين", "صوت", "معاينة", "اهتزاز", "تكرار", "غفوة", "هز", "إيقاف بالهز", "shake", "snooze", "repeat")
    ),

    // 8. الدعم الفني (dedicated top-level category)
    SUPPORT_CAT(
        routeKey = "SUPPORT_CAT",
        titleAr = "الدعم الفني",
        subtitleAr = "التواصل عبر تيليجرام ونسخ معلومات التطبيق والجهاز",
        parentCategory = HOME,
        searchKeywords = listOf("دعم", "فني", "مساعدة", "تواصل", "تيليجرام", "نسخ", "معلومات", "تشخيص", "telegram", "support")
    );

    companion object {
        const val ROUTE_PATTERN = "settings?dest={dest}"
        const val ARG_DEST = "dest"
        const val SUPPORT_TELEGRAM_URL = "https://t.me/Sofian8888_Bot"
        const val REQUIRED_SETTINGS_FOOTER = "صممه الفقير إلى عفو ربه سفيان بن أحمد بن شمس الدين"

        val topLevelCategories: List<SettingsDestination> = listOf(
            APPEARANCE_CAT,
            DATA_BACKUP_CAT,
            PRIVACY_SECURITY_CAT,
            TIME_CALENDAR_CAT,
            SAKINAH_CAT,
            NOTIFICATIONS_CAT,
            ALERT_SETTINGS_CAT,
            SUPPORT_CAT
        )

        fun childrenOf(category: SettingsDestination): List<SettingsDestination> =
            entries.filter { it.parentCategory == category }

        fun fromRouteKey(raw: String?): SettingsDestination {
            if (raw.isNullOrBlank()) return HOME
            val upper = raw.trim().uppercase()
            // Legacy aliases kept safe so deep links never crash
            return when (upper) {
                "TIME_DATE" -> TIME_CALENDAR_CAT
                "SAKINAH" -> SAKINAH_CAT
                "SOUND", "SAKINAH_SHAKE" -> ALERT_SETTINGS_CAT
                "FLOATING_BALL" -> APPEARANCE_CAT
                else -> entries.firstOrNull { it.routeKey == upper } ?: HOME
            }
        }

        fun routeFor(destination: SettingsDestination): String =
            if (destination == HOME) "settings" else "settings?dest=${destination.routeKey}"

        /**
         * Maps any MAWAQEET module route to its contextual destination inside the Settings hub.
         * Returns null on Settings itself or routes that should not display a redundant Settings icon.
         */
        fun contextualDestinationForRoute(route: String?): SettingsDestination? {
            val base = route?.substringBefore("?")?.substringBefore("/") ?: return null
            return when (base) {
                "home" -> null
                "prayer_hub", "obligatory_prayers", "sunnah_rawatib",
                "eclipse_prayer", "istikhara_prayer", "duha_prayer" -> TIME_SETTINGS
                "adhkar_hub", "mosque_adhkar_hub", "adhkar_list", "wadhkuru_allah", "tasbeeh" -> NOTIFICATIONS
                "calendar" -> CALENDAR_PREFS
                "tasks" -> NOTIFICATIONS
                "appointments_hub", "normal_appointments", "occasions" -> ALERT_SETTINGS_CAT
                "medication" -> ALERT_SETTINGS_CAT
                "financial" -> NOTIFICATIONS
                "study" -> NOTIFICATIONS
                "travel" -> NOTIFICATIONS
                "notes" -> APPEARANCE_CAT
                "sakinah" -> SAKINAH_CAT
                else -> null
            }
        }

        fun iconFor(destination: SettingsDestination): ImageVector = when (destination) {
            APPEARANCE_CAT -> Icons.Rounded.Palette
            APPEARANCE -> Icons.Rounded.ColorLens
            FONTS -> Icons.Rounded.TextFields
            ACCESSIBILITY -> Icons.Rounded.AccessibilityNew
            HOME_NAV -> Icons.Rounded.DashboardCustomize
            WIDGETS -> Icons.Rounded.Widgets
            DATA_BACKUP_CAT -> Icons.Rounded.Storage
            ABOUT -> Icons.Rounded.Info
            BACKUP -> Icons.Rounded.Backup
            RESET -> Icons.Rounded.RestartAlt
            TRASH -> Icons.Rounded.DeleteSweep
            PRIVACY_SECURITY_CAT -> Icons.Rounded.Security
            APP_LOCK -> Icons.Rounded.Lock
            PERMISSIONS -> Icons.Rounded.AdminPanelSettings
            TIME_CALENDAR_CAT -> Icons.Rounded.Schedule
            TIME_SETTINGS -> Icons.Rounded.AccessTime
            DATE_SETTINGS -> Icons.Rounded.DateRange
            HIJRI_SETTINGS -> Icons.Rounded.NightlightRound
            CALENDAR_PREFS -> Icons.Rounded.CalendarMonth
            SAKINAH_CAT -> Icons.Rounded.Spa
            SAKINAH_GENERAL -> Icons.Rounded.Tune
            SAKINAH_BEHAVIOR -> Icons.Rounded.Shield
            SAKINAH_BLOCKING -> Icons.Rounded.AppBlocking
            SAKINAH_SOUNDS -> Icons.Rounded.MusicNote
            SAKINAH_PERMISSIONS -> Icons.Rounded.VerifiedUser
            NOTIFICATIONS_CAT -> Icons.Rounded.Notifications
            NOTIFICATIONS -> Icons.Rounded.NotificationsActive
            ALERT_SETTINGS_CAT -> Icons.Rounded.Alarm
            SUPPORT_CAT -> Icons.Rounded.SupportAgent
            HOME -> Icons.Rounded.Settings
        }

        fun openTelegramSupport(context: Context): Boolean {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_TELEGRAM_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(intent)
                true
            }.onFailure {
                Toast.makeText(
                    context,
                    "تعذر فتح رابط الدعم تلقائياً. يمكنك زيارة: $SUPPORT_TELEGRAM_URL",
                    Toast.LENGTH_LONG
                ).show()
            }.getOrDefault(false)
        }
    }
}
