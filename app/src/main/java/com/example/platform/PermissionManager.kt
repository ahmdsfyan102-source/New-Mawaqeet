package com.example.platform

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Categories matching the 3 sections of Settings -> Permissions. */
enum class PermissionSection(val titleAr: String) {
    SAKINAH_CORE("صلاحيات سكينة الأساسية"),
    CONTINUITY_SCHEDULING("صلاحيات الاستمرارية والجدولة"),
    ADDITIONAL_FEATURES("صلاحيات المزايا الإضافية")
}

/** Exact Arabic status labels required by the permission specification. */
enum class PermissionState(val labelAr: String) {
    GRANTED("مفعّلة"),
    DENIED("غير مفعّلة"),
    NEEDS_REVIEW("تحتاج إلى مراجعة"),
    UNAVAILABLE("غير متاحة على هذا الإصدار")
}

/** How a permission is granted/managed in Android. */
enum class PermissionGrantMechanism {
    RUNTIME_DIALOG,
    SYSTEM_SETTINGS,
    DEVICE_ADMIN_ACTIVATION,
    INSTALL_TIME_SYSTEM,
    NOT_REQUIRED_SAF_OR_QUERIES
}

enum class PermissionId {
    DEVICE_ADMIN,
    OVERLAY,
    USAGE_ACCESS,
    ACCESSIBILITY,
    BATTERY_OPTIMIZATION,
    EXACT_ALARM,
    BOOT_COMPLETED,
    FOREGROUND_SERVICE,
    POST_NOTIFICATIONS,
    LOCATION,
    PACKAGE_VISIBILITY,
    FILE_ACCESS
}

/**
 * Full transparent Arabic explanation model (A–F) displayed before any runtime dialog
 * or Android System Settings redirect.
 */
data class PermissionSpec(
    val id: PermissionId,
    val section: PermissionSection,
    val nameAr: String,
    val shortDescriptionAr: String,
    val whyNeededAr: String,
    val howUsedAr: String,
    val userBenefitAr: String,
    val denialImpactAr: String,
    val instructionsAr: List<String>,
    val dependentFeaturesAr: List<String>,
    val isEssential: Boolean,
    val mechanism: PermissionGrantMechanism,
    val minApiLevel: Int = 21,
    val androidPermissionName: String? = null
)

data class PermissionStatusEntry(
    val spec: PermissionSpec,
    val state: PermissionState,
    val statusDetailAr: String
)

data class RevokedPermissionNotice(
    val id: PermissionId,
    val nameAr: String,
    val impactAr: String
)

data class SakinahSessionPermissionCheck(
    val requiredEntries: List<PermissionStatusEntry>,
    val optionalEntries: List<PermissionStatusEntry>
) {
    val missingRequired: List<PermissionStatusEntry>
        get() = requiredEntries.filter { it.state != PermissionState.GRANTED && it.state != PermissionState.UNAVAILABLE }
    val missingOptional: List<PermissionStatusEntry>
        get() = optionalEntries.filter { it.state != PermissionState.GRANTED && it.state != PermissionState.UNAVAILABLE }
    val isFullyReady: Boolean get() = missingRequired.isEmpty() && missingOptional.isEmpty()
    val hasCoreEnforcement: Boolean get() = missingRequired.isEmpty()
}

/**
 * Authoritative catalog of all MAWAQEET permissions, disclosures, Play-policy rationale,
 * and step-by-step Arabic activation instructions.
 */
object PermissionCatalog {
    val allSpecs: List<PermissionSpec> = listOf(
        // ==================== 1. صلاحيات سكينة الأساسية ====================
        PermissionSpec(
            id = PermissionId.DEVICE_ADMIN,
            section = PermissionSection.SAKINAH_CORE,
            nameAr = "مسؤول الجهاز (قفل الشاشة الاختياري)",
            shortDescriptionAr = "قفل الشاشة فوراً عند تفعيل هذا الخيار في جلسات سكينة فقط.",
            whyNeededAr = "يتيح للنظام تنفيذ قفل الشاشة الفوري عبر DevicePolicyManager عند رغبتك في بدء جلسة تركيز صارمة.",
            howUsedAr = "يستخدم التطبيق سياسة force-lock فقط ولا يطلب صلاحية مسح البيانات أو إدارة كلمة المرور.",
            userBenefitAr = "يساعدك على إبعاد الهاتف فوراً مع بدء جلسة التركيز دون الحاجة للضغط على زر الطاقة.",
            denialImpactAr = "تعمل جميع ميزات سكينة الأخرى بشكل طبيعي، ولن يتوفر خيار قفل الشاشة الفوري تلقائياً فقط. ملاحظة صريحة: هذه الصلاحية لا تمنع إلغاء تثبيت التطبيق.",
            instructionsAr = listOf(
                "اضغط على زر «فتح الإعدادات» لفتح شاشة تفعيل مسؤول الجهاز.",
                "راجع الصلاحية الوحيدة المطلوبة (قفل الشاشة).",
                "اختر «تفعيل تطبيق مسؤول الجهاز» ثم عد للتطبيق."
            ),
            dependentFeaturesAr = listOf("قفل الشاشة الفوري في سكينة"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.DEVICE_ADMIN_ACTIVATION,
            androidPermissionName = Manifest.permission.BIND_DEVICE_ADMIN
        ),
        PermissionSpec(
            id = PermissionId.OVERLAY,
            section = PermissionSection.SAKINAH_CORE,
            nameAr = "الظهور فوق التطبيقات الأخرى",
            shortDescriptionAr = "عرض شاشة التذكير/الحظر فوق التطبيقات والنوافذ المنبثقة.",
            whyNeededAr = "لتغطية التطبيقات المحظورة ونوافذ تقسيم الشاشة أو النوافذ العائمة أثناء جلسة سكينة، وكذلك عرض بطاقة «واذكروا الله» العائمة عند تفعيلها.",
            howUsedAr = "تُعرض طبقة محلية مؤقتة فقط عند تفعيل ميزة تعتمد عليها، ولا تجمع أي معلومات من الشاشة.",
            userBenefitAr = "يقلّل تجاوز قفل سكينة عبر تقسيم الشاشة ويتيح التذكير الهادئ بالأذكار.",
            denialImpactAr = "قد تظهر شاشة القفل بشكل أقل ثباتاً مع النوافذ المنبثقة وتقسيم الشاشة، ولن تعمل بطاقة «واذكروا الله» العائمة.",
            instructionsAr = listOf(
                "اضغط على «فتح الإعدادات».",
                "ابحث عن تطبيق «مواقيت» في القائمة.",
                "فعّل خيار «السماح بالظهور فوق التطبيقات الأخرى» ثم عد للتطبيق."
            ),
            dependentFeaturesAr = listOf("تغطية الحظر في سكينة", "الحماية من تقسيم الشاشة", "بطاقة واذكروا الله العائمة"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.SYSTEM_SETTINGS,
            androidPermissionName = Manifest.permission.SYSTEM_ALERT_WINDOW
        ),
        PermissionSpec(
            id = PermissionId.USAGE_ACCESS,
            section = PermissionSection.SAKINAH_CORE,
            nameAr = "إذن الوصول إلى بيانات الاستخدام",
            shortDescriptionAr = "رصد مدة استخدام التطبيقات للحدود اليومية وإحصاءات سكينة.",
            whyNeededAr = "لمعرفة مدة تشغيل كل تطبيق محلياً على جهازك بهدف تطبيق الحدود اليومية في سكينة.",
            howUsedAr = "يقرأ التطبيق إحصاءات المدة فقط من UsageStatsManager على الجهاز نفسه ولا يرسلها لأي جهة خارجية.",
            userBenefitAr = "تتبّع دقيق لاستخدامك اليومي وتنبيهك أو تقييد التطبيق عند تجاوز الحد الذي حددته.",
            denialImpactAr = "لن تعمل الحدود اليومية وإحصاءات الاستخدام بدقة، وقد تكون البيانات غير مكتملة أو غير متاحة.",
            instructionsAr = listOf(
                "اضغط على «فتح الإعدادات».",
                "اختر تطبيق «مواقيت» من قائمة التطبيقات.",
                "فعّل خيار «السماح بالوصول إلى بيانات الاستخدام» ثم عد للتطبيق."
            ),
            dependentFeaturesAr = listOf("الحدود اليومية في سكينة", "إحصاءات استخدام التطبيقات"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.SYSTEM_SETTINGS,
            androidPermissionName = Manifest.permission.PACKAGE_USAGE_STATS
        ),
        PermissionSpec(
            id = PermissionId.ACCESSIBILITY,
            section = PermissionSection.SAKINAH_CORE,
            nameAr = "خدمة إمكانية الوصول (لسكينة)",
            shortDescriptionAr = "رصد التطبيق النشط وشريط العنوان في المتصفحات أثناء الجلسات النشطة فقط.",
            whyNeededAr = "لمنع فتح التطبيقات المحظورة فوراً وتفعيل «قفل المواقع الإلكترونية» عبر قراءة شريط العنوان في المتصفحات المدعومة.",
            howUsedAr = "تعمل الخدمة محلياً أثناء الجلسات النشطة فقط. لا تقرأ كلمات المرور أو محتوى الرسائل، ولا تمنع فتح إعدادات أندرويد أو سحب الصلاحيات أو إلغاء التثبيت.",
            userBenefitAr = "استجابة فورية وموثوقة لتقييد التطبيقات والمواقع دون VPN أو خوادم خارجية.",
            denialImpactAr = "يظل التطبيق يعمل بدونها، لكن يتعذر قفل المواقع الإلكترونية وتصبح مراقبة التطبيقات أقل سرعة وتعتمد فقط على الأذونات الأخرى.",
            instructionsAr = listOf(
                "اضغط على «فتح الإعدادات» لفتح إعدادات إمكانية الوصول.",
                "اختر «التطبيقات المثبّتة» ثم «مواقيت».",
                "فعّل الخدمة بعد قراءة الإفصاح، ثم عد للتطبيق للتحقق."
            ),
            dependentFeaturesAr = listOf("قفل التطبيقات الفوري", "قفل المواقع الإلكترونية", "تقييد الهاتف بالكامل"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.SYSTEM_SETTINGS,
            androidPermissionName = Manifest.permission.BIND_ACCESSIBILITY_SERVICE
        ),

        // ==================== 2. صلاحيات الاستمرارية والجدولة ====================
        PermissionSpec(
            id = PermissionId.BATTERY_OPTIMIZATION,
            section = PermissionSection.CONTINUITY_SCHEDULING,
            nameAr = "استثناء تحسين البطارية",
            shortDescriptionAr = "تقليل إيقاف النظام للخدمة أثناء جلسات سكينة والتنبيهات.",
            whyNeededAr = "لتقليل احتمالية قيام أندرويد أو واجهة الشركة المصنعة بإيقاف خدمة مراقبة سكينة أو تأخير التذكيرات في الخلفية.",
            howUsedAr = "يفتح التطبيق صفحة إعدادات البطارية الرسمية دون طلب إذن تلقائي عدواني (متوافق مع سياسات Google Play).",
            userBenefitAr = "استمرارية أفضل لجلسات التركيز والتنبيهات الطويلة.",
            denialImpactAr = "قد تؤخر بعض الأجهزة التنبيهات أو توقف المراقبة في الخلفية. ملاحظة صريحة: الاستثناء لا يضمن استمرارية مطلقة 100% على كل الأجهزة.",
            instructionsAr = listOf(
                "اضغط على «فتح الإعدادات» لفتح قائمة تحسين البطارية.",
                "ابحث عن «مواقيت».",
                "اختر «غير مقيد» أو «عدم التحسين» ثم عد للتطبيق."
            ),
            dependentFeaturesAr = listOf("استمرارية جلسات سكينة", "انتظام التنبيهات الخلفية"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.SYSTEM_SETTINGS
        ),
        PermissionSpec(
            id = PermissionId.EXACT_ALARM,
            section = PermissionSection.CONTINUITY_SCHEDULING,
            nameAr = "المنبّهات والتنبيهات الدقيقة",
            shortDescriptionAr = "إطلاق الأذان والأدوية والمواعيد في وقتها المحدد بالثانية.",
            whyNeededAr = "لتشغيل منبّهات الصلوات الخمس وتنبيهات الدواء والمواعيد في وقتها الدقيق دون تأخير من نظام توفير الطاقة.",
            howUsedAr = "يستخدم التطبيق SCHEDULE_EXACT_ALARM فقط (ولا يطلب USE_EXACT_ALARM دون ضرورة) وفق سياسات أندرويد 12+.",
            userBenefitAr = "دقة عالية في توقيت الأذان والمنبّهات.",
            denialImpactAr = "يعمل التطبيق لكن قد تتأخر الإشعارات والمنبّهات عدة دقائق عند خمول الهاتف.",
            instructionsAr = listOf(
                "اضغط على «فتح الإعدادات».",
                "فعّل خيار «السماح بضبط المنبّهات والتذكيرات» لتطبيق مواقيت.",
                "عد للتطبيق للتأكد من تحديث الحالة."
            ),
            dependentFeaturesAr = listOf("أذان الصلوات الخمس", "تذكيرات الدواء", "المواعيد والمنبّهات"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.SYSTEM_SETTINGS,
            minApiLevel = Build.VERSION_CODES.S,
            androidPermissionName = Manifest.permission.SCHEDULE_EXACT_ALARM
        ),
        PermissionSpec(
            id = PermissionId.BOOT_COMPLETED,
            section = PermissionSection.CONTINUITY_SCHEDULING,
            nameAr = "إعادة الجدولة بعد إعادة التشغيل",
            shortDescriptionAr = "صلاحية نظام تُمنح تلقائياً لاستعادة المنبّهات وجلسات سكينة بعد التشغيل.",
            whyNeededAr = "لإعادة جدولة أذانات الصلاة والتذكيرات واستعادة جلسة سكينة النشطة بعد إعادة تشغيل الجهاز.",
            howUsedAr = "تعمل عند LOCKED_BOOT_COMPLETED و USER_UNLOCKED و BOOT_COMPLETED. ملاحظة صريحة: تبقى قاعدة بيانات Room مشفرة أثناء Direct Boot وتُستكمل الاستعادة فور فتح قفل الشاشة.",
            userBenefitAr = "عدم ضياع منبّهاتك أو جلسة التركيز بعد إطفاء الهاتف وإعادة تشغيله.",
            denialImpactAr = "صلاحية تلقائية على مستوى النظام؛ قد تقيد بعض الأجهزة التشغيل التلقائي إن عطّلته يدوياً من إعدادات النظام.",
            instructionsAr = listOf(
                "هذه الصلاحية تُمنح تلقائياً عند التثبيت ولا تحتاج لنافذة طلب.",
                "في أجهزة شاومي/هواوي/أوبو يمكنك السماح بـ «التشغيل التلقائي» من إعدادات الجهاز لتحسين الاعتمادية."
            ),
            dependentFeaturesAr = listOf("استعادة المنبّهات", "استعادة جلسات سكينة بعد إعادة التشغيل"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.INSTALL_TIME_SYSTEM,
            androidPermissionName = Manifest.permission.RECEIVE_BOOT_COMPLETED
        ),
        PermissionSpec(
            id = PermissionId.FOREGROUND_SERVICE,
            section = PermissionSection.CONTINUITY_SCHEDULING,
            nameAr = "الخدمة الأمامية (specialUse)",
            shortDescriptionAr = "إبقاء مراقبة جلسة سكينة النشطة أو الذكر العائم ظاهرة بإشعار دائم.",
            whyNeededAr = "لضمان عدم إغلاق مراقبة جلسة سكينة النشطة أو خدمة «واذكروا الله» أثناء استخدام تطبيقات أخرى.",
            howUsedAr = "تعمل بنوع specialUse فقط عند تفعيلك الصريح لجلسة سكينة أو الذكر العائم، مع إشعار صامت واضح طوال مدة التشغيل، وتتوقف فوراً عند انتهاء الجلسة.",
            userBenefitAr = "عدّاد مستمر واستجابة موثوقة أثناء التركيز مع شفافية كاملة.",
            denialImpactAr = "صلاحية تلقائية على مستوى النظام؛ تعتمد على بقاء إشعار التطبيق مفعّلاً ومستويات توفير الطاقة.",
            instructionsAr = listOf(
                "صلاحية تُمنح تلقائياً عند التثبيت ولا تطلب إذناً منبثقاً.",
                "يُوصى بإبقاء إشعارات التطبيق مفعّلة ليظهر إشعار الحالة الصامت أثناء الجلسة."
            ),
            dependentFeaturesAr = listOf("خدمة حراسة سكينة", "بطاقة واذكروا الله العائمة"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.INSTALL_TIME_SYSTEM,
            androidPermissionName = Manifest.permission.FOREGROUND_SERVICE
        ),
        PermissionSpec(
            id = PermissionId.POST_NOTIFICATIONS,
            section = PermissionSection.CONTINUITY_SCHEDULING,
            nameAr = "إذن الإشعارات",
            shortDescriptionAr = "عرض تنبيهات الصلاة والأذكار والأدوية والمواعيد وحالة سكينة.",
            whyNeededAr = "يتطلب أندرويد 13 فأحدث موافقة صريحة لعرض الإشعارات على شاشة القفل وشريط الإشعارات.",
            howUsedAr = "تُستخدم الإشعارات حصراً للتنبيهات التي تفعّلها داخل التطبيق (الصلاة، الدواء، المواعيد، المهام، وحالة جلسة سكينة).",
            userBenefitAr = "متابعة مواقيت الصلاة والتذكيرات بوضوح وفي وقتها.",
            denialImpactAr = "لن تظهر إشعارات الأذان أو العدّاد التنازلي الدائم أو إشعارات المهام والدواء.",
            instructionsAr = listOf(
                "اضغط على «منح الصلاحية» لظهور نافذة النظام (أو «فتح الإعدادات» إذا سبق رفضها).",
                "اختر «سماح» لإظهار إشعارات مواقيت."
            ),
            dependentFeaturesAr = listOf("إشعارات الصلوات الخمس", "العدّاد الدائم للصلاة", "تذكيرات الدواء والمهام"),
            isEssential = true,
            mechanism = PermissionGrantMechanism.RUNTIME_DIALOG,
            minApiLevel = Build.VERSION_CODES.TIRAMISU,
            androidPermissionName = Manifest.permission.POST_NOTIFICATIONS
        ),

        // ==================== 3. صلاحيات المزايا الإضافية ====================
        PermissionSpec(
            id = PermissionId.LOCATION,
            section = PermissionSection.ADDITIONAL_FEATURES,
            nameAr = "الموقع الجغرافي (اختياري)",
            shortDescriptionAr = "تحديد المدينة تلقائياً لحساب مواقيت الصلاة بدقة.",
            whyNeededAr = "يُستخدم فقط عند طلبك اكتشاف مدينتك تلقائياً عبر GPS أو تفعيل التحديث الذكي للمدينة.",
            howUsedAr = "تُحسب مواقيت الصلاة محلياً على الجهاز دون إرسال إحداثياتك إلى أي سحابة أو خادم خارجي. يمكنك دائماً اختيار المدينة يدوياً بدون هذا الإذن.",
            userBenefitAr = "ضبط سريع ودقيق لمواقيت الصلاة عند السفر أو الإعداد الأول.",
            denialImpactAr = "لا يتأثر التطبيق؛ يمكنك البحث عن مدينتك يدوياً من قاعدة البيانات المدمجة دون إنترنت أو موقع.",
            instructionsAr = listOf(
                "اضغط على «منح الصلاحية» واختر «أثناء استخدام التطبيق».",
                "إذا رفضت مسبقاً يمكنك فتح إعدادات التطبيق وتفعيل الموقع يدوياً."
            ),
            dependentFeaturesAr = listOf("تحديد المدينة تلقائياً", "التحديث الذكي لموقع الصلاة"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.RUNTIME_DIALOG,
            androidPermissionName = Manifest.permission.ACCESS_FINE_LOCATION
        ),
        PermissionSpec(
            id = PermissionId.PACKAGE_VISIBILITY,
            section = PermissionSection.ADDITIONAL_FEATURES,
            nameAr = "عرض قائمة التطبيقات (queries مقلّص)",
            shortDescriptionAr = "اكتشاف التطبيقات المثبتة ذات أيقونة تشغيل لاختيارها في سكينة.",
            whyNeededAr = "لإتاحة اختيار التطبيقات التي تريد حظرها أو تحديد حدها اليومي في سكينة.",
            howUsedAr = "بدلاً من طلب QUERY_ALL_PACKAGES الواسع، يستخدم التطبيق تصريح <queries> محدوداً لنية MAIN/LAUNCHER فقط امتثالاً لسياسات Google Play.",
            userBenefitAr = "خصوصية أعلى مع ظهور جميع التطبيقات القابلة للتشغيل لاختيارها.",
            denialImpactAr = "لا يحتاج إذناً من المستخدم؛ بعض تطبيقات النظام المخفية بدون أيقونة تشغيل قد لا تظهر في القائمة.",
            instructionsAr = listOf(
                "لا يتطلب أي إجراء منك — يعمل تلقائياً بأقل قدر ممكن من الصلاحيات."
            ),
            dependentFeaturesAr = listOf("قائمة اختيار التطبيقات في سكينة"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.NOT_REQUIRED_SAF_OR_QUERIES
        ),
        PermissionSpec(
            id = PermissionId.FILE_ACCESS,
            section = PermissionSection.ADDITIONAL_FEATURES,
            nameAr = "اختيار الملفات والأصوات (SAF)",
            shortDescriptionAr = "استخدام منتقي ملفات النظام للنسخ الاحتياطي واستيراد الأصوات دون إذن تخزين واسع.",
            whyNeededAr = "لحفظ واستعادة النسخ الاحتياطية المحلية واستيراد ملفات الصوت والمرفقات بأمان.",
            howUsedAr = "يعتمد التطبيق حصراً على Storage Access Framework (SAF) ومنتقي الوسائط الرسمي، ولا يطلب صلاحيات قراءة كل التخزين أو الصور.",
            userBenefitAr = "وصول حصري للملف الذي تختاره أنت فقط مع حماية كاملة لباقي ملفاتك.",
            denialImpactAr = "لا يحتاج إذناً دائماً مسبقاً؛ يفتح النظام منتقي الملفات فقط عند ضغطك على استيراد أو نسخ احتياطي.",
            instructionsAr = listOf(
                "لا يتطلب تفعيل أي إذن من الإعدادات.",
                "عند استيراد صوت أو إنشاء نسخة احتياطية اختر الملف المطلوب من منتقي النظام."
            ),
            dependentFeaturesAr = listOf("النسخ الاحتياطي والاستعادة", "استيراد نغمات الأذان والتنبيه"),
            isEssential = false,
            mechanism = PermissionGrantMechanism.NOT_REQUIRED_SAF_OR_QUERIES
        )
    )

    fun spec(id: PermissionId): PermissionSpec = allSpecs.first { it.id == id }
    fun bySection(section: PermissionSection): List<PermissionSpec> = allSpecs.filter { it.section == section }
}

/**
 * Centralized real-time permission status checker, revocation detector, and settings navigator.
 * Never assumes manifest declaration equals granted.
 */
object PermissionManager {
    private const val PREFS_NAME = "mawaqeet_permission_state"
    private const val KEY_LAST_GRANTED_PREFIX = "was_granted_"

    fun isApplicable(
        spec: PermissionSpec,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): Boolean = apiLevel >= spec.minApiLevel

    fun checkApplicable(
        context: Context,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): List<PermissionStatusEntry> =
        PermissionCatalog.allSpecs
            .filter { isApplicable(it, apiLevel) }
            .map { check(context, it.id, apiLevel) }

    fun checkAll(
        context: Context,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): List<PermissionStatusEntry> = PermissionCatalog.allSpecs.map { check(context, it.id, apiLevel) }

    fun check(
        context: Context,
        id: PermissionId,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): PermissionStatusEntry {
        val spec = PermissionCatalog.spec(id)
        if (apiLevel < spec.minApiLevel) {
            return PermissionStatusEntry(
                spec = spec,
                state = PermissionState.UNAVAILABLE,
                statusDetailAr = "لا يتطلب هذا الإصدار من أندرويد (API $apiLevel) منح هذه الصلاحية."
            )
        }
        return when (id) {
            PermissionId.DEVICE_ADMIN -> {
                val active = SakinahDeviceAdminReceiver.isActive(context)
                PermissionStatusEntry(
                    spec,
                    if (active) PermissionState.GRANTED else PermissionState.DENIED,
                    if (active) "مفعّل لقفل الشاشة الفوري الاختياري (لا يمنع إلغاء التثبيت)." else "غير مفعّل — اختياري."
                )
            }
            PermissionId.OVERLAY -> {
                val ok = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "مسموح بالظهور فوق التطبيقات." else "غير مسموح — قد تضعف حماية تقسيم الشاشة."
                )
            }
            PermissionId.USAGE_ACCESS -> {
                val ok = SakinahPermissionHelper.hasUsageStatsPermission(context)
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "الوصول لبيانات الاستخدام مفعّل." else "غير مفعّل — الحدود اليومية متوقفة."
                )
            }
            PermissionId.ACCESSIBILITY -> {
                val ok = SakinahPermissionHelper.isAccessibilityServiceEnabled(context)
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "الخدمة مفعّلة في إعدادات النظام." else "غير مفعّلة — قفل المواقع الإلكترونية معطّل."
                )
            }
            PermissionId.BATTERY_OPTIMIZATION -> {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val ignoring = runCatching { pm?.isIgnoringBatteryOptimizations(context.packageName) == true }.getOrDefault(false)
                PermissionStatusEntry(
                    spec,
                    if (ignoring) PermissionState.GRANTED else PermissionState.NEEDS_REVIEW,
                    if (ignoring) "مستثنى من تحسين البطارية (لا يضمن منع كل قيود المصنّعين)." else "تحسين البطارية نشط — يُنصح بمراجعته لتحسين الاستمرارية."
                )
            }
            PermissionId.EXACT_ALARM -> {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val ok = if (apiLevel >= Build.VERSION_CODES.S) {
                    runCatching { am?.canScheduleExactAlarms() == true }.getOrDefault(false)
                } else true
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "مسموح بالجدولة الدقيقة للتنبيهات." else "غير مفعّل — قد تتأخر أذانات الصلاة والأدوية."
                )
            }
            PermissionId.BOOT_COMPLETED -> PermissionStatusEntry(
                spec,
                PermissionState.GRANTED,
                "ممنوحة تلقائياً من النظام (تُستكمل الاستعادة بعد فتح القفل عقب Direct Boot)."
            )
            PermissionId.FOREGROUND_SERVICE -> PermissionStatusEntry(
                spec,
                PermissionState.GRANTED,
                "ممنوحة تلقائياً من النظام (specialUse مع إشعار صامت أثناء الجلسة فقط)."
            )
            PermissionId.POST_NOTIFICATIONS -> {
                val ok = if (apiLevel >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else true
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "الإشعارات مسموحة." else "الإشعارات معطّلة — لن تظهر تنبيهات الصلاة والمواعيد."
                )
            }
            PermissionId.LOCATION -> {
                val ok = SakinahPermissionHelper.hasForegroundLocation(context)
                PermissionStatusEntry(
                    spec,
                    if (ok) PermissionState.GRANTED else PermissionState.DENIED,
                    if (ok) "الموقع أثناء الاستخدام مسموح." else "غير مفعّل — يمكنك اختيار المدينة يدوياً بدون موقع."
                )
            }
            PermissionId.PACKAGE_VISIBILITY -> PermissionStatusEntry(
                spec,
                PermissionState.GRANTED,
                "مفعّل عبر تصريح <queries> محدود دون QUERY_ALL_PACKAGES."
            )
            PermissionId.FILE_ACCESS -> PermissionStatusEntry(
                spec,
                PermissionState.GRANTED,
                "يعمل عبر منتقي ملفات النظام (SAF) دون إذن تخزين واسع."
            )
        }
    }

    /**
     * Checks whether the permissions required for the selected Sakinah session configuration are ready.
     * Never requests unrelated permissions (e.g., Location is never included here).
     */
    fun checkForSakinahSession(
        context: Context,
        restrictionScope: String,
        enableAppBlocking: Boolean,
        enableWebsiteBlocking: Boolean,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): SakinahSessionPermissionCheck {
        val isFullPhone = restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE
        val requiredIds = linkedSetOf<PermissionId>()
        val optionalIds = linkedSetOf<PermissionId>()

        if (isFullPhone) {
            requiredIds += PermissionId.ACCESSIBILITY
            requiredIds += PermissionId.OVERLAY
            optionalIds += PermissionId.DEVICE_ADMIN
        } else {
            if (enableAppBlocking) {
                requiredIds += PermissionId.USAGE_ACCESS
                optionalIds += PermissionId.ACCESSIBILITY
                optionalIds += PermissionId.OVERLAY
            }
            if (enableWebsiteBlocking) {
                requiredIds += PermissionId.ACCESSIBILITY
                optionalIds += PermissionId.OVERLAY
            }
        }
        optionalIds += PermissionId.POST_NOTIFICATIONS
        optionalIds += PermissionId.BATTERY_OPTIMIZATION
        optionalIds.removeAll(requiredIds)

        return SakinahSessionPermissionCheck(
            requiredEntries = requiredIds.map { check(context, it, apiLevel) },
            optionalEntries = optionalIds.map { check(context, it, apiLevel) }
        )
    }

    /**
     * Detects permissions that were previously observed as GRANTED and are now revoked.
     * Persists the latest snapshot cleanly so repeated ON_RESUME calls do not nag forever.
     */
    fun detectAndRecordRevocations(
        context: Context,
        apiLevel: Int = Build.VERSION.SDK_INT
    ): List<RevokedPermissionNotice> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val revoked = mutableListOf<RevokedPermissionNotice>()
        val trackedIds = listOf(
            PermissionId.DEVICE_ADMIN,
            PermissionId.OVERLAY,
            PermissionId.USAGE_ACCESS,
            PermissionId.ACCESSIBILITY,
            PermissionId.EXACT_ALARM,
            PermissionId.POST_NOTIFICATIONS,
            PermissionId.LOCATION
        )
        trackedIds.forEach { id ->
            val entry = check(context, id, apiLevel)
            val key = KEY_LAST_GRANTED_PREFIX + id.name
            val wasGranted = prefs.getBoolean(key, false)
            val nowGranted = entry.state == PermissionState.GRANTED
            if (wasGranted && !nowGranted && entry.state != PermissionState.UNAVAILABLE) {
                revoked += RevokedPermissionNotice(
                    id = id,
                    nameAr = entry.spec.nameAr,
                    impactAr = entry.spec.denialImpactAr
                )
            }
            editor.putBoolean(key, nowGranted)
        }
        editor.apply()
        return revoked
    }

    fun openSettingsFor(context: Context, id: PermissionId): Boolean {
        SystemIntentGuard.suppressNextRelock()
        val activity = context.findActivity()
        val launchCtx = activity ?: context
        val pkgUri = Uri.parse("package:${context.packageName}")

        if (id == PermissionId.DEVICE_ADMIN) {
            return SakinahDeviceAdminReceiver.launchActivation(launchCtx).isSuccess
        }

        val intent: Intent = when (id) {
            PermissionId.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)
            PermissionId.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            PermissionId.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            PermissionId.BATTERY_OPTIMIZATION -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            PermissionId.EXACT_ALARM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
            }
            PermissionId.POST_NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            PermissionId.DEVICE_ADMIN,
            PermissionId.LOCATION,
            PermissionId.BOOT_COMPLETED,
            PermissionId.FOREGROUND_SERVICE,
            PermissionId.PACKAGE_VISIBILITY,
            PermissionId.FILE_ACCESS -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
        }.apply {
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            launchCtx.startActivity(intent)
            true
        } catch (e: Exception) {
            android.util.Log.e("PermissionManager", "Failed launching settings for $id (action=${intent.action})", e)
            try {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
                    if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                launchCtx.startActivity(fallback)
                true
            } catch (fallbackError: Exception) {
                android.util.Log.e("PermissionManager", "Fallback app details launch failed for $id", fallbackError)
                false
            }
        }
    }
}
