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
 * Top-level hub displays exactly 6 category destinations + 1 inline Technical Support card
 * (NOT a separate screen) in this exact order:
 * 1. المظهر والتخصيص
 * 2. البيانات والنسخ الاحتياطي
 * 3. الخصوصية والأمان والصلاحيات
 * 4. الإشعارات والتنبيهات
 * 5. الوقت والتاريخ والتقويم
 * 6. إعدادات سكينة
 * 7. الدعم الفني (inline card -> https://t.me/Sofian8888_Bot)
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
        subtitleAr = "المظهر والثيمات، الخطوط، إمكانية الوصول، الرئيسية، الويدجات",
        parentCategory = HOME,
        searchKeywords = listOf("مظهر", "تخصيص", "ثيم", "لون", "خط", "ويدجت", "رئيسية", "وصول", "زوايا", "خلفية")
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
        subtitleAr = "تخطيط الشبكة، ترتيب الأقسام التسعة، الشريط السفلي، شريط العناصر القادمة",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("رئيسية", "تنقل", "ترتيب", "شبكة", "أقسام", "شريط سفلي", "عمودين", "كاروسيل")
    ),
    WIDGETS(
        routeKey = "WIDGETS",
        titleAr = "الويدجات",
        subtitleAr = "النمط، لون الخلفية، الشفافية، لون التمييز، وضبط التباين",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("ويدجت", "widget", "شاشة رئيسية", "شفافية", "خلفية ويدجت", "تمييز", "لون")
    ),
    FLOATING_BALL(
        routeKey = "FLOATING_BALL",
        titleAr = "كرة مواقيت",
        subtitleAr = "الكرة العائمة، النوافذ المصغّرة التفاعلية، الإيماءات والأقسام",
        parentCategory = APPEARANCE_CAT,
        searchKeywords = listOf("كرة", "كرة مواقيت", "عائمة", "نافذة مصغرة", "اختصارات", "floating", "ball", "mini")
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

    // 3. الخصوصية والأمان والصلاحيات
    PRIVACY_SECURITY_CAT(
        routeKey = "PRIVACY_SECURITY_CAT",
        titleAr = "الخصوصية والأمان والصلاحيات",
        subtitleAr = "قفل التطبيق والخصوصية، إدارة الصلاحيات والأذونات",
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
        titleAr = "الصلاحيات والأذونات",
        subtitleAr = "فحص مباشر لحالة كل صلاحية مع الشرح وإعدادات النظام",
        parentCategory = PRIVACY_SECURITY_CAT,
        searchKeywords = listOf("إذن", "أذونات", "صلاحية", "صلاحيات", "موقع", "ظهور", "بطارية", "وصول", "إشعارات")
    ),

    // 4. الإشعارات والتنبيهات
    NOTIFICATIONS_CAT(
        routeKey = "NOTIFICATIONS_CAT",
        titleAr = "الإشعارات والتنبيهات",
        subtitleAr = "الصوت والاهتزاز، فئات الإشعارات، أوقات الهدوء، قنوات النظام",
        parentCategory = HOME,
        searchKeywords = listOf("إشعار", "إشعارات", "تنبيه", "تنبيهات", "صوت", "اهتزاز", "أذان", "هدوء", "قنوات")
    ),
    SOUND(
        routeKey = "SOUND",
        titleAr = "الصوت والاهتزاز",
        subtitleAr = "الأذان الافتراضي، أصوات التذكيرات، مستوى الصوت، الاهتزاز، المعاينة",
        parentCategory = NOTIFICATIONS_CAT,
        searchKeywords = listOf("صوت", "اهتزاز", "نغمة", "أذان", "مستوى الصوت", "كتم", "معاينة")
    ),
    NOTIFICATIONS(
        routeKey = "NOTIFICATIONS",
        titleAr = "الإشعارات والتنبيهات",
        subtitleAr = "التحكم في جميع الفئات، أوقات الهدوء المتعددة، وإعدادات قنوات أندرويد",
        parentCategory = NOTIFICATIONS_CAT,
        searchKeywords = listOf("إشعار", "إشعارات", "تنبيه", "مجموعات", "هدوء", "عدّاد", "خصوصية شاشة القفل", "قناة")
    ),

    // 5. الوقت والتاريخ والتقويم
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

    // 6. إعدادات سكينة
    SAKINAH_CAT(
        routeKey = "SAKINAH_CAT",
        titleAr = "إعدادات سكينة",
        subtitleAr = "الإعدادات العامة، سلوك القفل، التطبيقات المحظورة، الهز، الأصوات، الصلاحيات",
        parentCategory = HOME,
        searchKeywords = listOf("سكينة", "تركيز", "قفل", "هز", "حظر", "تطبيقات", "مواقع", "صارم", "طوارئ")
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
        subtitleAr = "سياسة التطبيق الواحد، قفل النوافذ المتعددة، رمز الطوارئ، إشعار العداد",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("سلوك القفل", "تطبيق واحد", "نوافذ", "متعددة", "صارم", "رمز طوارئ", "عداد")
    ),
    SAKINAH_BLOCKING(
        routeKey = "SAKINAH_BLOCKING",
        titleAr = "التطبيقات والمواقع المحظورة",
        subtitleAr = "إدارة التطبيقات المسموح بها والوصول المباشر لقواعد الحظر والمواقع",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("محظورة", "مسموح", "تطبيقات", "مواقع", "قائمة", "حظر")
    ),
    SAKINAH_SHAKE(
        routeKey = "SAKINAH_SHAKE",
        titleAr = "الإيقاف بالهز",
        subtitleAr = "تفعيل الإيقاف بهز الهاتف، عدد الهزات (الحد الأدنى 10)، الوضع الإلزامي",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("هز", "اهتزاز", "إيقاف بالهز", "هزات", "shake", "منبّه", "قفل")
    ),
    SAKINAH_SOUNDS(
        routeKey = "SAKINAH_SOUNDS",
        titleAr = "أصوات وإشعارات سكينة",
        subtitleAr = "أصوات بدء وانتهاء القفل المستقلة، المعاينة، الاهتزاز، وإشعار العد التنازلي",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("أصوات سكينة", "بدء", "انتهاء", "إتمام", "إشعار سكينة", "عداد", "معاينة")
    ),
    SAKINAH_PERMISSIONS(
        routeKey = "SAKINAH_PERMISSIONS",
        titleAr = "صلاحيات وحماية سكينة",
        subtitleAr = "حالة إمكانية الوصول، الاستخدام، النوافذ العائمة، مسؤول الجهاز، والبطارية",
        parentCategory = SAKINAH_CAT,
        searchKeywords = listOf("صلاحيات سكينة", "وصول", "استخدام", "نوافذ", "مسؤول الجهاز", "بطارية", "حماية")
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
            NOTIFICATIONS_CAT,
            TIME_CALENDAR_CAT,
            SAKINAH_CAT
        )

        fun childrenOf(category: SettingsDestination): List<SettingsDestination> =
            entries.filter { it.parentCategory == category }

        fun fromRouteKey(raw: String?): SettingsDestination {
            if (raw.isNullOrBlank()) return HOME
            val upper = raw.trim().uppercase()
            // Legacy aliases kept safe
            return when (upper) {
                "TIME_DATE" -> TIME_CALENDAR_CAT
                "SAKINAH" -> SAKINAH_CAT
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
                "home" -> HOME_NAV
                "prayer_hub", "obligatory_prayers", "sunnah_rawatib",
                "eclipse_prayer", "istikhara_prayer", "duha_prayer" -> TIME_SETTINGS
                "adhkar_hub", "mosque_adhkar_hub", "adhkar_list", "wadhkuru_allah", "tasbeeh" -> NOTIFICATIONS
                "calendar" -> CALENDAR_PREFS
                "tasks" -> NOTIFICATIONS
                "appointments_hub", "normal_appointments", "occasions" -> NOTIFICATIONS
                "medication" -> NOTIFICATIONS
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
            FLOATING_BALL -> Icons.Rounded.RadioButtonChecked
            DATA_BACKUP_CAT -> Icons.Rounded.Storage
            ABOUT -> Icons.Rounded.Info
            BACKUP -> Icons.Rounded.Backup
            RESET -> Icons.Rounded.RestartAlt
            TRASH -> Icons.Rounded.DeleteSweep
            PRIVACY_SECURITY_CAT -> Icons.Rounded.Security
            APP_LOCK -> Icons.Rounded.Lock
            PERMISSIONS -> Icons.Rounded.AdminPanelSettings
            NOTIFICATIONS_CAT -> Icons.Rounded.Notifications
            SOUND -> Icons.Rounded.VolumeUp
            NOTIFICATIONS -> Icons.Rounded.NotificationsActive
            TIME_CALENDAR_CAT -> Icons.Rounded.Schedule
            TIME_SETTINGS -> Icons.Rounded.AccessTime
            DATE_SETTINGS -> Icons.Rounded.DateRange
            HIJRI_SETTINGS -> Icons.Rounded.NightlightRound
            CALENDAR_PREFS -> Icons.Rounded.CalendarMonth
            SAKINAH_CAT -> Icons.Rounded.Spa
            SAKINAH_GENERAL -> Icons.Rounded.Tune
            SAKINAH_BEHAVIOR -> Icons.Rounded.Shield
            SAKINAH_BLOCKING -> Icons.Rounded.AppBlocking
            SAKINAH_SHAKE -> Icons.Rounded.Vibration
            SAKINAH_SOUNDS -> Icons.Rounded.MusicNote
            SAKINAH_PERMISSIONS -> Icons.Rounded.VerifiedUser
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
