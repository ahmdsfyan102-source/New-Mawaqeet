package com.example.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.GeoNamesStore
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
import com.example.data.local.NoteEntity
import com.example.data.local.TasbeehEntity
import com.example.data.local.TaskEntity
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.HighContrastDarkCard
import com.example.ui.theme.HighContrastDarkText
import com.example.ui.theme.HighContrastLightCard
import com.example.ui.theme.HighContrastLightText
import com.example.ui.theme.MutedGoldTextDay
import com.example.ui.theme.NightCard
import com.example.ui.theme.NightGoldText
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.WarmIvoryCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

private data class InteractiveWidgetPalette(
    val bgBitmap: Bitmap,
    val primaryText: Int,
    val secondaryText: Int,
    val accentText: Int,
    val textScale: Float = 1f
)

private object InteractiveWidgetStyle {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun resolvePalette(
        context: Context,
        settings: AppSettingsEntity,
        widgetOptions: Bundle? = null,
        defaultWidthDp: Int = 220,
        defaultHeightDp: Int = 140
    ): InteractiveWidgetPalette {
        val isDark = when (ThemeMode.fromKey(settings.themeMode, settings.isDarkMode)) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val highContrast = settings.highContrast
        val defaultBgRgb = when {
            highContrast && isDark -> HighContrastDarkCard.toArgb()
            highContrast && !isDark -> HighContrastLightCard.toArgb()
            isDark -> NightCard.toArgb()
            else -> WarmIvoryCard.toArgb()
        }
        val bgRgb = if (highContrast || settings.widgetBgColorHex.isBlank()) {
            defaultBgRgb
        } else {
            val cleaned = settings.widgetBgColorHex.trim().removePrefix("#")
            runCatching {
                if (cleaned.length == 6 || cleaned.length == 8) Color.parseColor("#$cleaned") else defaultBgRgb
            }.getOrDefault(defaultBgRgb)
        }
        val surfaceCompose = androidx.compose.ui.graphics.Color(bgRgb)
        val surfaceIsDark = ContrastUtils.relativeLuminance(surfaceCompose) < 0.35
        val rawAccent = if (settings.widgetAccentKey == "IDENTITY") {
            if (surfaceIsDark) NightGoldText else MutedGoldTextDay
        } else {
            com.example.ui.theme.accentColorByKey(settings.widgetAccentKey).resolve(surfaceIsDark)
        }
        val minRatio = if (highContrast) 7.0 else 4.5
        val accent = ContrastUtils.ensureReadableText(rawAccent, surfaceCompose, surfaceIsDark, minRatio).toArgb()
        val primary = ContrastUtils.onColor(
            surfaceCompose,
            darkText = if (highContrast) HighContrastLightText else androidx.compose.ui.graphics.Color(0xFF2B130C),
            lightText = if (highContrast) HighContrastDarkText else androidx.compose.ui.graphics.Color(0xFFF5EEE5)
        ).toArgb()
        val secondary = if (surfaceIsDark) Color.argb(225, 232, 220, 206) else Color.argb(215, 72, 54, 42)
        val alpha = (settings.widgetTransparency.coerceIn(0.45f, 1f) * 255).toInt()
        val dims = WidgetSurfaceRenderer.resolveDimensionsDp(context, widgetOptions, defaultWidthDp, defaultHeightDp)
        val textScale = WidgetSurfaceRenderer.computeTextScale(dims, defaultWidthDp, defaultHeightDp)
        val rounded = WidgetSurfaceRenderer.drawRoundedBackground(
            widthDp = dims.widthDp,
            heightDp = dims.heightDp,
            density = context.resources.displayMetrics.density,
            cornerRadiusDp = settings.cornerRadiusDp.coerceIn(12f, 28f),
            fillColor = Color.argb(alpha, Color.red(bgRgb), Color.green(bgRgb), Color.blue(bgRgb)),
            borderColor = Color.argb(if (surfaceIsDark) 130 else 80, Color.red(accent), Color.green(accent), Color.blue(accent)),
            strokeWidthDp = if (highContrast) 1.8f else 1.2f
        )
        return InteractiveWidgetPalette(
            bgBitmap = rounded,
            primaryText = primary,
            secondaryText = secondary,
            accentText = accent,
            textScale = textScale
        )
    }

    fun openRouteIntent(context: Context, route: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = "com.mawaqeet.app.ACTION_OPEN_$route"
            data = Uri.parse("mawaqeet://widget/$route/$requestCode")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, route)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

// =====================================================================
// 1. INTERACTIVE TASKS WIDGET
// =====================================================================
class MawaqeetTasksWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        InteractiveWidgetStyle.scope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_COMPLETE_TASK -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
                if (taskId > 0L) {
                    val pending = goAsync()
                    InteractiveWidgetStyle.scope.launch {
                        try {
                            toggleTaskAndRefresh(context, taskId)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            ACTION_ITEM_CLICK -> {
                val actionType = intent.getStringExtra(EXTRA_ACTION_TYPE)
                if (actionType == "TOGGLE") {
                    val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
                    if (taskId > 0L) {
                        val pending = goAsync()
                        InteractiveWidgetStyle.scope.launch {
                            try {
                                toggleTaskAndRefresh(context, taskId)
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                } else {
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        action = "com.mawaqeet.app.ACTION_OPEN_tasks"
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "tasks")
                    }
                    runCatching { context.startActivity(openIntent) }
                }
            }
            ACTION_REFRESH, Intent.ACTION_DATE_CHANGED -> {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasksWidget::class.java))
                if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
            }
        }
    }

    companion object {
        const val ACTION_COMPLETE_TASK = "com.mawaqeet.app.ACTION_WIDGET_COMPLETE_TASK"
        const val ACTION_ITEM_CLICK = "com.mawaqeet.app.ACTION_WIDGET_TASK_ITEM_CLICK"
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_WIDGET_REFRESH_TASKS"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_ACTION_TYPE = "extra_action_type"

        /** Filter tasks belonging to [todayIso], keeping completed items visible until end of day. */
        fun filterTodayTasks(tasks: List<TaskEntity>, todayIso: String): List<TaskEntity> {
            return tasks
                .filter {
                    it.trashDeletedAtMillis == null &&
                        it.status != "CANCELLED" &&
                        it.dueDateIso == todayIso
                }
                .sortedWith(
                    compareBy<TaskEntity>(
                        { it.isCompleted },
                        { !it.hasTime },
                        { it.dueTimeHour ?: 99 },
                        { it.dueTimeMinute ?: 99 },
                        { it.sortOrder },
                        { it.id }
                    )
                )
        }

        suspend fun completeTaskAndRefresh(context: Context, taskId: Long): Boolean {
            return toggleTaskAndRefresh(context, taskId)
        }

        suspend fun toggleTaskAndRefresh(context: Context, taskId: Long): Boolean {
            val appContext = context.applicationContext
            val db = MawaqeetDatabase.getInstance(appContext)
            val task = db.tasksExtendedDao().getTaskByIdOnce(taskId) ?: return false
            if (task.trashDeletedAtMillis != null) return false
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val extRepo = MawaqeetExtendedRepository(db, GeoNamesStore(appContext))
            val markCompleted = !task.isCompleted
            val affectedIds = extRepo.toggleTaskCompletionWithSnapshot(taskId, markCompleted)
            val scheduler = ReminderScheduler(appContext)
            val allActive = db.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
            affectedIds.forEach { tid ->
                val t = allActive[tid]
                runCatching {
                    if (t == null || t.isCompleted) ReminderReconciler.cancelTask(scheduler, tid)
                    else ReminderReconciler.scheduleTask(scheduler, t, settings.timeZoneId)
                }
            }
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasksWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
            return affectedIds.isNotEmpty()
        }

        fun buildRemoteViews(
            context: Context,
            settings: AppSettingsEntity,
            tasks: List<TaskEntity>,
            todayIso: String = MawaqeetRepository.todayIso(settings.timeZoneId),
            widgetOptions: Bundle? = null,
            appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
        ): RemoteViews {
            val palette = InteractiveWidgetStyle.resolvePalette(context, settings, widgetOptions, 240, 180)
            val rv = RemoteViews(context.packageName, R.layout.widget_tasks)
            rv.setImageViewBitmap(R.id.widget_bg_image, palette.bgBitmap)
            rv.setTextViewText(R.id.widget_tasks_title, "مهام اليوم")
            rv.setTextViewText(R.id.widget_tasks_empty, "لا توجد مهام اليوم")
            rv.setTextColor(R.id.widget_tasks_title, palette.primaryText)
            rv.setTextViewTextSize(R.id.widget_tasks_title, TypedValue.COMPLEX_UNIT_SP, 15f * palette.textScale)
            rv.setTextColor(R.id.widget_tasks_count, palette.accentText)
            rv.setTextViewTextSize(R.id.widget_tasks_count, TypedValue.COMPLEX_UNIT_SP, 13f * palette.textScale)
            rv.setTextColor(R.id.widget_tasks_empty, palette.secondaryText)
            rv.setTextViewTextSize(R.id.widget_tasks_empty, TypedValue.COMPLEX_UNIT_SP, 13f * palette.textScale)

            val todayTasks = filterTodayTasks(tasks, todayIso)
            val remainingCount = todayTasks.count { !it.isCompleted }
            val countLabel = if (todayTasks.isEmpty()) "0" else "$remainingCount/${todayTasks.size}"
            rv.setTextViewText(R.id.widget_tasks_count, countLabel)

            val openTasksPi = InteractiveWidgetStyle.openRouteIntent(context, "tasks", 9201)
            rv.setOnClickPendingIntent(R.id.widget_tasks_root, openTasksPi)
            rv.setOnClickPendingIntent(R.id.widget_tasks_header, openTasksPi)
            rv.setOnClickPendingIntent(R.id.widget_tasks_empty, openTasksPi)

            if (todayTasks.isEmpty()) {
                rv.setViewVisibility(R.id.widget_tasks_empty, View.VISIBLE)
                rv.setViewVisibility(R.id.widget_tasks_listview, View.GONE)
            } else {
                rv.setViewVisibility(R.id.widget_tasks_empty, View.GONE)
                rv.setViewVisibility(R.id.widget_tasks_listview, View.VISIBLE)
                val svcIntent = Intent(context, TasksWidgetRemoteViewsService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                rv.setRemoteAdapter(R.id.widget_tasks_listview, svcIntent)

                val itemTemplateIntent = Intent(context, MawaqeetTasksWidget::class.java).apply {
                    action = ACTION_ITEM_CLICK
                    data = Uri.parse("mawaqeet://widget/tasks/item/$appWidgetId")
                }
                val templateFlags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val itemTemplatePi = PendingIntent.getBroadcast(
                    context,
                    9250 + (appWidgetId and 0xFFF),
                    itemTemplateIntent,
                    templateFlags
                )
                rv.setPendingIntentTemplate(R.id.widget_tasks_listview, itemTemplatePi)
            }
            return rv
        }

        suspend fun updateAllWidgetsSuspend(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasksWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
        }

        private suspend fun updateWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val tasks = runCatching { db.calendarDao().observeTasks().first() }.getOrDefault(emptyList())
            ids.forEach { id ->
                runCatching {
                    val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
                    val rv = buildRemoteViews(context, settings, tasks, widgetOptions = opts, appWidgetId = id)
                    mgr.updateAppWidget(id, rv)
                    @Suppress("DEPRECATION")
                    mgr.notifyAppWidgetViewDataChanged(id, R.id.widget_tasks_listview)
                }.onFailure { Log.e("MawaqeetTasksWidget", "Failed updating widget id=$id", it) }
            }
        }

        fun requestRefresh(context: Context) {
            runCatching {
                val intent = Intent(context, MawaqeetTasksWidget::class.java).apply {
                    action = ACTION_REFRESH
                    setPackage(context.packageName)
                }
                context.sendBroadcast(intent)
            }.onFailure {
                Log.e("MawaqeetTasksWidget", "Failed requesting widget refresh", it)
            }
        }
    }
}

// =====================================================================
// 2. PRIVACY-SAFE PINNED NOTES WIDGET (per appWidgetId)
// =====================================================================
class MawaqeetNotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        InteractiveWidgetStyle.scope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val pending = goAsync()
        InteractiveWidgetStyle.scope.launch {
            try {
                val db = MawaqeetDatabase.getInstance(context.applicationContext)
                appWidgetIds.forEach { id -> db.widgetNotePinDao().deletePin(id) }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetNotesWidget::class.java))
            if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_WIDGET_REFRESH_NOTES"

        fun buildRemoteViews(
            context: Context,
            appWidgetId: Int,
            settings: AppSettingsEntity,
            pinnedNote: NoteEntity?,
            widgetOptions: Bundle? = null
        ): RemoteViews {
            val palette = InteractiveWidgetStyle.resolvePalette(context, settings, widgetOptions, 220, 140)
            val rv = RemoteViews(context.packageName, R.layout.widget_notes)
            rv.setImageViewBitmap(R.id.widget_bg_image, palette.bgBitmap)
            rv.setTextColor(R.id.widget_note_badge, palette.accentText)
            rv.setTextColor(R.id.widget_note_pick_btn, palette.accentText)
            rv.setTextColor(R.id.widget_note_title, palette.primaryText)
            rv.setTextViewTextSize(R.id.widget_note_title, TypedValue.COMPLEX_UNIT_SP, 15f * palette.textScale)
            rv.setTextColor(R.id.widget_note_body, palette.secondaryText)
            rv.setTextViewTextSize(R.id.widget_note_body, TypedValue.COMPLEX_UNIT_SP, 12f * palette.textScale)

            val configIntent = Intent(context, NotesWidgetConfigureActivity::class.java).apply {
                action = "com.mawaqeet.app.ACTION_CONFIGURE_NOTES_WIDGET"
                data = Uri.parse("mawaqeet://widget/notes/config/$appWidgetId")
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val configPi = PendingIntent.getActivity(
                context,
                9500 + (appWidgetId and 0xFFF),
                configIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.widget_note_pick_btn, configPi)

            val openNotesPi = InteractiveWidgetStyle.openRouteIntent(context, "notes", 9400 + (appWidgetId and 0xFFF))

            // Privacy-safe rendering: NEVER show unrelated or locked note content!
            when {
                pinnedNote == null || pinnedNote.trashDeletedAtMillis != null -> {
                    rv.setViewVisibility(R.id.widget_note_body, View.VISIBLE)
                    rv.setViewVisibility(R.id.widget_note_blocks_list, View.GONE)
                    rv.setTextViewText(R.id.widget_note_badge, "الملاحظات المثبتة")
                    rv.setTextViewText(R.id.widget_note_title, "تثبيت ملاحظة")
                    rv.setTextViewText(R.id.widget_note_body, "اضغط لاختيار ملاحظة لعرضها هنا دون كشف أي ملاحظات أخرى.")
                    rv.setOnClickPendingIntent(R.id.widget_notes_root, configPi)
                }
                pinnedNote.isLocked -> {
                    rv.setViewVisibility(R.id.widget_note_body, View.VISIBLE)
                    rv.setViewVisibility(R.id.widget_note_blocks_list, View.GONE)
                    rv.setTextViewText(R.id.widget_note_badge, "ملاحظة مقفلة")
                    rv.setTextViewText(
                        R.id.widget_note_title,
                        if (pinnedNote.lockVisibilityMode == "TITLE_ONLY" || pinnedNote.lockVisibilityMode == "SHOW_TITLE") {
                            pinnedNote.title.ifBlank { "ملاحظة محمية" }
                        } else "ملاحظة محمية"
                    )
                    rv.setTextViewText(R.id.widget_note_body, "افتح التطبيق لإلغاء القفل وعرض المحتوى.")
                    rv.setOnClickPendingIntent(R.id.widget_notes_root, openNotesPi)
                }
                else -> {
                    rv.setViewVisibility(R.id.widget_note_body, View.GONE)
                    rv.setViewVisibility(R.id.widget_note_blocks_list, View.VISIBLE)
                    rv.setTextViewText(R.id.widget_note_badge, "الملاحظات المثبتة")
                    rv.setTextViewText(R.id.widget_note_title, pinnedNote.title.ifBlank { "ملاحظة" })
                    val svcIntent = Intent(context, PinnedNoteRemoteViewsService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    @Suppress("DEPRECATION")
                    rv.setRemoteAdapter(R.id.widget_note_blocks_list, svcIntent)
                    rv.setPendingIntentTemplate(R.id.widget_note_blocks_list, openNotesPi)
                    rv.setOnClickPendingIntent(R.id.widget_notes_root, openNotesPi)
                }
            }
            return rv
        }

        suspend fun updateSingleWidget(context: Context, mgr: AppWidgetManager, appWidgetId: Int) {
            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val pin = runCatching { db.widgetNotePinDao().getPin(appWidgetId) }.getOrNull()
            val note = if (pin != null) {
                runCatching { db.calendarDao().observeNotes().first().firstOrNull { it.id == pin.noteId } }.getOrNull()
            } else null
            val opts = runCatching { mgr.getAppWidgetOptions(appWidgetId) }.getOrNull()
            val rv = buildRemoteViews(context, appWidgetId, settings, note, widgetOptions = opts)
            runCatching {
                mgr.updateAppWidget(appWidgetId, rv)
                if (note != null && !note.isLocked && note.trashDeletedAtMillis == null) {
                    @Suppress("DEPRECATION")
                    mgr.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_note_blocks_list)
                }
            }
        }

        suspend fun updateAllWidgetsSuspend(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetNotesWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
        }

        private suspend fun updateWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            ids.forEach { id -> updateSingleWidget(context, mgr, id) }
        }

        fun requestRefresh(context: Context) {
            runCatching {
                val intent = Intent(context, MawaqeetNotesWidget::class.java).apply {
                    action = ACTION_REFRESH
                    setPackage(context.packageName)
                }
                context.sendBroadcast(intent)
            }.onFailure {
                Log.e("MawaqeetNotesWidget", "Failed requesting widget refresh", it)
            }
        }
    }
}

// =====================================================================
// 3. INTERACTIVE TASBIH WIDGET (with duplicate/update debounce guard)
// =====================================================================
class MawaqeetTasbihWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        InteractiveWidgetStyle.scope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_INCREMENT -> {
                val itemId = intent.getLongExtra(EXTRA_TASBEEH_ID, 0L)
                val nowElapsed = SystemClock.elapsedRealtime()
                val pending = goAsync()
                InteractiveWidgetStyle.scope.launch {
                    try {
                        incrementAndRefresh(context, itemId, nowElapsed)
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_REFRESH -> {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasbihWidget::class.java))
                if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
            }
        }
    }

    companion object {
        const val ACTION_INCREMENT = "com.mawaqeet.app.ACTION_WIDGET_INCREMENT_TASBEEH"
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_WIDGET_REFRESH_TASBEEH"
        const val EXTRA_TASBEEH_ID = "extra_tasbeeh_id"
        private const val DEBOUNCE_MS = 220L
        private val lastIncrementElapsedMs = AtomicLong(0L)

        fun resetDebounceForTests() {
            lastIncrementElapsedMs.set(0L)
        }

        suspend fun incrementAndRefresh(
            context: Context,
            requestedItemId: Long,
            nowElapsedMs: Long = SystemClock.elapsedRealtime()
        ): Boolean {
            // Atomic debounce guard prevents accidental double-increments on rapid duplicate broadcasts
            val prev = lastIncrementElapsedMs.get()
            if (prev > 0L && nowElapsedMs >= prev && nowElapsedMs - prev < DEBOUNCE_MS) return false
            if (!lastIncrementElapsedMs.compareAndSet(prev, nowElapsedMs)) return false

            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val all = db.tasbeehDao().observeAll().first()
            val targetItem = all.firstOrNull { it.id == requestedItemId } ?: all.firstOrNull()
                ?: return false

            val nextCountRaw = targetItem.currentCount + 1
            val updated = if (targetItem.targetCount > 0 && nextCountRaw >= targetItem.targetCount) {
                targetItem.copy(
                    currentCount = 0,
                    completedRounds = targetItem.completedRounds + 1
                )
            } else {
                targetItem.copy(currentCount = nextCountRaw)
            }
            db.tasbeehDao().update(updated)

            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasbihWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
            return true
        }

        fun buildRemoteViews(
            context: Context,
            settings: AppSettingsEntity,
            item: TasbeehEntity?,
            widgetOptions: Bundle? = null
        ): RemoteViews {
            val palette = InteractiveWidgetStyle.resolvePalette(context, settings, widgetOptions, 200, 120)
            val rv = RemoteViews(context.packageName, R.layout.widget_tasbih)
            rv.setImageViewBitmap(R.id.widget_bg_image, palette.bgBitmap)
            rv.setTextColor(R.id.widget_tasbih_dhikr, palette.accentText)
            rv.setTextViewTextSize(R.id.widget_tasbih_dhikr, TypedValue.COMPLEX_UNIT_SP, 13f * palette.textScale)
            rv.setTextColor(R.id.widget_tasbih_count, palette.primaryText)
            rv.setTextViewTextSize(R.id.widget_tasbih_count, TypedValue.COMPLEX_UNIT_SP, 30f * palette.textScale)
            rv.setTextColor(R.id.widget_tasbih_meta, palette.secondaryText)
            rv.setTextViewTextSize(R.id.widget_tasbih_meta, TypedValue.COMPLEX_UNIT_SP, 11f * palette.textScale)
            rv.setTextColor(R.id.widget_tasbih_inc_btn, palette.primaryText)
            rv.setTextViewTextSize(R.id.widget_tasbih_inc_btn, TypedValue.COMPLEX_UNIT_SP, 14f * palette.textScale)

            val openTasbihPi = InteractiveWidgetStyle.openRouteIntent(context, "tasbeeh", 9601)
            rv.setOnClickPendingIntent(R.id.widget_tasbih_root, openTasbihPi)
            rv.setOnClickPendingIntent(R.id.widget_tasbih_dhikr, openTasbihPi)
            rv.setOnClickPendingIntent(R.id.widget_tasbih_count, openTasbihPi)
            rv.setOnClickPendingIntent(R.id.widget_tasbih_meta, openTasbihPi)

            if (item == null) {
                rv.setTextViewText(R.id.widget_tasbih_dhikr, "افتح السبحة لإضافة ذكر")
                rv.setTextViewText(R.id.widget_tasbih_count, "0")
                rv.setTextViewText(R.id.widget_tasbih_meta, "لا توجد أذكار مضافة بعد")
                rv.setOnClickPendingIntent(R.id.widget_tasbih_inc_btn, openTasbihPi)
            } else {
                rv.setTextViewText(R.id.widget_tasbih_dhikr, item.dhikrText.ifBlank { item.name })
                rv.setTextViewText(R.id.widget_tasbih_count, item.currentCount.toString())
                val targetLabel = if (item.targetCount > 0) "الهدف: ${item.targetCount}" else "عدّ مفتوح"
                rv.setTextViewText(R.id.widget_tasbih_meta, "$targetLabel • الدورات: ${item.completedRounds}")
                val incIntent = Intent(context, MawaqeetTasbihWidget::class.java).apply {
                    action = ACTION_INCREMENT
                    data = Uri.parse("mawaqeet://widget/tasbih/inc/${item.id}")
                    putExtra(EXTRA_TASBEEH_ID, item.id)
                }
                val incPi = PendingIntent.getBroadcast(
                    context,
                    9700 + (item.id.toInt() and 0xFFF),
                    incIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                rv.setOnClickPendingIntent(R.id.widget_tasbih_inc_btn, incPi)
            }
            return rv
        }

        suspend fun updateAllWidgetsSuspend(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetTasbihWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
        }

        private suspend fun updateWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val item = runCatching { db.tasbeehDao().observeAll().first().firstOrNull() }.getOrNull()
            ids.forEach { id ->
                runCatching {
                    val opts = runCatching { mgr.getAppWidgetOptions(id) }.getOrNull()
                    val rv = buildRemoteViews(context, settings, item, widgetOptions = opts)
                    mgr.updateAppWidget(id, rv)
                }.onFailure { Log.e("MawaqeetTasbihWidget", "Failed updating widget id=$id", it) }
            }
        }

        fun requestRefresh(context: Context) {
            runCatching {
                val intent = Intent(context, MawaqeetTasbihWidget::class.java).apply {
                    action = ACTION_REFRESH
                    setPackage(context.packageName)
                }
                context.sendBroadcast(intent)
            }.onFailure {
                Log.e("MawaqeetTasbihWidget", "Failed requesting widget refresh", it)
            }
        }
    }
}
