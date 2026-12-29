package com.example.platform

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.NoteEntity
import com.example.data.local.WidgetNotePinEntity
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Per-instance configuration activity for [MawaqeetNotesWidget].
 * Stores the chosen note ID keyed strictly by [appWidgetId] in Room (`widget_note_pins`),
 * enabling multiple distinct note widgets on the home screen while keeping unpinned
 * and locked notes strictly private.
 */
class NotesWidgetConfigureActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            appWidgetId !in AppWidgetManager.getInstance(this).getAppWidgetIds(
                android.content.ComponentName(this, MawaqeetNotesWidget::class.java)
            )) {
            finish()
            return
        }

        val db = MawaqeetDatabase.getInstance(applicationContext)

        setContent {
            val settings by remember { db.settingsDao().observeSettings() }
                .collectAsState(initial = AppSettingsEntity())
            val allNotes by remember { db.calendarDao().observeNotes() }
                .collectAsState(initial = emptyList())
            val activeNotes = remember(allNotes) {
                allNotes.filter { it.trashDeletedAtMillis == null && !it.isArchived }
            }
            val s = settings ?: AppSettingsEntity()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MawaqeetTheme(
                    isDark = s.isDarkMode,
                    themeMode = ThemeMode.fromKey(s.themeMode, s.isDarkMode),
                    highContrast = s.highContrast,
                    cardStyle = CardStyleMode.fromKey(s.cardStyle),
                    spacing = SpacingMode.fromKey(s.spacingMode),
                    textSize = TextSizeMode.fromKey(s.textSizeMode),
                    textScaleDelta = s.textScaleDelta,
                    cornerRadiusDp = s.cornerRadiusDp,
                    appBgMode = s.appBgMode,
                    appBgColorHex = s.appBgColorHex,
                    activeFont = AppFontOption.fromKey(s.fontKey)
                ) {
                    val tokens = LocalMawaqeetTokens.current
                    Scaffold(
                        topBar = {
                            Surface(color = MaterialTheme.colorScheme.surface) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                ) {
                                    Text(
                                        text = "تثبيت ملاحظة",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "اختر ملاحظة واحدة فقط لعرضها داخل هذا الويدجت لحماية خصوصية بقية ملاحظاتك.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.secondaryText
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .padding(horizontal = 16.dp),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (activeNotes.isEmpty()) {
                                item {
                                    MawaqeetCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "لا توجد ملاحظات حالياً. أنشئ ملاحظة داخل التطبيق أولاً ثم عد لتثبيتها.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = tokens.secondaryText
                                        )
                                    }
                                }
                            } else {
                                items(activeNotes, key = { it.id }) { note ->
                                    NotePickerRow(
                                        note = note,
                                        onSelect = { pinNoteAndFinish(db, note.id) }
                                    )
                                }
                            }
                            item {
                                TextButton(
                                    onClick = { finish() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("notes_widget_cancel_btn")
                                ) {
                                    Text("إلغاء")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pinNoteAndFinish(db: MawaqeetDatabase, noteId: Long) {
        lifecycleScope.launch {
            db.widgetNotePinDao().upsertPin(
                WidgetNotePinEntity(
                    appWidgetId = appWidgetId,
                    noteId = noteId,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            val mgr = AppWidgetManager.getInstance(this@NotesWidgetConfigureActivity)
            MawaqeetNotesWidget.updateSingleWidget(this@NotesWidgetConfigureActivity, mgr, appWidgetId)
            val resultIntent = Intent().apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }
    }
}

@Composable
private fun NotePickerRow(
    note: NoteEntity,
    onSelect: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    MawaqeetCard(
        onClick = onSelect,
        contentPadding = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notes_widget_pick_${note.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tokens.gold.copy(alpha = 0.16f)
            ) {
                Icon(
                    imageVector = if (note.isLocked) Icons.Rounded.Lock else Icons.Rounded.PushPin,
                    contentDescription = null,
                    tint = tokens.goldText,
                    modifier = Modifier.padding(10.dp).size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (note.isLocked && note.lockVisibilityMode != "TITLE_ONLY") "ملاحظة مقفلة" else note.title.ifBlank { "ملاحظة بدون عنوان" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = if (note.isLocked) "لن يظهر محتواها على الشاشة الرئيسية لحمايتك." else note.content.ifBlank { "اختيار ملاحظة" },
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText,
                    maxLines = 2
                )
            }
        }
    }
}
