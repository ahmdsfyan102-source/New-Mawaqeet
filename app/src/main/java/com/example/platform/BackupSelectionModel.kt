package com.example.platform

import org.json.JSONArray
import org.json.JSONObject

enum class BackupCategoryId(
    val key: String,
    val titleAr: String,
    val descriptionAr: String,
    val tables: List<String>,
    val dependsOn: List<String> = emptyList()
) {
    PRAYERS(
        key = "PRAYERS",
        titleAr = "الصلاة والعبادات",
        descriptionAr = "إعدادات الصلوات، التنبيهات، ومتابعة السنن الرواتب",
        tables = listOf("prayer_configs", "prayer_notifications", "sunnah_rawatib_progress")
    ),
    ADHKAR_TASBEEH(
        key = "ADHKAR_TASBEEH",
        titleAr = "الأذكار والتسبيح",
        descriptionAr = "جميع الأذكار والمسبحات المخصصة والتقدم",
        tables = listOf("dhikr_items", "tasbeeh_items")
    ),
    CALENDAR(
        key = "CALENDAR",
        titleAr = "التقويم والمواعيد",
        descriptionAr = "المواعيد، الكتل الزمنية، التصنيفات، وسلاسل التكرار",
        tables = listOf("time_block_categories", "calendar_events")
    ),
    TASKS(
        key = "TASKS",
        titleAr = "المهام والمشاريع",
        descriptionAr = "المهام، المجلدات، التصنيفات، المشاريع، السجل، واللقطات",
        tables = listOf(
            "task_folders", "task_categories", "task_projects",
            "tasks", "task_category_cross_ref", "task_history", "task_completion_snapshots"
        )
    ),
    NOTES(
        key = "NOTES",
        titleAr = "الملاحظات والمرفقات",
        descriptionAr = "الملاحظات النصية والجداول والرسومات والمجلدات والوسوم والصور",
        tables = listOf(
            "note_folders", "note_labels", "notes",
            "note_folder_cross_ref", "note_label_cross_ref", "note_attachments", "widget_note_pins"
        )
    ),
    OCCASIONS(
        key = "OCCASIONS",
        titleAr = "المناسبات وبلّغوا",
        descriptionAr = "المناسبات مع صورها ومرفقاتها وبطاقات بلّغوا",
        tables = listOf("occasions", "occasion_attachments", "ballighoo_items")
    ),
    MEDICATION(
        key = "MEDICATION",
        titleAr = "الأدوية والتذكيرات",
        descriptionAr = "الأشخاص، الأدوية، التذكيرات المخصصة، وسجل الجرعات",
        tables = listOf("medication_people", "medications", "medication_doses", "medication_reminders")
    ),
    FINANCIAL(
        key = "FINANCIAL",
        titleAr = "الالتزامات المالية",
        descriptionAr = "الالتزامات، الأقساط، وسجل المدفوعات",
        tables = listOf("financial_obligations", "financial_installments", "financial_payments")
    ),
    STUDY(
        key = "STUDY",
        titleAr = "الدراسة والاختبارات",
        descriptionAr = "المواد، الاختبارات، الواجبات، المشاريع، والإحصائيات",
        tables = listOf("study_subjects", "study_items", "study_subject_cross_ref", "study_stat_history", "study_events")
    ),
    TRIPS(
        key = "TRIPS",
        titleAr = "الرحلات والسفر",
        descriptionAr = "الرحلات، المحطات، الحجوزات، المسافرين، المهام التحضيرية، والمرفقات",
        tables = listOf(
            "trips", "trip_stops", "trip_bookings", "trip_travelers",
            "trip_attachments", "trip_reminders", "trip_prep_tasks"
        )
    ),
    SAKINAH(
        key = "SAKINAH",
        titleAr = "سكينة والتركيز",
        descriptionAr = "القوائم، الإعدادات المسبقة، الجداول، الجلسات، والمواقع والحدود اليومية",
        tables = listOf(
            "sakinah_app_lists", "sakinah_presets", "sakinah_schedules",
            "sakinah_active_sessions", "sakinah_blocked_websites", "sakinah_daily_limits"
        )
    ),
    NOTIFICATIONS_SOUNDS(
        key = "NOTIFICATIONS_SOUNDS",
        titleAr = "الإشعارات والأصوات المخصصة",
        descriptionAr = "مجموعات الإشعارات، ساعات الهدوء، وملفات الأصوات المضافة",
        tables = listOf("notification_groups", "quiet_hours_periods", "custom_sounds")
    ),
    SETTINGS(
        key = "SETTINGS",
        titleAr = "الإعدادات والمظهر",
        descriptionAr = "المظهر، الخطوط، التوقيت، الويدجات والإعدادات العامة",
        tables = listOf("app_settings")
    );

    companion object {
        val allTablesOrdered: List<String> = entries.flatMap { it.tables }.distinct()

        fun fromKey(raw: String?): BackupCategoryId? =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) }

        fun categoryForTable(table: String): BackupCategoryId? =
            entries.firstOrNull { table in it.tables }

        fun defaultAllSelection(): Set<BackupCategoryId> = entries.toSet()

        fun tablesForCategories(selected: Set<BackupCategoryId>): Set<String> =
            selected.flatMap { it.tables }.toSet()

        fun serializeSelection(selected: Set<BackupCategoryId>): String {
            val arr = JSONArray()
            selected.forEach { arr.put(it.key) }
            return arr.toString()
        }

        fun parseSelection(json: String?): Set<BackupCategoryId> {
            if (json.isNullOrBlank()) return defaultAllSelection()
            return runCatching {
                val arr = JSONArray(json)
                val out = mutableSetOf<BackupCategoryId>()
                if (arr.length() == 0) return emptySet()
                for (i in 0 until arr.length()) {
                    fromKey(arr.optString(i))?.let { out.add(it) }
                }
                if (out.isEmpty()) defaultAllSelection() else out
            }.getOrDefault(defaultAllSelection())
        }

        /** Returns human-readable Arabic disclosures about cross-module dependencies. */
        fun resolveDependencyDisclosures(selected: Set<BackupCategoryId>): List<String> {
            val notes = mutableListOf<String>()
            if (BackupCategoryId.NOTES in selected) {
                notes.add("تتضمن الملاحظات تلقائياً مجلداتها ووسومها ومرفقاتها الصورية.")
            }
            if (BackupCategoryId.TRIPS in selected) {
                notes.add("تتضمن الرحلات تلقائياً المحطات والحجوزات والمسافرين والمهام التحضيرية والمرفقات.")
            }
            if (BackupCategoryId.MEDICATION in selected) {
                notes.add("تتضمن الأدوية تلقائياً الأشخاص المرتبطين وسجل الجرعات والتذكيرات.")
            }
            if (BackupCategoryId.FINANCIAL in selected) {
                notes.add("تتضمن الالتزامات المالية الأقساط وسجل المدفوعات للحفاظ على دقة الأرصدة.")
            }
            if ((BackupCategoryId.TASKS in selected || BackupCategoryId.CALENDAR in selected || BackupCategoryId.SAKINAH in selected) &&
                BackupCategoryId.NOTIFICATIONS_SOUNDS !in selected
            ) {
                notes.add("تنبيه: لم يتم تحديد «الإشعارات والأصوات المخصصة»؛ قد تعود التنبيهات ذات النغمات المخصصة للنغمة الافتراضية.")
            }
            if (BackupCategoryId.NOTES in selected && BackupCategoryId.SETTINGS !in selected) {
                notes.add("ملاحظة: إعدادات المظهر والخطوط محفوظة ضمن فئة «الإعدادات والمظهر».")
            }
            return notes
        }
    }
}

enum class ConflictResolutionPolicy(val key: String, val labelAr: String) {
    KEEP_EXISTING("KEEP_EXISTING", "الإبقاء على الحالي"),
    USE_IMPORTED("USE_IMPORTED", "اعتماد المستورد"),
    KEEP_NEWEST("KEEP_NEWEST", "اعتماد الأحدث"),
    KEEP_BOTH("KEEP_BOTH", "الاحتفاظ بالاثنين");

    companion object {
        fun fromKey(raw: String?): ConflictResolutionPolicy =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: KEEP_NEWEST
    }
}

data class BackupConflictItem(
    val id: String,
    val tableName: String,
    val categoryId: BackupCategoryId,
    val displayTitle: String,
    val existingSummary: String,
    val importedSummary: String,
    val existingUpdatedAtMillis: Long,
    val importedUpdatedAtMillis: Long,
    val suggestedPolicy: ConflictResolutionPolicy = ConflictResolutionPolicy.KEEP_NEWEST
)

data class BackupOperationReport(
    val mode: String, // REPLACE | MERGE
    val insertedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val duplicatedCount: Int,
    val conflictResolvedCount: Int,
    val attachmentsRestored: Int,
    val categoriesProcessed: Set<BackupCategoryId>,
    val checkpointId: Long? = null,
    val notes: List<String> = emptyList()
) {
    val totalProcessed: Int get() = insertedCount + updatedCount + skippedCount + duplicatedCount

    fun toArabicSummary(): String = buildString {
        append(if (mode == "REPLACE") "اكتمل الاستبدال النطاقي بنجاح" else "اكتمل الدمج الذكي بنجاح")
        append(" • جديد: $insertedCount")
        if (updatedCount > 0) append(" • محدّث: $updatedCount")
        if (skippedCount > 0) append(" • متجاوز/مكرر: $skippedCount")
        if (duplicatedCount > 0) append(" • نسخة ثانية: $duplicatedCount")
        if (attachmentsRestored > 0) append(" • مرفقات: $attachmentsRestored")
        if (checkpointId != null) append(" • نقطة استرجاع #$checkpointId")
    }
}

/**
 * Deterministic foreign-key parent-to-child remap specification for safe Merge mode.
 * Each entry maps (childTable, childFkColumn) -> parentTable so newly inserted parent IDs
 * propagate accurately to child rows and cross-reference join tables.
 */
object BackupForeignKeys {
    val tableParents: Map<String, List<Pair<String, String>>> = mapOf(
        "tasks" to listOf(
            "folderId" to "task_folders",
            "projectId" to "task_projects",
            "parentTaskId" to "tasks"
        ),
        "task_category_cross_ref" to listOf(
            "taskId" to "tasks",
            "categoryId" to "task_categories"
        ),
        "task_history" to listOf("taskId" to "tasks"),
        "note_folders" to listOf("parentFolderId" to "note_folders"),
        "note_folder_cross_ref" to listOf(
            "noteId" to "notes",
            "folderId" to "note_folders"
        ),
        "note_label_cross_ref" to listOf(
            "noteId" to "notes",
            "labelId" to "note_labels"
        ),
        "note_attachments" to listOf("noteId" to "notes"),
        "widget_note_pins" to listOf("noteId" to "notes"),
        "occasion_attachments" to listOf("occasionId" to "occasions"),
        "medication_doses" to listOf("medicationId" to "medications"),
        "medication_reminders" to listOf("medicationId" to "medications"),
        "financial_installments" to listOf("obligationId" to "financial_obligations"),
        "financial_payments" to listOf("obligationId" to "financial_obligations"),
        "study_subject_cross_ref" to listOf(
            "itemId" to "study_items",
            "subjectId" to "study_subjects"
        ),
        "trip_stops" to listOf("tripId" to "trips"),
        "trip_bookings" to listOf("tripId" to "trips"),
        "trip_travelers" to listOf("tripId" to "trips"),
        "trip_attachments" to listOf("tripId" to "trips"),
        "trip_reminders" to listOf("tripId" to "trips"),
        "trip_prep_tasks" to listOf("tripId" to "trips"),
        "calendar_events" to listOf("categoryId" to "time_block_categories")
    )

    val autoIncrementPrimaryKeyTables: Set<String> = setOf(
        "prayer_notifications", "custom_sounds", "dhikr_items", "tasbeeh_items",
        "time_block_categories", "calendar_events", "tasks", "task_folders",
        "task_categories", "task_projects", "task_history", "notes",
        "note_folders", "note_labels", "note_attachments", "occasions",
        "occasion_attachments", "ballighoo_items", "medication_people",
        "medications", "medication_doses", "medication_reminders",
        "financial_obligations", "financial_installments", "financial_payments",
        "study_subjects", "study_items", "study_stat_history", "study_events",
        "trips", "trip_stops", "trip_bookings", "trip_travelers",
        "trip_attachments", "trip_reminders", "trip_prep_tasks",
        "sakinah_presets", "sakinah_schedules", "sakinah_active_sessions",
        "sakinah_blocked_websites", "sakinah_daily_limits", "notification_groups",
        "quiet_hours_periods"
    )
}
