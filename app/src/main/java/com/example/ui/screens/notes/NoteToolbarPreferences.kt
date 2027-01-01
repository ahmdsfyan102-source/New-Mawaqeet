package com.example.ui.screens.notes

import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ui.theme.LocalMawaqeetTokens

enum class NoteToolbarGroup(val labelAr: String) {
    UTILITY("أدوات التحرير السفلية"),
    FORMAT("أدوات تنسيق النص المحدد")
}

enum class NoteToolbarItem(
    val key: String,
    val labelAr: String,
    val group: NoteToolbarGroup,
    val icon: ImageVector
) {
    // Bottom utility bar items
    INSERT("INSERT", "إدراج محتوى", NoteToolbarGroup.UTILITY, Icons.Rounded.AddBox),
    COLOR("COLOR", "لون الملاحظة", NoteToolbarGroup.UTILITY, Icons.Rounded.Palette),
    TABLE("TABLE", "إدراج جدول", NoteToolbarGroup.UTILITY, Icons.Rounded.TableChart),

    // Contextual text formatting bar items
    BOLD("BOLD", "غامق (B)", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatBold),
    ITALIC("ITALIC", "مائل (I)", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatItalic),
    UNDERLINE("UNDERLINE", "تسطير (U)", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatUnderlined),
    STRIKETHROUGH("STRIKETHROUGH", "يتوسطه خط (S)", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatStrikethrough),
    HEADING("HEADING", "العناوين وحجم النص", NoteToolbarGroup.FORMAT, Icons.Rounded.Title),
    WEIGHT("WEIGHT", "وزن الخط العام", NoteToolbarGroup.FORMAT, Icons.Rounded.FontDownload),
    TEXT_COLOR("TEXT_COLOR", "لون النص", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatColorText),
    HIGHLIGHT("HIGHLIGHT", "تمييز النص", NoteToolbarGroup.FORMAT, Icons.Rounded.BorderColor),
    CLEAR("CLEAR", "إزالة التنسيق", NoteToolbarGroup.FORMAT, Icons.Rounded.FormatClear);

    companion object {
        val defaultUtilityOrder: List<NoteToolbarItem> = entries.filter { it.group == NoteToolbarGroup.UTILITY }
        val defaultFormatOrder: List<NoteToolbarItem> = entries.filter { it.group == NoteToolbarGroup.FORMAT }
        fun fromKey(key: String): NoteToolbarItem? = entries.firstOrNull { it.key == key }
    }
}

data class NoteToolbarItemConfig(
    val item: NoteToolbarItem,
    val enabled: Boolean = true
)

/**
 * Pure, testable customization & reordering engine for Notes bottom toolbars.
 * Preserves each item's exact position independently of its enabled/disabled state.
 */
object NoteToolbarPreferences {
    const val PREFS_NAME = "mawaqeet_note_toolbar_prefs"
    private const val KEY_UTILITY = "utility_toolbar_config_v1"
    private const val KEY_FORMAT = "format_toolbar_config_v1"

    fun defaultConfig(group: NoteToolbarGroup): List<NoteToolbarItemConfig> =
        NoteToolbarItem.entries.filter { it.group == group }.map { NoteToolbarItemConfig(it, enabled = true) }

    fun encode(configs: List<NoteToolbarItemConfig>): String =
        configs.joinToString(",") { "${it.item.key}:${if (it.enabled) 1 else 0}" }

    fun decode(raw: String?, group: NoteToolbarGroup): List<NoteToolbarItemConfig> {
        val defaults = defaultConfig(group)
        if (raw.isNullOrBlank()) return defaults
        val allowed = defaults.map { it.item }.toSet()
        val parsed = ArrayList<NoteToolbarItemConfig>()
        val seen = HashSet<NoteToolbarItem>()
        raw.split(',').forEach { token ->
            val parts = token.trim().split(':')
            if (parts.isEmpty()) return@forEach
            val item = NoteToolbarItem.fromKey(parts[0].trim()) ?: return@forEach
            if (item !in allowed || !seen.add(item)) return@forEach
            val enabled = parts.getOrNull(1)?.trim() != "0"
            parsed.add(NoteToolbarItemConfig(item, enabled))
        }
        defaults.forEach { d ->
            if (d.item !in seen) parsed.add(d)
        }
        return parsed
    }

    fun moveItem(
        list: List<NoteToolbarItemConfig>,
        fromIndex: Int,
        toIndex: Int
    ): List<NoteToolbarItemConfig> {
        if (fromIndex == toIndex) return list
        if (fromIndex !in list.indices || toIndex !in list.indices) return list
        val mutable = list.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable
    }

    fun toggleEnabled(
        list: List<NoteToolbarItemConfig>,
        item: NoteToolbarItem
    ): List<NoteToolbarItemConfig> =
        list.map { if (it.item == item) it.copy(enabled = !it.enabled) else it }

    fun loadUtility(context: Context): List<NoteToolbarItemConfig> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_UTILITY, null)
        return decode(raw, NoteToolbarGroup.UTILITY)
    }

    fun loadFormat(context: Context): List<NoteToolbarItemConfig> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_FORMAT, null)
        return decode(raw, NoteToolbarGroup.FORMAT)
    }

    fun saveUtility(context: Context, configs: List<NoteToolbarItemConfig>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UTILITY, encode(configs))
            .apply()
    }

    fun saveFormat(context: Context, configs: List<NoteToolbarItemConfig>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FORMAT, encode(configs))
            .apply()
    }
}

@Composable
internal fun NoteToolbarCustomizeDialog(
    initialUtility: List<NoteToolbarItemConfig>,
    initialFormat: List<NoteToolbarItemConfig>,
    initialTab: NoteToolbarGroup = NoteToolbarGroup.UTILITY,
    onDismiss: () -> Unit,
    onSave: (utility: List<NoteToolbarItemConfig>, format: List<NoteToolbarItemConfig>) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var activeTab by remember { mutableStateOf(initialTab) }
    var utilityItems by remember { mutableStateOf(initialUtility) }
    var formatItems by remember { mutableStateOf(initialFormat) }

    val activeList = if (activeTab == NoteToolbarGroup.UTILITY) utilityItems else formatItems
    val updateActive: (List<NoteToolbarItemConfig>) -> Unit = { updated ->
        if (activeTab == NoteToolbarGroup.UTILITY) utilityItems = updated else formatItems = updated
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تخصيص وترتيب شريط الأدوات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "فعّل أو أخفِ الأدوات عبر المربعات، واسحب المقبض لإعادة الترتيب.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    NoteToolbarGroup.entries.forEach { grp ->
                        FilterChip(
                            selected = activeTab == grp,
                            onClick = { activeTab = grp },
                            label = {
                                Text(
                                    if (grp == NoteToolbarGroup.UTILITY) "الشريط السفلي" else "شريط التنسيق",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("toolbar_cust_tab_${grp.name}")
                        )
                    }
                }

                ReorderableToolbarList(
                    items = activeList,
                    onItemsChange = updateActive,
                    modifier = Modifier.heightIn(max = 320.dp)
                )

                TextButton(
                    onClick = {
                        updateActive(NoteToolbarPreferences.defaultConfig(activeTab))
                    },
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).testTag("toolbar_cust_reset_btn")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استعادة الترتيب الافتراضي")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(utilityItems, formatItems) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("toolbar_cust_save_btn")
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("إلغاء") }
        }
    )
}

@Composable
private fun ReorderableToolbarList(
    items: List<NoteToolbarItemConfig>,
    onItemsChange: (List<NoteToolbarItemConfig>) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 58.dp.toPx() }
    val currentItems by rememberUpdatedState(items)
    val currentCallback by rememberUpdatedState(onItemsChange)

    var draggedItem by remember { mutableStateOf<NoteToolbarItem?>(null) }
    var dragAccumulatedPx by remember { mutableFloatStateOf(0f) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        itemsIndexed(items, key = { _, cfg -> cfg.item.key }) { index, cfg ->
            val isDragging = draggedItem == cfg.item
            val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "tb_drag_elev")

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (isDragging) tokens.gold else tokens.cardBorderColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragging) dragAccumulatedPx else 0f
                        scaleX = if (isDragging) 1.02f else 1f
                        scaleY = if (isDragging) 1.02f else 1f
                    }
                    .shadow(elevation, RoundedCornerShape(12.dp))
                    .testTag("toolbar_cust_row_${cfg.item.key}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .pointerInput(cfg.item.key) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggedItem = cfg.item
                                        dragAccumulatedPx = 0f
                                    },
                                    onDragEnd = {
                                        draggedItem = null
                                        dragAccumulatedPx = 0f
                                    },
                                    onDragCancel = {
                                        draggedItem = null
                                        dragAccumulatedPx = 0f
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        val active = draggedItem ?: return@detectVerticalDragGestures
                                        val list = currentItems
                                        val curIdx = list.indexOfFirst { it.item == active }
                                        if (curIdx == -1) return@detectVerticalDragGestures
                                        dragAccumulatedPx += dragAmount
                                        if (dragAccumulatedPx >= rowHeightPx && curIdx < list.lastIndex) {
                                            currentCallback(NoteToolbarPreferences.moveItem(list, curIdx, curIdx + 1))
                                            dragAccumulatedPx -= rowHeightPx
                                        } else if (dragAccumulatedPx <= -rowHeightPx && curIdx > 0) {
                                            currentCallback(NoteToolbarPreferences.moveItem(list, curIdx, curIdx - 1))
                                            dragAccumulatedPx += rowHeightPx
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = "اسحب لإعادة الترتيب",
                            tint = tokens.secondaryText
                        )
                    }

                    Checkbox(
                        checked = cfg.enabled,
                        onCheckedChange = {
                            onItemsChange(NoteToolbarPreferences.toggleEnabled(items, cfg.item))
                        },
                        modifier = Modifier.testTag("toolbar_cust_check_${cfg.item.key}")
                    )

                    Icon(
                        imageVector = cfg.item.icon,
                        contentDescription = null,
                        tint = if (cfg.enabled) tokens.goldText else tokens.secondaryText.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = cfg.item.labelAr,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (cfg.enabled) MaterialTheme.colorScheme.onSurface else tokens.secondaryText,
                        modifier = Modifier.weight(1f)
                    )

                    IconButton(
                        onClick = {
                            if (index > 0) onItemsChange(NoteToolbarPreferences.moveItem(items, index, index - 1))
                        },
                        enabled = index > 0,
                        modifier = Modifier.testTag("toolbar_cust_up_${cfg.item.key}")
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "تحريك لأعلى", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            if (index < items.lastIndex) onItemsChange(NoteToolbarPreferences.moveItem(items, index, index + 1))
                        },
                        enabled = index < items.lastIndex,
                        modifier = Modifier.testTag("toolbar_cust_down_${cfg.item.key}")
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "تحريك لأسفل", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
