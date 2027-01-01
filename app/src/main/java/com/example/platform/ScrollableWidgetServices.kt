package com.example.platform

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.ui.graphics.toArgb
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetRepository
import com.example.data.local.NoteEntity
import com.example.data.local.TaskEntity
import com.example.domain.calendar.HijriCalendar
import com.example.ui.screens.calendar.BlockTimeDateHelpers
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteDocument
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.TimeZone

internal data class WidgetTextColors(
    val primaryText: Int,
    val secondaryText: Int,
    val accentText: Int,
    val isDark: Boolean
)

internal fun resolveWidgetTextColors(context: Context, settings: AppSettingsEntity): WidgetTextColors {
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
    return WidgetTextColors(primaryText = primary, secondaryText = secondary, accentText = accent, isDark = surfaceIsDark)
}

// =====================================================================
// 1. SCROLLABLE TASKS WIDGET SERVICE (no 5-row cap!)
// =====================================================================
class TasksWidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TasksWidgetFactory(applicationContext)
}

private class TasksWidgetFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var tasks: List<TaskEntity> = emptyList()
    private var colors = WidgetTextColors(Color.BLACK, Color.DKGRAY, Color.parseColor("#9A7B3E"), false)

    override fun onCreate() = Unit
    override fun onDestroy() { tasks = emptyList() }

    override fun onDataSetChanged() {
        runCatching {
            val db = MawaqeetDatabase.getInstance(context)
            val settings = runBlocking { db.settingsDao().getSettingsOnce() } ?: AppSettingsEntity()
            colors = resolveWidgetTextColors(context, settings)
            val todayIso = MawaqeetRepository.todayIso(settings.timeZoneId)
            val all = runBlocking { db.calendarDao().observeTasks().first() }
            tasks = MawaqeetTasksWidget.filterTodayTasks(all, todayIso)
        }
    }

    override fun getCount(): Int = tasks.size
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = tasks.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_tasks_row)
        val item = tasks.getOrNull(position) ?: return rv
        val displayTitle: CharSequence = if (item.isCompleted) {
            SpannableString(item.title).apply {
                setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else {
            item.title
        }
        rv.setTextViewText(R.id.widget_task_item_title, displayTitle)
        rv.setTextColor(R.id.widget_task_item_title, if (item.isCompleted) colors.secondaryText else colors.primaryText)
        rv.setTextViewText(R.id.widget_task_item_check, if (item.isCompleted) "✓" else "○")
        rv.setTextColor(R.id.widget_task_item_check, if (item.isCompleted) colors.secondaryText else colors.accentText)

        val toggleFill = Intent().apply {
            putExtra(MawaqeetTasksWidget.EXTRA_TASK_ID, item.id)
            putExtra(MawaqeetTasksWidget.EXTRA_ACTION_TYPE, "TOGGLE")
        }
        val openFill = Intent().apply {
            putExtra(MawaqeetTasksWidget.EXTRA_ACTION_TYPE, "OPEN")
        }
        rv.setOnClickFillInIntent(R.id.widget_task_item_check, toggleFill)
        rv.setOnClickFillInIntent(R.id.widget_task_item_title, openFill)
        return rv
    }
}

// =====================================================================
// 2. SCROLLABLE RICH PINNED-NOTE WIDGET SERVICE (ordered text/images/tables)
// =====================================================================
class PinnedNoteRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return PinnedNoteFactory(applicationContext, appWidgetId)
    }
}

private sealed class NoteWidgetRow {
    data class TextRow(val text: String) : NoteWidgetRow()
    data class TableRow(val rows: List<List<String>>) : NoteWidgetRow()
    data class ImageRow(val localPath: String, val caption: String) : NoteWidgetRow()
}

private class PinnedNoteFactory(
    private val context: Context,
    private val appWidgetId: Int
) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<NoteWidgetRow> = emptyList()
    private var colors = WidgetTextColors(Color.BLACK, Color.DKGRAY, Color.parseColor("#9A7B3E"), false)

    override fun onCreate() = Unit
    override fun onDestroy() { items = emptyList() }

    override fun onDataSetChanged() {
        runCatching {
            val db = MawaqeetDatabase.getInstance(context)
            val settings = runBlocking { db.settingsDao().getSettingsOnce() } ?: AppSettingsEntity()
            colors = resolveWidgetTextColors(context, settings)
            val pin = runBlocking { db.widgetNotePinDao().getPin(appWidgetId) } ?: run {
                items = emptyList()
                return
            }
            val note = runBlocking { db.calendarDao().observeNotes().first().firstOrNull { it.id == pin.noteId } }
            if (note == null || note.isLocked || note.trashDeletedAtMillis != null) {
                items = emptyList()
                return
            }
            val doc = NoteDocument.fromNoteEntity(note)
            val built = mutableListOf<NoteWidgetRow>()
            val inlinePaths = mutableSetOf<String>()
            doc.blocks.forEach { block ->
                when (block) {
                    is NoteBlock.TextBlock -> if (block.text.isNotBlank()) {
                        built.add(NoteWidgetRow.TextRow(block.text))
                    }
                    is NoteBlock.ChecklistBlock -> {
                        val txt = block.items
                            .filter { it.text.isNotBlank() }
                            .joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
                        if (txt.isNotBlank()) built.add(NoteWidgetRow.TextRow(txt))
                    }
                    is NoteBlock.TableBlock -> if (block.rows.isNotEmpty()) {
                        built.add(NoteWidgetRow.TableRow(block.rows))
                    }
                    is NoteBlock.ImageBlock -> if (block.localPath.isNotBlank()) {
                        inlinePaths.add(block.localPath)
                        built.add(NoteWidgetRow.ImageRow(block.localPath, block.caption.trim()))
                    }
                    is NoteBlock.DrawingBlock -> if (block.strokes.isNotEmpty()) {
                        built.add(NoteWidgetRow.TextRow("• رسم مرفق"))
                    }
                }
            }
            // Append legacy images not yet converted into inline ImageBlocks
            doc.images.sortedBy { it.orderIndex }.forEach { im ->
                if (im.localPath.isNotBlank() && im.localPath !in inlinePaths) {
                    built.add(NoteWidgetRow.ImageRow(im.localPath, ""))
                }
            }
            if (built.isEmpty() && note.content.isNotBlank()) {
                built.add(NoteWidgetRow.TextRow(note.content))
            }
            items = built
        }
    }

    override fun getCount(): Int = items.size
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_note_block_item)
        val row = items.getOrNull(position) ?: return rv
        rv.setViewVisibility(R.id.widget_note_block_text, View.GONE)
        rv.setViewVisibility(R.id.widget_note_block_image, View.GONE)
        rv.setViewVisibility(R.id.widget_note_block_caption, View.GONE)
        rv.setViewVisibility(R.id.widget_note_block_table, View.GONE)

        when (row) {
            is NoteWidgetRow.TextRow -> {
                rv.setViewVisibility(R.id.widget_note_block_text, View.VISIBLE)
                rv.setTextViewText(R.id.widget_note_block_text, row.text)
                rv.setTextColor(R.id.widget_note_block_text, colors.primaryText)
            }
            is NoteWidgetRow.TableRow -> {
                val bmp = WidgetTableBitmapRenderer.render(
                    context = context,
                    rows = row.rows,
                    primaryText = colors.primaryText,
                    accentColor = colors.accentText,
                    isDark = colors.isDark
                )
                if (bmp != null) {
                    rv.setViewVisibility(R.id.widget_note_block_image, View.VISIBLE)
                    rv.setImageViewBitmap(R.id.widget_note_block_image, bmp)
                } else {
                    // Keep the table's row/column structure when bitmap rendering is unavailable.
                    rv.setViewVisibility(R.id.widget_note_block_table, View.VISIBLE)
                    row.rows.forEachIndexed { rowIndex, cells ->
                        val rowViews = RemoteViews(context.packageName, R.layout.widget_note_table_row)
                        cells.forEach { cell ->
                            val cellView = RemoteViews(context.packageName, R.layout.widget_note_table_cell)
                            cellView.setTextViewText(R.id.widget_note_table_cell_text, cell)
                            cellView.setTextColor(
                                R.id.widget_note_table_cell_text,
                                if (rowIndex == 0) colors.accentText else colors.primaryText
                            )
                            rowViews.addView(R.id.widget_note_table_row_container, cellView)
                        }
                        rv.addView(R.id.widget_note_block_table, rowViews)
                    }
                }
            }
            is NoteWidgetRow.ImageRow -> {
                val bmp = SafeBitmapLoader.loadDownsampledSync(
                    path = row.localPath,
                    maxWidth = 640,
                    maxHeight = 420,
                    useCache = false
                )
                if (bmp != null) {
                    rv.setViewVisibility(R.id.widget_note_block_image, View.VISIBLE)
                    rv.setImageViewBitmap(R.id.widget_note_block_image, bmp)
                }
                if (row.caption.isNotBlank()) {
                    rv.setViewVisibility(R.id.widget_note_block_caption, View.VISIBLE)
                    rv.setTextViewText(R.id.widget_note_block_caption, row.caption)
                    rv.setTextColor(R.id.widget_note_block_caption, colors.secondaryText)
                }
            }
        }
        rv.setOnClickFillInIntent(R.id.widget_note_block_root, Intent())
        return rv
    }
}

// =====================================================================
// 3. SCROLLABLE ALL-NOTES LIST WIDGET SERVICE (privacy-safe!)
// =====================================================================
class AllNotesRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        AllNotesFactory(applicationContext)
}

private class AllNotesFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var notes: List<NoteEntity> = emptyList()
    private var colors = WidgetTextColors(Color.BLACK, Color.DKGRAY, Color.parseColor("#9A7B3E"), false)

    override fun onCreate() = Unit
    override fun onDestroy() { notes = emptyList() }

    override fun onDataSetChanged() {
        runCatching {
            val db = MawaqeetDatabase.getInstance(context)
            val settings = runBlocking { db.settingsDao().getSettingsOnce() } ?: AppSettingsEntity()
            colors = resolveWidgetTextColors(context, settings)
            notes = runBlocking { db.calendarDao().observeNotes().first() }
                .filter { !it.isArchived && it.trashDeletedAtMillis == null }
                .sortedWith(compareByDescending<NoteEntity> { it.isPinned }.thenByDescending { it.updatedAtMillis })
        }
    }

    override fun getCount(): Int = notes.size
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = notes.getOrNull(position)?.id ?: position.toLong()
    override fun hasStableIds(): Boolean = true
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_all_notes_row)
        val note = notes.getOrNull(position) ?: return rv
        if (note.isLocked) {
            val title = if (note.lockVisibilityMode == "TITLE_ONLY" || note.lockVisibilityMode == "SHOW_TITLE") {
                note.title.ifBlank { "ملاحظة مقفلة" }
            } else "ملاحظة محمية"
            rv.setTextViewText(R.id.widget_all_notes_row_title, "🔒 $title")
            rv.setTextViewText(R.id.widget_all_notes_row_snippet, "افتح التطبيق لإلغاء القفل")
        } else {
            val pinPrefix = if (note.isPinned) "📌 " else ""
            rv.setTextViewText(R.id.widget_all_notes_row_title, "$pinPrefix${note.title.ifBlank { "ملاحظة بدون عنوان" }}")
            val snippet = note.content.replace('\n', ' ').trim().take(120)
                .ifBlank { if (note.noteType == "CHECKLIST") "قائمة مهام" else "ملاحظة" }
            rv.setTextViewText(R.id.widget_all_notes_row_snippet, snippet)
        }
        rv.setTextColor(R.id.widget_all_notes_row_title, colors.primaryText)
        rv.setTextColor(R.id.widget_all_notes_row_snippet, colors.secondaryText)

        val fill = Intent().apply { putExtra(MawaqeetAllNotesWidget.EXTRA_NOTE_ID, note.id) }
        rv.setOnClickFillInIntent(R.id.widget_all_notes_row_root, fill)
        return rv
    }
}

// =====================================================================
// 4. INTERACTIVE MONTHLY CALENDAR WIDGET SERVICE (49 cells: 7 headers + 42 days)
// =====================================================================
class CalendarWidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return CalendarWidgetFactory(applicationContext, appWidgetId)
    }
}

private data class CalCell(
    val label: String,
    val isHeader: Boolean,
    val inCurrentMonth: Boolean,
    val isToday: Boolean,
    val hasEvent: Boolean,
    val dateEpochMillis: Long
)

private class CalendarWidgetFactory(
    private val context: Context,
    private val appWidgetId: Int
) : RemoteViewsService.RemoteViewsFactory {
    private var cells: List<CalCell> = emptyList()
    private var colors = WidgetTextColors(Color.BLACK, Color.DKGRAY, Color.parseColor("#9A7B3E"), false)

    override fun onCreate() = Unit
    override fun onDestroy() { cells = emptyList() }

    override fun onDataSetChanged() {
        runCatching {
            val db = MawaqeetDatabase.getInstance(context)
            val settings = runBlocking { db.settingsDao().getSettingsOnce() } ?: AppSettingsEntity()
            colors = resolveWidgetTextColors(context, settings)
            val zoneId = runCatching { ZoneId.of(settings.timeZoneId) }.getOrDefault(ZoneId.systemDefault())
            val today = LocalDate.now(zoneId)
            val offsetMonths = MawaqeetCalendarWidget.getMonthOffset(context, appWidgetId)
            val isHijriPrimary = settings.primaryCalendarSystem == "HIJRI"
            val targetHijriMonth = if (isHijriPrimary) {
                val todayMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val currentHijri = HijriCalendar.fromEpochMillis(todayMs, settings.timeZoneId, settings.hijriOffset)
                HijriCalendar.stepHijriMonth(currentHijri.year, currentHijri.month, offsetMonths)
            } else null
            val monthStartDate = targetHijriMonth?.let { (year, month) ->
                HijriCalendar.hijriToLocalDate(year, month, 1, settings.hijriOffset)
            } ?: YearMonth.from(today).plusMonths(offsetMonths.toLong()).atDay(1)
            val ym = YearMonth.from(monthStartDate)
            val dayOrder = BlockTimeDateHelpers.weekDayOrder(settings.weekStartDay)
            val gridDates = if (targetHijriMonth != null) {
                HijriCalendar.buildHijriMonthGrid(
                    hYear = targetHijriMonth.first,
                    hMonth = targetHijriMonth.second,
                    weekStartDay = settings.weekStartDay,
                    offsetDays = settings.hijriOffset
                ).map { it.date }
            } else {
                BlockTimeDateHelpers.monthGridDates(ym, settings.weekStartDay)
            }

            val allEvents = runBlocking { db.calendarDao().getAllEventsOnce() }
            val eventDates = allEvents
                .filter { !it.isDeletedOccurrence && !it.isHiddenFromCalendar }
                .map { Instant.ofEpochMilli(it.startEpochMillis).atZone(zoneId).toLocalDate() }
                .toSet()

            val built = ArrayList<CalCell>(49)
            dayOrder.forEach { jtDow ->
                built.add(
                    CalCell(
                        label = HijriCalendar.weekdayShortAr(jtDow).take(2),
                        isHeader = true,
                        inCurrentMonth = true,
                        isToday = false,
                        hasEvent = false,
                        dateEpochMillis = 0L
                    )
                )
            }
            gridDates.take(42).forEach { d ->
                val dayMs = d.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val hijriCellDate = HijriCalendar.fromEpochMillis(dayMs, settings.timeZoneId, settings.hijriOffset)
                val label = if (isHijriPrimary) hijriCellDate.day.toString() else d.dayOfMonth.toString()
                built.add(
                    CalCell(
                        label = label,
                        isHeader = false,
                        inCurrentMonth = if (targetHijriMonth != null) {
                            hijriCellDate.year == targetHijriMonth.first && hijriCellDate.month == targetHijriMonth.second
                        } else {
                            d.month == ym.month && d.year == ym.year
                        },
                        isToday = d == today,
                        hasEvent = d in eventDates,
                        dateEpochMillis = dayMs
                    )
                )
            }
            cells = built
        }
    }

    override fun getCount(): Int = cells.size
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_calendar_cell)
        val cell = cells.getOrNull(position) ?: return rv
        rv.setTextViewText(R.id.widget_cal_cell_text, cell.label)
        if (cell.isHeader) {
            rv.setTextColor(R.id.widget_cal_cell_text, colors.accentText)
            rv.setViewVisibility(R.id.widget_cal_cell_dot, View.GONE)
            rv.setInt(R.id.widget_cal_cell_root, "setBackgroundColor", Color.TRANSPARENT)
        } else {
            val txtCol = when {
                cell.isToday -> if (colors.isDark) Color.parseColor("#1D140E") else Color.WHITE
                !cell.inCurrentMonth -> Color.argb(95, Color.red(colors.secondaryText), Color.green(colors.secondaryText), Color.blue(colors.secondaryText))
                else -> colors.primaryText
            }
            rv.setTextColor(R.id.widget_cal_cell_text, txtCol)
            rv.setInt(
                R.id.widget_cal_cell_root,
                "setBackgroundColor",
                if (cell.isToday) colors.accentText else Color.TRANSPARENT
            )
            rv.setViewVisibility(R.id.widget_cal_cell_dot, if (cell.hasEvent && !cell.isToday) View.VISIBLE else View.GONE)
            rv.setTextColor(R.id.widget_cal_cell_dot, colors.accentText)
            val fill = Intent().apply {
                putExtra(MawaqeetCalendarWidget.EXTRA_SELECTED_DATE_MILLIS, cell.dateEpochMillis)
            }
            rv.setOnClickFillInIntent(R.id.widget_cal_cell_root, fill)
        }
        return rv
    }
}
