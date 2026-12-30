package com.example.ui.screens.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.EspressoBrown
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.NightGold

internal val NOTE_INLINE_TEXT_COLORS = listOf(
    "" to "تلقائي",
    "FF3C1810" to "بني",
    "FFB3261E" to "أحمر",
    "FF1E56A0" to "أزرق",
    "FF1E6F4A" to "أخضر",
    "FFC0903C" to "ذهبي",
    "FF65458B" to "بنفسجي"
)

internal val NOTE_INLINE_HIGHLIGHTS = listOf(
    "" to "بدون تمييز",
    "66FFE57F" to "أصفر",
    "55A5D6A7" to "أخضر فاتح",
    "5590CAF9" to "أزرق فاتح",
    "55F48FB1" to "وردي فاتح"
)

internal val NOTE_DRAWING_COLORS = listOf(
    "FF3C1810",
    "FF1F1F1F",
    "FFB3261E",
    "FF1E56A0",
    "FF1E6F4A",
    "FFC0903C",
    "FFF5EEE5"
)

/**
 * Genuine inline editable/viewable table rendered directly between paragraphs inside the
 * single continuous note document. Zero bottom attachment simulation.
 */
@Composable
internal fun InlineTableBlockView(
    table: NoteBlock.TableBlock,
    isEditing: Boolean,
    isFocused: Boolean,
    onFocus: () -> Unit,
    onCellChange: (rowIdx: Int, colIdx: Int, value: String) -> Unit,
    onAddRow: () -> Unit,
    onRemoveRow: () -> Unit,
    onAddCol: () -> Unit,
    onRemoveCol: () -> Unit,
    onDeleteTable: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val borderColor = if (isFocused && isEditing) {
        tokens.gold.copy(alpha = 0.85f)
    } else {
        if (tokens.isDark) Color(0xFF7B6556).copy(alpha = 0.65f) else EspressoBrown.copy(alpha = 0.28f)
    }
    val headerBg = if (tokens.isDark) Color.White.copy(alpha = 0.06f) else EspressoBrown.copy(alpha = 0.05f)
    val textColor = MaterialTheme.colorScheme.onSurface
    val colCount = table.rows.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
    val useHorizontalScroll = colCount >= 4

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag("note_inline_table_${table.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val gridModifier = Modifier
            .then(if (useHorizontalScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth())
            .clip(RoundedCornerShape(10.dp))
            .border(BorderStroke(1.dp, borderColor), RoundedCornerShape(10.dp))
            .background(if (tokens.isDark) Color.White.copy(alpha = 0.03f) else Color.White.copy(alpha = 0.45f))

        Column(modifier = gridModifier) {
            table.rows.forEachIndexed { rIdx, row ->
                Row(
                    modifier = if (useHorizontalScroll) Modifier.widthIn(min = (colCount * 110).dp) else Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    row.forEachIndexed { cIdx, cellText ->
                        val cellModifier = (if (useHorizontalScroll) Modifier.width(110.dp) else Modifier.weight(1f))
                            .heightIn(min = 42.dp)
                            .background(if (rIdx == 0) headerBg else Color.Transparent)
                            .border(width = 0.5.dp, color = borderColor.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 8.dp)

                        if (isEditing) {
                            BasicTextField(
                                value = cellText,
                                onValueChange = { onCellChange(rIdx, cIdx, it) },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = textColor,
                                    fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    textDirection = TextDirection.ContentOrRtl,
                                    textAlign = TextAlign.Start
                                ),
                                cursorBrush = SolidColor(tokens.gold),
                                modifier = cellModifier
                                    .onFocusChanged { if (it.isFocused) onFocus() }
                                    .testTag("note_table_cell_${table.id}_${rIdx}_${cIdx}"),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (cellText.isEmpty() && rIdx == 0 && cIdx == 0) {
                                            Text(
                                                "...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = tokens.secondaryText.copy(alpha = 0.5f)
                                            )
                                        }
                                        inner()
                                    }
                                }
                            )
                        } else {
                            Box(modifier = cellModifier, contentAlignment = Alignment.CenterStart) {
                                Text(
                                    text = cellText,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        textDirection = TextDirection.ContentOrRtl
                                    ),
                                    color = textColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact inline controls visible ONLY in editing mode when this table is active/focused
        AnimatedVisibility(visible = isEditing && isFocused) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_table_controls_${table.id}")
            ) {
                item {
                    SmallTableActionChip(
                        icon = Icons.Rounded.Add,
                        label = "صف",
                        testTag = "table_add_row_${table.id}",
                        onClick = onAddRow
                    )
                }
                if (table.rows.size > 1) {
                    item {
                        SmallTableActionChip(
                            icon = Icons.Rounded.Remove,
                            label = "صف",
                            testTag = "table_remove_row_${table.id}",
                            onClick = onRemoveRow
                        )
                    }
                }
                item {
                    SmallTableActionChip(
                        icon = Icons.Rounded.Add,
                        label = "عمود",
                        testTag = "table_add_col_${table.id}",
                        onClick = onAddCol
                    )
                }
                if (colCount > 1) {
                    item {
                        SmallTableActionChip(
                            icon = Icons.Rounded.Remove,
                            label = "عمود",
                            testTag = "table_remove_col_${table.id}",
                            onClick = onRemoveCol
                        )
                    }
                }
                item {
                    SmallTableActionChip(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "حذف",
                        tint = tokens.errorColor,
                        testTag = "table_delete_${table.id}",
                        onClick = onDeleteTable
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallTableActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color? = null,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val fg = tint ?: MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (tokens.isDark) Color.White.copy(alpha = 0.08f) else EspressoBrown.copy(alpha = 0.06f),
        border = BorderStroke(0.5.dp, tokens.cardBorderColor),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .focusProperties { canFocus = false }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
        }
    }
}

/**
 * Interactive inline checklist block supporting checking/unchecking in both
 * view and editing modes inside the note document.
 * view and edit mode, reordering, inline adding, and visual completion separation).
 */
@Composable
internal fun InlineChecklistBlockView(
    block: NoteBlock.ChecklistBlock,
    isEditing: Boolean,
    onChangeItems: (List<NoteChecklistItem>) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val textColor = MaterialTheme.colorScheme.onSurface
    var newItemText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("note_checklist_block_${block.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        block.items.forEachIndexed { idx, item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = item.checked,
                    onCheckedChange = { checked ->
                        val next = block.items.toMutableList()
                        next[idx] = item.copy(checked = checked)
                        onChangeItems(next)
                    },
                    modifier = Modifier.testTag("note_checklist_check_${idx}")
                )
                if (isEditing) {
                    BasicTextField(
                        value = item.text,
                        onValueChange = { txt ->
                            val next = block.items.toMutableList()
                            next[idx] = item.copy(text = txt)
                            onChangeItems(next)
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = if (item.checked) tokens.secondaryText else textColor,
                            textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                            textDirection = TextDirection.ContentOrRtl,
                            textAlign = TextAlign.Start
                        ),
                        cursorBrush = SolidColor(tokens.gold),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = {
                            val next = block.items.toMutableList()
                            next.add(idx + 1, NoteChecklistItem())
                            onChangeItems(next)
                        }),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp)
                            .testTag("note_checklist_text_${idx}"),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (item.text.isEmpty()) {
                                    Text("عنصر...", style = MaterialTheme.typography.bodyLarge, color = tokens.secondaryText.copy(alpha = 0.55f))
                                }
                                inner()
                            }
                        }
                    )
                    if (idx > 0) {
                        IconButton(onClick = {
                            val next = block.items.toMutableList()
                            val moved = next.removeAt(idx)
                            next.add(idx - 1, moved)
                            onChangeItems(next)
                        }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "تحريك لأعلى", tint = tokens.secondaryText, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (block.items.size > 1) {
                        IconButton(onClick = {
                            val next = block.items.toMutableList()
                            next.removeAt(idx)
                            onChangeItems(next)
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "حذف عنصر", tint = tokens.secondaryText, modifier = Modifier.size(18.dp))
                        }
                    }
                } else {
                    Text(
                        text = item.text,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
                            textDirection = TextDirection.ContentOrRtl
                        ),
                        color = if (item.checked) tokens.secondaryText else textColor,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                val next = block.items.toMutableList()
                                next[idx] = item.copy(checked = !item.checked)
                                onChangeItems(next)
                            }
                            .padding(vertical = 10.dp)
                    )
                }
            }
        }

        if (isEditing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 4.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = tokens.secondaryText, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = newItemText,
                    onValueChange = { newItemText = it },
                    cursorBrush = SolidColor(tokens.gold),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = textColor,
                        textDirection = TextDirection.ContentOrRtl
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (newItemText.isNotBlank()) {
                            onChangeItems(block.items + NoteChecklistItem(checked = false, text = newItemText.trim()))
                            newItemText = ""
                        }
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 10.dp)
                        .testTag("note_checklist_new_input"),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (newItemText.isEmpty()) {
                                Text("عنصر جديد", style = MaterialTheme.typography.bodyLarge, color = tokens.secondaryText)
                            }
                            inner()
                        }
                    }
                )
                if (newItemText.isNotBlank()) {
                    TextButton(
                        onClick = {
                            onChangeItems(block.items + NoteChecklistItem(checked = false, text = newItemText.trim()))
                            newItemText = ""
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إضافة") }
                }
            }
        }
    }
}

/** Crisp preview canvas for persisted freehand drawings (both list cards & inline note blocks). */
@Composable
internal fun DrawingPreviewCanvas(
    strokes: List<DrawingStroke>,
    modifier: Modifier = Modifier,
    fallbackColor: Color = EspressoBrown
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        strokes.forEach { st ->
            if (st.points.isEmpty()) return@forEach
            val path = Path()
            val first = st.points.first()
            path.moveTo(first.x * w, first.y * h)
            for (i in 1 until st.points.size) {
                val p = st.points[i]
                path.lineTo(p.x * w, p.y * h)
            }
            val color = AppBackgroundPresets.parseHexOrNull(st.colorHex) ?: fallbackColor
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = st.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
internal fun FullDrawingCanvasDialog(
    initialStrokes: List<DrawingStroke>,
    onDismiss: () -> Unit,
    onSave: (List<DrawingStroke>) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val strokes = remember { mutableStateListOf<DrawingStroke>().apply { addAll(initialStrokes) } }
    var activePoints by remember { mutableStateOf<List<DrawingPoint>>(emptyList()) }
    var selectedColorHex by remember { mutableStateOf(if (tokens.isDark) "FFF5EEE5" else "FF3C1810") }
    var strokeWidth by remember { mutableFloatStateOf(6f) }
    val canvasBg = if (tokens.isDark) Color(0xFF281F1A) else Color(0xFFFFFDF9)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق الرسم")
                    }
                    Text("رسم حر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row {
                        IconButton(
                            enabled = strokes.isNotEmpty(),
                            onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع عن الخط")
                        }
                        IconButton(onClick = { strokes.clear() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "مسح اللوحة")
                        }
                        IconButton(
                            onClick = { onSave(strokes.toList()) },
                            modifier = Modifier.testTag("note_drawing_done_btn")
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = "إدراج الرسم", tint = tokens.goldText)
                        }
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.corners.card))
                        .background(canvasBg)
                        .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.card))
                ) {
                    val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedColorHex, strokeWidth, widthPx, heightPx) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        activePoints = listOf(
                                            DrawingPoint(
                                                (offset.x / widthPx).coerceIn(0f, 1f),
                                                (offset.y / heightPx).coerceIn(0f, 1f)
                                            )
                                        )
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        activePoints = activePoints + DrawingPoint(
                                            (change.position.x / widthPx).coerceIn(0f, 1f),
                                            (change.position.y / heightPx).coerceIn(0f, 1f)
                                        )
                                    },
                                    onDragEnd = {
                                        if (activePoints.size >= 2) {
                                            strokes.add(
                                                DrawingStroke(
                                                    colorHex = selectedColorHex,
                                                    strokeWidth = strokeWidth,
                                                    points = activePoints
                                                )
                                            )
                                        }
                                        activePoints = emptyList()
                                    },
                                    onDragCancel = { activePoints = emptyList() }
                                )
                            }
                    ) {
                        val previewList = if (activePoints.isNotEmpty()) {
                            strokes + DrawingStroke(selectedColorHex, strokeWidth, activePoints)
                        } else {
                            strokes
                        }
                        DrawingPreviewCanvas(
                            strokes = previewList,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Color & stroke width strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(NOTE_DRAWING_COLORS) { hex ->
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: EspressoBrown
                            val sel = selectedColorHex == hex
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (sel) 2.5.dp else 1.dp, if (sel) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .clickable { selectedColorHex = hex }
                            )
                        }
                    }
                    Slider(
                        value = strokeWidth,
                        onValueChange = { strokeWidth = it },
                        valueRange = 2f..18f,
                        modifier = Modifier.width(100.dp)
                    )
                }
            }
        }
    }
}

/**
 * Contextual MAWAQEET bottom formatting toolbar.
 * Shown ONLY when text is actively selected (selection.length > 0).
 * Every control sets `focusProperties { canFocus = false }` so toggling styles
 * NEVER clears focus or drops the user's text selection.
 */
@Composable
internal fun ContextualFormattingToolbar(
    visible: Boolean,
    activeStyles: ActiveInlineStyles,
    noteDefaultFontKey: String = "THMANYAH",
    onToggleFormat: (InlineFormatToggle) -> Unit,
    onSelectColor: (String) -> Unit,
    onSelectHighlight: (String) -> Unit,
    onAdjustFontSize: (Float) -> Unit = {},
    onSelectHeading: (Int) -> Unit = {},
    onSelectFontFamily: (String) -> Unit = {},
    onSelectFontWeight: (Int) -> Unit = {},
    onClearSelectionDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    var activeStrip by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(visible) {
        if (!visible) activeStrip = null
    }

    val effectiveFamily = activeStyles.fontKey.ifBlank { noteDefaultFontKey }
    val supportedWeights = remember(effectiveFamily) { NoteFontCatalog.weightsFor(effectiveFamily) }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = if (tokens.isDark) Color(0xFF332721) else Color(0xFFFFFDF9),
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, if (tokens.isDark) Color(0xFF7B6556).copy(alpha = 0.6f) else EspressoBrown.copy(alpha = 0.16f)),
            modifier = Modifier
                .fillMaxWidth()
                .shadow(10.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .focusProperties { canFocus = false }
                .testTag("note_contextual_formatting_toolbar")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (activeStrip) {
                    "COLOR" -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        items(NOTE_INLINE_TEXT_COLORS) { (hex, label) ->
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: MaterialTheme.colorScheme.onSurface
                            val sel = activeStyles.colorHex == hex
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (sel) 2.5.dp else 1.dp, if (sel) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .focusProperties { canFocus = false }
                                    .clickable { onSelectColor(hex) }
                                    .testTag("format_color_$hex")
                            ) {
                                if (hex.isEmpty()) {
                                    Icon(Icons.Rounded.FormatColorReset, contentDescription = label, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(16.dp).align(Alignment.Center))
                                }
                            }
                        }
                    }
                    "HIGHLIGHT" -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        items(NOTE_INLINE_HIGHLIGHTS) { (hex, label) ->
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: Color.Transparent
                            val sel = activeStyles.highlightHex == hex
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (sel) 2.5.dp else 1.dp, if (sel) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .focusProperties { canFocus = false }
                                    .clickable { onSelectHighlight(hex) }
                                    .testTag("format_highlight_$hex")
                            ) {
                                if (hex.isEmpty()) {
                                    Icon(Icons.Rounded.Close, contentDescription = label, tint = tokens.secondaryText, modifier = Modifier.size(16.dp).align(Alignment.Center))
                                }
                            }
                        }
                    }
                    "HEADING" -> LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        items(listOf(0 to "عادي", 1 to "H1", 2 to "H2", 3 to "H3")) { (lvl, lbl) ->
                            val sel = activeStyles.headingLevel == lvl
                            Surface(
                                onClick = { onSelectHeading(lvl) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                                modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_heading_$lvl")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text(lbl, fontWeight = if (lvl > 0) FontWeight.Bold else FontWeight.Normal, color = if (sel) tokens.onGoldContainer else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        item {
                            Surface(
                                onClick = { onAdjustFontSize(-2f) },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_size_dec_btn")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("A-", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        item {
                            Surface(
                                onClick = { onAdjustFontSize(+2f) },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_size_inc_btn")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("A+", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    "FONT" -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            item {
                                val sel = activeStyles.fontKey.isBlank()
                                Surface(
                                    onClick = { onSelectFontFamily("") },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (sel) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    border = BorderStroke(1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                                    modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_font_DEFAULT")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                        Text("افتراضي", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            items(NoteFontCatalog.allFamilies) { (key, label) ->
                                val sel = activeStyles.fontKey == key
                                Surface(
                                    onClick = { onSelectFontFamily(key) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (sel) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    border = BorderStroke(1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                                    modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_font_$key")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                        Text(
                                            label,
                                            fontFamily = com.example.ui.theme.AppFontOption.fromKey(key).family,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                        // Independent font-weight strip showing ONLY genuine bundled weights for the active family
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            items(supportedWeights) { w ->
                                val sel = activeStyles.fontWeightValue == w.value
                                Surface(
                                    onClick = { onSelectFontWeight(w.value) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (sel) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    border = BorderStroke(1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                                    modifier = Modifier.heightIn(min = 48.dp).focusProperties { canFocus = false }.testTag("format_weight_${w.value}")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp)) {
                                        Text(
                                            w.labelAr,
                                            fontFamily = com.example.ui.theme.AppFontOption.fromKey(effectiveFamily).family,
                                            fontWeight = FontWeight(w.value),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        FormatBarToggleButton(
                            active = activeStyles.bold,
                            testTag = "format_bold_btn",
                            onClick = { onToggleFormat(InlineFormatToggle.BOLD) }
                        ) {
                            Text("B", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStyles.italic,
                            testTag = "format_italic_btn",
                            onClick = { onToggleFormat(InlineFormatToggle.ITALIC) }
                        ) {
                            Text("I", fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStyles.underline,
                            testTag = "format_underline_btn",
                            onClick = { onToggleFormat(InlineFormatToggle.UNDERLINE) }
                        ) {
                            Text("U", textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStyles.strikethrough,
                            testTag = "format_strike_btn",
                            onClick = { onToggleFormat(InlineFormatToggle.STRIKETHROUGH) }
                        ) {
                            Text("S", textDecoration = TextDecoration.LineThrough, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStrip == "HEADING" || activeStyles.headingLevel > 0 || activeStyles.fontSizeSp != null,
                            testTag = "format_heading_toggle_btn",
                            onClick = { activeStrip = if (activeStrip == "HEADING") null else "HEADING" }
                        ) {
                            Text("H", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStrip == "FONT" || activeStyles.fontKey.isNotBlank() || activeStyles.fontWeightValue > 0,
                            testTag = "format_font_toggle_btn",
                            onClick = { activeStrip = if (activeStrip == "FONT") null else "FONT" }
                        ) {
                            Icon(Icons.Rounded.FontDownload, contentDescription = "الخط والوزن", modifier = Modifier.size(19.dp))
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStrip == "COLOR" || activeStyles.colorHex.isNotBlank(),
                            testTag = "format_color_toggle_btn",
                            onClick = { activeStrip = if (activeStrip == "COLOR") null else "COLOR" }
                        ) {
                            Icon(Icons.Rounded.FormatColorText, contentDescription = "لون النص", modifier = Modifier.size(20.dp))
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = activeStrip == "HIGHLIGHT" || activeStyles.highlightHex.isNotBlank(),
                            testTag = "format_highlight_toggle_btn",
                            onClick = { activeStrip = if (activeStrip == "HIGHLIGHT") null else "HIGHLIGHT" }
                        ) {
                            Icon(Icons.Rounded.BorderColor, contentDescription = "تمييز النص", modifier = Modifier.size(19.dp))
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = false,
                            testTag = "format_clear_btn",
                            onClick = { onToggleFormat(InlineFormatToggle.CLEAR) }
                        ) {
                            Icon(Icons.Rounded.FormatClear, contentDescription = "إزالة التنسيق", modifier = Modifier.size(20.dp))
                        }
                    }
                    item {
                        FormatBarToggleButton(
                            active = false,
                            testTag = "format_close_btn",
                            onClick = onClearSelectionDone
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "إغلاق التنسيق", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatBarToggleButton(
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val bg = if (active) tokens.goldContainer else Color.Transparent
    val fg = if (active) tokens.onGoldContainer else MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            content()
        }
    }
}
